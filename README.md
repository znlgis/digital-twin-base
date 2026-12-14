# digital-twin-base

数字孪生底座：面向政务 GIS 场景的**三维空间数据管理与可视化平台**。

一条从原始数据到可交互地图的完整链路——SHP / CAD / 影像入库，几何与坐标系治理，
矢量瓦片与 3D Tiles 发布，多类空间检索，以及面向第三方系统的开放接口。

---

## 目录

- [这个项目解决什么问题](#这个项目解决什么问题)
- [技术栈](#技术栈)
- [架构](#架构)
- [目录结构](#目录结构)
- [快速开始](#快速开始)
- [质量与验证](#质量与验证)
- [文档索引](#文档索引)
- [已知限制](#已知限制)

---

## 这个项目解决什么问题

政务 GIS 项目里，数据进来往往是一团乱麻：

- 甲方给的是 2005 年做的 SHP，**.dbf 里中文全是乱码**，没有 `.cpg`，`.prj` 还是个 Esri 自定义 WKT；
- CAD 图纸是 GBK 编码的 DXF，图层名是中文，坐标是图纸坐标而不是地理坐标；
- 影像只有像素没有坐标，得靠人在地图上点几个控制点做配准；
- 三维模型是 OSGB 散图，BIM 是 IFC，两套工具链、两套坐标、两套加载方式。

本项目的价值在于**把这些脏活做对**，并且做错的时候能查——
每一个数据问题都有明确的错误码、日志和可复现的验证手段，而不是"再传一次试试"。

核心能力：

| 能力 | 说明 |
|---|---|
| 多格式入库 | SHP / GeoJSON / CAD(DXF) / GeoTIFF 影像 / OSGB / IFC，含分片上传与大文件校验 |
| 编码治理 | 检测 .cpg、LDID、字节序列，GBK / UTF-8 / 无声明三类场景分别处理 |
| 坐标系治理 | 从 WKT / Esri / EPSG 推断 CRS，统一转换到 CGCS2000，仿射配准接图纸坐标 |
| 几何质量 | 8 条校验规则（自相交、环未闭合、重复点、极短边等），几何规范化后下发 |
| 发布 | MVT 矢量瓦片（pg_tileserv）与 3D Tiles 静态服务 |
| 检索 | 7 个检索接口：地名 / 模糊 / 业务主题 / 区划 / 范围 / 叠加 / 缓冲区，另含导出与转图层 |
| 开放接口 | AppKey + HMAC-SHA256 签名鉴权，不经用户 JWT，供专题系统调用 |

---

## 技术栈

| 层 | 组件 | 版本 |
|---|---|---|
| 控制面 | RuoYi（Spring Boot 3） | 3.9.2 / Boot 3.5.16 |
| 语言 | Java | 17 |
| 地图应用 | GeoLibre（iframe 嵌入，派生镜像） | 3.13.0 |
| 空间管道 | OGU4J + GDAL | vendor 现场构建 / 3.13 |
| 前端 | Vue + Vite + Pinia | 3.5.46 / 6.4.6 / 3.0.4 |
| 门户前端 | Vue 3 + Vite + Element Plus（部署 `/portal/`） | 3.5.46 / 6.4.6 / 2.14.4 |
| 业务数据库 | PostgreSQL + PostGIS | 16 / 3.5 |
| 控制面数据库 | MariaDB | 11 |
| 缓存 | Redis | 7 |
| 瓦片服务 | pg_tileserv | latest |
| 几何库 | JTS | 1.20.0 |

---

## 架构

### 三层三栈

```
┌──────────────────────────────────────────────────────────┐
│  用户端入口：管理端 ruoyi-ui（/）                        │
│  门户 portal（/portal/）：二三维一体化地图 / 检索 / 书签 │
└──────────────────────────────────────────────────────────┘
                            │ 同一套 sys_user 与 JWT（REST /api/**）
                            v
┌──────────────────────────────────────────────────────────┐
│  RuoYi 控制面（Spring Boot 3.5.16 / Java 17）             │
│  用户、菜单、权限、任务调度、开放接口、空间数据 CRUD        │
└───────────────┬──────────────────────────┬───────────────┘
                │                          │
     iframe 嵌入│  REST                    │  空间管道调用
                v                          v
┌──────────────────────────┐  ┌────────────────────────────┐
│ GeoLibre 地图应用         │  │ OGU4J + GDAL               │
│ 3.13.0（派生镜像 + 8 插件）│  │ SHP/CAD/影像/OSGB/IFC 转换 │
└──────────────────────────┘  └────────────────────────────┘
```

前端宿主页（Vue 3）负责业务界面，地图能力通过 iframe 交给 GeoLibre，
两边用 `postMessage` 通信。**地图不重写**——直接用上游成熟渲染引擎，
定制需求（量测、分屏、出图、场景联动）以插件形式注入。

管理端 `ruoyi-ui` 部署在根路径，用户门户 `portal` 独立构建、部署在 `/portal/`，
两者共用同一套用户、JWT 与 `/gis/**` 接口。门户只开放只读能力，
拆分决策与权限模型见 [门户拆分方案](docs/design/门户拆分方案.md)。

### 双数据库

| 库 | 镜像 | 承载 |
|---|---|---|
| 主库 | MariaDB 11 | RuoYi 控制面表（`sys_*` / `qrtz_*` / `gen_*`，31 张） |
| 从库 | PostgreSQL 16 + PostGIS 3.5 | GIS 业务表（`gis_*` 17 张；另有 `lyr_*` 运行时数据表，随导入数据变化） |

**为什么双库而不是统一到一个**：RuoYi 的 80+ 处 mapper 用 MySQL 方言，
强行迁到 PostgreSQL 要重写大量既有代码，收益低风险高。
双库由 RuoYi 原生主从数据源支持，是更稳妥的选择。

> 代价：`@DataSource(SLAVE)` 是 ThreadLocal，**线程池与定时任务不继承**，
> 必须在任务里显式 `DynamicDataSourceContextHolder.setDataSourceType(SLAVE)`。
> 这条踩过坑，写在 `ruoyi-gis` 的任务框架注释里。

---

## 目录结构

```
digital-twin-base/
├── ruoyi/                  vendored RuoYi + 平台/业务模块
│   ├── ruoyi-gis-spi/      ★ 平台契约层（12 个 SPI 接口 + DTO + 错误码，零实现依赖）
│   ├── ruoyi-gis/          ★ 平台实现层：GIS 业务与空间管道
│   │   ├── spatial/        SHP/GeoJSON 读写、编码检测、CRS 推断、几何校验
│   │   ├── cad/            DXF 预处理、GDAL CLI 封装、仿射配准
│   │   ├── raster/         影像解析、GCP 校正、COG 生成
│   │   ├── three/          OSGB 元数据、3D Tiles 校验、IFC 楼层解析
│   │   ├── search/         7 个检索接口与导出、转图层
│   │   ├── open/           开放接口 HMAC 签名、限流
│   │   ├── upload/         分片上传、解压炸弹防护
│   │   ├── task/           任务框架（5 状态、SKIP LOCKED、检查点）
│   │   ├── permission/     图层权限判定（默认拒绝）
│   │   └── spi/impl/       12 个 SPI 实现（@Service 暴露给业务）
│   └── ruoyi-emg/          ★ 业务层：应急协同标绘推演（emg.enabled 开关，默认关闭）
│       ├── collab/         房间、成员、WebSocket 通道与 17 类消息
│       ├── plot/           标绘域（E301—E312、留痕与回放）
│       ├── library/        图标库、动作库、模板（E401—E610）
│       ├── scheme/         方案归档、版本、发布、物化（E701—E712）
│       └── log/            留痕查询与统计
├── ruoyi-ui/               vendored RuoYi 前端 + 平台/业务界面
│   └── src/{api,views,components}/{gis,emg}/
├── geolibre-plugins/       GeoLibre 插件（14 个，pnpm workspace）
│   └── packages/           平台 8 个 geolibre-* + 业务 6 个 emg-*
├── geolibre-image/         派生地图镜像（固定上游版本 + 注入平台 8 个插件）
├── portal/                 用户门户前端（Vue 3；平台只读 + 业务协同标绘工作台）
├── deploy/                 platform/ 平台编排、business/ 业务独立部署（骨架）、Nginx、离线包
├── sql/                    迁移：平台 V1_*（public）+ emg/E1_*（emg schema）
├── scripts/                状态文档生成、变异验证、边界守卫（迁移归属 / 前端页面归属）
├── docs/                   设计、手册、状态文档、验收报告
└── vendor/ogu4j/           OGU4J 源码（git submodule，现场构建）
```

---

## 快速开始

构建顺序固定，**顺序颠倒会因找不到 `ogu4j:1.0.0` 而失败**。完整步骤见
[BUILD.md](BUILD.md)，这里只给最短路径：

```bash
# 1) 拉取子模块（首次克隆必须）
git submodule update --init --recursive

# 2) 先装 OGU4J（无中央仓库坐标，必须现场构建）
mvn -q -f vendor/ogu4j/pom.xml clean install -DskipTests

# 3) 构建后端
mvn -q -f ruoyi/pom.xml install -DskipTests

# 4) 前端与插件
(cd ruoyi-ui && npm ci && npm run build)
(cd geolibre-plugins && pnpm install --frozen-lockfile && pnpm build:all)
```

起依赖服务、跑本地开发、常见构建失败见 [BUILD.md](BUILD.md)。

> 改动上游文件（`ruoyi/`、`ruoyi-ui/`）必须在 [PATCHES.md](PATCHES.md) 登记，
> 否则评审直接退回——这是升级上游时能重放补丁的前提。

---

## 质量与验证

> 下表的数字由 `scripts/gen-status-doc.py` 从真实来源现场生成（surefire 报告、vitest / playwright 实跑、
> plugin.json、源码遍历）。`node scripts/invariants/checks/docs-drift.mjs` 会独立重算同一批数字逐项比对，
> 不一致即失败——它不读生成器，所以生成器漏扫或写死同样会被抓出来。

<!-- AUTO-STATS:BEGIN 由 scripts/gen-status-doc.py 生成，勿手改 -->
| 项 | 实测 | 来源 |
|---|---|---|
| 后端测试 | **538** 个（失败 0，错误 0，跳过 0） | `target/invariants/backend-tests.json`（run-all 干净全量跑落盘）（4 模块 / 73 个 XML） |
| 接口授权矩阵 | 12 项（gis 6 / emg 6） | `EndpointAuthorizationMatrixTest` + `EmgEndpointAuthorizationMatrixTest` 的 `@Test` |
| 门户单元测试 | **182** 个（22 个文件，失败 0） | `portal` · vitest 实跑 |
| 插件契约测试 | **120** 个（4 个文件，失败 0） | `geolibre-plugins` · vitest 实跑 |
| 门户 E2E | 14 个用例（4 个 spec 文件） | `portal/e2e` · `playwright test --list` |
| 离线化静态守卫 | 8 项 | `scripts/checks/offline-guard.mjs`（进不变量套件） |
| CI job | 5 个 | `.github/workflows/ci.yml` |
<!-- AUTO-STATS:END -->

其余条目是人工审计记录，不是自动统计：

- **离线化**：真实浏览器 10 轮出口审计（`scripts/live/egress-live-audit.mjs`）的结论是外网请求 0、
  GeoLibre 原生错误提示 0；静态约束由 `scripts/checks/offline-guard.mjs` 钉进不变量套件（条数见上表）。
- **授权实时审计**：`scripts/live/authz-live-audit.mjs` 对真实部署逐端点验证匿名全拒与越权拒绝，硬违规 0；
  端点清单由脚本现场打印，不在文档里写死——端点基线由两块矩阵测试冻结：`EndpointAuthorizationMatrixTest`（gis）与 `EmgEndpointAuthorizationMatrixTest`（emg）。
  上表「接口授权矩阵」一行统计的是这两块测试的 `@Test` 方法数，不是端点个数。
- **CI**：GitHub Actions 推送即跑（job 数见上表），覆盖后端测试、前端构建、不变量套件、
  门户构建 + 单测 + E2E、插件测试与构建。
- **历史缺陷回归**：21 个历史缺陷中 17 个已转为自动化回归测试，4 个环境依赖项逐条说明理由
  （缺陷表与理由在 [docs/项目状态总览.md](docs/项目状态总览.md) 第四节）。
- **变异验证**：对每处修复做最小回退，验证对应测试会变红（防"假测试"）。

测试数字会随开发变化，**最新数字以自动生成的状态文档为准**：
[docs/项目状态总览.md](docs/项目状态总览.md)。

### 为什么强调"测试有效性"

写测试容易，写出**会变红的测试**难。本项目用变异验证兜底：

```bash
node scripts/invariants/mutation-runner.mjs --area gis --jobs 1   # 逐条回退修复，对应测试必须变红
node scripts/invariants/mutation-runner.mjs --list                # 变异登记表条目
```

它抓到过一个真实问题：某个回归测试原本是"源码里包含某字符串"的文本断言，
把对应代码改成 `if (false)` 后测试照样通过——**文本断言可以被死代码满足**。
已改为行为测试。

---

## 文档索引

| 文档 | 内容 |
|---|---|
| [BUILD.md](BUILD.md) | 工具链版本、构建顺序、本地开发、常见构建失败 |
| [PATCHES.md](PATCHES.md) | 对上游 vendored 代码的改动记账 |
| [docs/开发计划.md](docs/开发计划.md) | WBS、依赖关系、验收标准 |
| [docs/项目状态总览.md](docs/项目状态总览.md) | 进度、统计、缺陷记录、阻塞项（脚本自动生成） |
| [docs/部署与运维手册.md](docs/部署与运维手册.md) | 部署拓扑、离线包四步、备份恢复、故障处置 |
| [docs/design/门户拆分方案.md](docs/design/门户拆分方案.md) | 管理端与用户门户拆分：边界、权限模型、Token 双写、验收标准 |

---

## 已知限制

开发环境不具备的条件，这些能力**未做真机验证**，不是"已完成"：

| 项 | 原因 |
|---|---|
| OSGB / BIM 端到端转换 | 本机无 3dtiles 与 ifc2gltf 转换器；产物校验与异常分支已实现并测试 |
| 地形瓦片、锚点纠偏、三维性能调优 | 需真实 DEM / 倾斜摄影模型 |
| 统一身份认证（SSO） | 需对接方认证协议 |
| 国密改造（SM2/SM3/SM4） | 需国密证书与合规密码机 |
| 性能压测、信创环境验证、安全渗透 | 需真实量级数据与客户环境 |
| 多副本部署 | 限流与 nonce 防重放目前是单实例内存实现，多副本需改 Redis |

逐项阻塞原因与已验证部分见
[docs/项目状态总览.md](docs/项目状态总览.md) 第六节。