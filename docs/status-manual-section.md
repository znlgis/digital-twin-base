## 三、总体进度（判断性结论）

| 阶段 | 内容 | 状态 | 说明 |
|---|---|---|---|
| P0 | 环境与工程骨架 | 完成 | Docker 编排、八模块骨架、V1/V4 验证 |
| P1 | 数据面 | 完成 | SHP/CAD/影像入库、编码检测、坐标系推断、MVT 发布、上传分片 |
| P2 | 三维面 | 部分 | 6/12 项；3 项需真实数据或外部工具 |
| P3 | 交互面 | 完成 | 11/11 项；要素 CRUD、模板、权限、书签、出图、插件 |
| P4 | 检索与开放 | 部分 | 4/12 项；剩余需外部条件 |

**代码可独立完成的部分已全部交付。** 剩余任务均依赖外部条件，见第六节。

## 四、历史缺陷与回归覆盖

下表 21 个缺陷是开发过程中真实踩到的。
**其中 17 个已转化为自动化回归测试**，回退修复会让测试变红（见第五节变异验证）。
4 个属环境依赖，无法在单测中复现，逐条说明理由。

| # | 类别 | 缺陷 | 根因 | 回归覆盖 |
|---|---|---|---|---|
| 1 | 数据 | SHP 中文变 ???? | ogr2ogr 默认 ISO-8859-1，生成时写成 0x3f | ✅ `RegressionDataDefectsTest#defect1_*` |
| 2 | 数据 | CAD 中文乱码 | DXF 需 DWGCODEPAGE=ANSI_936 声明 | ✅ `#defect2_*` |
| 3 | 数据 | OGU4J 解析 GeoJSON 失败 | GDAL 输出各 feature 属性键不一致 | ✅ `#defect3_*` |
| 4 | 数据 | 归一化补 null 无效 | fastjson2 默认不序列化 null | ✅ `#defect4_*` |
| 5 | 数据 | crs 字段丢失 | RFC7946=YES 按规范省略 crs | ✅ `#defect5_*` |
| 6 | 数据 | 仿射变换后范围错误 | bbox 未更新且 srid 误设 | ✅ `#defect6_*` |
| 7 | 数据 | 区划树字段名不一致 | 直接下发数据库列名 | ✅ `#defect7_*` |
| 8 | 构建 | 改代码不生效 | Maven 增量编译按 mtime 判断 | ⚠️ 环境依赖，见下 |
| 9 | 构建 | 改 XML 不生效 | 资源文件同样受 mtime 影响 | ⚠️ 环境依赖，见下 |
| 10 | 构建 | JSONB 参数类型推断失败 | stringtype=unspecified 需 PGobject | ✅ `RegressionBuildDeployDefectsTest#defect10_*` |
| 11 | 构建 | @DataSource 注解歧义 | 与 javax.sql.DataSource 同名 | ✅ `#defect11_*` |
| 12 | 接口 | 业务错误码全是 500 | GisBizException 未被全局接管 | ✅ `RegressionApiLibraryDefectsTest#defect12_*` |
| 13 | 接口 | 主键冲突 | 显式插 ID 未推进 PostgreSQL 序列 | ✅ `#defect13_*` |
| 14 | 接口 | 带 body 请求验签失败 | RuoYi 包装器把 body 存私有字段 | ✅ `#defect14_*`（行为测试） |
| 15 | 接口 | 开放接口 401 | Spring Security 抢先拦截 | ✅ `RegressionBuildDeployDefectsTest#defect15_*` |
| 16 | 部署 | 路由全 401 | nginx proxy_pass 无尾斜杠 | ✅ `#defect16_*` |
| 17 | 部署 | 冒烟误报通过 | 只判状态码，RuoYi 对未知路径返回 200 | ✅ `#defect17_*` |
| 18 | 库 | 环未闭合规则测不出 | JTS LinearRing 构造期强校验闭合 | ✅ `RegressionApiLibraryDefectsTest#defect18_*` |
| 19 | 库 | IFC 楼层高程全为 0 | 固定位置正则把 CompositionType 当 Elevation | ✅ `#defect19_*` |
| 20 | 规范 | 3d-tiles-tools validate 不存在 | 0.5.4 无该子命令，analyze 对非法输入仍 exit 0 | ⚠️ 环境依赖，见下 |
| 21 | 规范 | mariadb -v ON_ERROR_STOP 无效 | 客户端把 -v 当 verbose | ⚠️ 环境依赖，见下 |

### 4.1 无法自动化测试的 4 项（逐条理由）

| # | 缺陷 | 为什么无法在单测中复现 |
|---|---|---|
| 8 | 改代码不生效 | 这是 **Maven 增量编译器按文件 mtime 判断** 的行为。单测运行时不存在"构建"环节，无法构造 mtime 场景。属于构建流程约束，已在开发约定中记录（构建前 touch 源文件）。 |
| 9 | 改 XML 不生效 | 同上，`maven-resources-plugin` 同样按 mtime 判断是否拷贝。同一类问题。 |
| 20 | 3d-tiles-tools 无 validate | 这是**第三方工具版本行为**。我们的应对是自研 `TilesetValidator`，而该类的行为**已有 8 个测试覆盖**（`TilesetValidatorTest`）。缺陷本身（工具缺命令）无法用被测项目的测试来锁。 |
| 21 | mariadb -v 语义 | 这是**数据库客户端 CLI 参数语义**，不是被测代码。同一行命令在 CI 脚本里，属于运维脚本问题，已在部署手册记录。 |

> 说明：第 20 项虽然本身不可测，但它的**解决方案**（自研校验器）有完整测试；
> 第 8/9/21 项本质是工具链与脚本约定，不属于应用代码行为。

## 五、变异验证

变异登记表在 `scripts/invariants/mutation/*.json`，由 `scripts/invariants/mutation-runner.mjs` 执行：
每条变异对一处修复做最小回退，跑对应测试，期望**变红**（未打红即判失败）。
不能变红的测试等于没写——它只是恰好和当前代码一起通过。

登记什么、实跑结果是什么，以不变量套件为准，本文不抄一份会过期的列表：

```bash
node scripts/invariants/mutation-runner.mjs --list                  # 登记条数（实时读取登记表）
node scripts/invariants/mutation-runner.mjs --area gis --jobs 1     # 按区域实跑；全量用 --jobs 1
```

实跑结果落盘在 `target/invariants/mutation-report.json`（按区域分文件为 `mutation-report.<area>.json`；
字段 `ok` / `registryTotal` / `executed` / `killed` / `results`）。**`ok=true` 且 `executed == registryTotal == killed` 才算全红**；
只要跑了一部分区域，它就是局部结果，不能当成全量结论。

**截至 2026-12-14：登记 362 条（gis 165 / emg 139 / front 37 / build 21），实跑 362/362 全部变红**
（四个分域 report 均为 `ok=true`、`executed == killed`：gis 165/165、emg 139/139、front 37/37、build 21/21）。
这个数字由 `node scripts/invariants/checks/docs-drift.mjs` 对照 `--list` 与分域 report 现场校验，登记表再增长时守卫会红并提示重生成。

### 5.1 变异验证抓到的一个真实问题

首版的 #14 测试是**源码文本断言**（检查文件里有没有 `RepeatedlyRequestWrapper` 字符串）。
变异验证把它抓了出来：把 `instanceof` 条件改成 `if (false)` 后，
字符串仍在文件里（在强转语句中），测试照样通过。

**源码文本断言可以被死代码满足。** 已改为真调用 `bodyOf()` 的行为测试，变异后正确变红。

## 六、未完成项与阻塞原因

### 6.1 需真实数据/工具

| 项 | 阻塞原因 | 已验证的部分 |
|---|---|---|
| P203 地形瓦片生成 | 需 DEM 数据与地形切片工具 | 无 |
| P207 锚点纠偏工具 | 需真实三维模型验证纠偏效果 | 无 |
| P208 三维性能调优 | 需真实倾斜摄影模型测帧率 | 无 |
| OSGB 端到端转换 | 本机无 3dtiles 转换器 | 目录校验、metadata 解析、产物校验全部完成 |
| BIM 端到端转换 | 本机无 IFC→glTF 转换器 | IFC 楼层解析、异常分支全部完成 |

### 6.2 需外部条件

| 项 | 阻塞原因 |
|---|---|
| P404 统一身份认证 SSO | 需对接方的认证协议与接口文档 |
| P405 国密改造 SM2/SM3/SM4 | 需国密证书与合规密码机 |
| P406 性能压测 | 需真实量级数据（如 20000×20000 影像） |
| P407 信创环境验证 | 需客户现场的信创软硬件 |
| P409 安全测试 | 需安全扫描工具与渗透测试 |
| V5 信创浏览器验证 | 需客户端环境 |

### 6.3 环境限制

| 限制 | 影响 | 应对 |
|---|---|---|
| 沙箱无法访问 Debian 软件源 | Dockerfile.app 的 apt-get install gdal-bin 无法执行 | 镜像打包逻辑已用临时 Dockerfile 验证；生产环境可正常构建 |
| 无 OSGB 转换器 | 三维模型无法真机验证 | 转换命令通过配置注入，缺失时任务明确失败而非静默跳过 |

## 七、偏离设计的项

| 项 | 规范 | 实现 | 原因 |
|---|---|---|---|
| 地图镜像 tag | geolibre_3.13.0-cn.1 | cn.4 | 官方 registry 无 3.13.0 标签，从源码派生构建 |
| MySQL 镜像 | 未明确 | mariadb:11 | Docker Hub 拉取 MySQL 不稳定，MariaDB 11 兼容 |
| 3D Tiles 校验 | 3d-tiles-tools validate | 自研 TilesetValidator | 该版本无 validate 子命令，analyze 不可靠 |
| 应用镜像构建 | 未明确 | 预构建 jar 打包 | 容器内跑 Maven 在受限网络下耗时不可控 |

## 八、技术债

| 项 | 说明 | 优先级 |
|---|---|---|
| 三维转换工具链 | 3dtiles 与 ifc2gltf 需在部署镜像中预装 | 高（影响 P2 验收） |
| 限流实现 | 当前为单实例内存滑动窗口，多副本需改 Redis | 中 |
| nonce 缓存 | 同上 | 中 |
| 任务列表分页 | 当前前端拉前 100 条，数据量大时需服务端分页 | 中 |
| 属性模板编辑 | 只支持字段变更走新版，元数据变更未落库 | 低 |

## 九、结论

本项目在**代码可独立完成的范围内已全部交付**：

- 三栈架构打通（RuoYi + GeoLibre + OGU4J/GDAL）
- 双数据库方案稳定运行
- 数据面全链路可用（SHP/CAD/影像入库 → 发布 → 检索 → 导出）
- 交互面 11 项完整（含 8 个插件）
- 开放接口具备生产级签名鉴权
- 离线部署套件可直接用于内网交付
- **21 个历史缺陷中 17 个已转化为自动化回归测试；变异登记表截至 2026-12-14 共 362 条（gis 165 / emg 139 / front 37 / build 21），实跑 362/362 全部变红（`scripts/invariants/mutation-runner.mjs`，结果见 `target/invariants/mutation-report.*.json`）**

剩余任务均需真实数据、外部工具或客户环境，已在第六节逐项列明阻塞原因。