# 构建说明（BUILD）

本项目采用 **vendored 单仓 + 无制品仓库** 的最短构建链路。构建顺序固定，顺序颠倒会因找不到 `ogu4j:1.0.0` 而失败。

---

## 1. 工具链版本（锁定）

| 类别 | 工具 | 版本 | 校验 |
|---|---|---|---|
| 后端 | OpenJDK | **17.0.x** | `java -version` |
| 后端 | Maven | **3.9.x**（≥3.8.6） | `mvn -v` |
| 前端 | Node.js | 22.x LTS | `node -v` |
| 前端 | pnpm | 9.x | `pnpm -v` |
| 容器 | Docker + compose | 20.10+ / v2 | `docker compose version` |
| 数据库 | psql 客户端 | 16 | `psql --version` |
| 空间 | GDAL 命令行 | 3.13 | `gdalinfo --version` |

> 版本纪律：升级须先登记 → 跑契约用例 → 再合主干。禁止个人分支擅升 Spring Boot / GeoTools / GDAL。

本机工具链位置见 `.toolchain.env`（不提交，含绝对路径）；若不存在，请按第 2 节手动配置。

---

## 2. 首次环境准备

```bash
# 1) 工具链（本机已有解压形态时跳过）
export JAVA_HOME=<jdk17 目录>
export PATH="$JAVA_HOME/bin:$MAVEN_HOME/bin:$PATH"

# 2) 拉取 OGU4J 子模块（首次克隆后必须执行一次）
git submodule update --init --recursive

# 3) 校验
java -version && mvn -v && node -v && docker compose version
```

---

## 3. 构建顺序

```bash
# 1) 先构建自有的 OGU4J（submodule，可改）→ 安装到本地 ~/.m2
mvn -q -f vendor/ogu4j/pom.xml clean install -DskipTests

# 2) 再构建若依基线（vendored，改动登记在 PATCHES.md）
mvn -q -f ruoyi/pom.xml install -DskipTests

# 3) 最后构建业务模块与应用
mvn -q -f pom.xml -pl ruoyi-gis -am clean package -DskipTests

# 4) 前端与插件
(cd ruoyi-ui && npm ci && npm run build)
(cd geolibre-plugins && pnpm install --frozen-lockfile && pnpm build:all)

# 5) 派生地图镜像（GeoLibre 固定版本包）
(cd geolibre-image && ./build.sh)
```

一键脚本：`./build.sh`（内容同上，带 `set -euo pipefail` 与步骤计时）。

---

## 4. 本地开发启动

开发期采用 **容器起依赖、代码跑本机**：

```bash
# 依赖服务（postgis / redis / geolibre / pg_tileserv）
cd deploy && docker compose -f docker-compose.dev.yml up -d

# 数据库初始化
psql -h 127.0.0.1 -p 5432 -U gis -d gisbase -f sql/V1_0__init.sql

# 后端（ruoyi-admin 主类，dev profile）
# 注意：三个运行时路径有默认值，Windows 本机需显式设置，否则会落到盘根或 /data：
#   RUOYI_PROFILE  上传根目录（默认 /home/ruoyi/uploadPath）
#   LOG_PATH       日志目录（默认 /home/ruoyi/logs）
#   GIS_DATA_ROOT  GIS 数据根目录（默认 /data）；worker 的 TaskDispatcher 还读取系统属性 -Dgis.data.root
# 推荐用本地脚本启动（自动指向 D:\work\data\gis\web 下的 ruoyi\uploadPath、home\ruoyi\logs、data）：
pwsh -File scripts/run-backend-local.ps1              # 前台
pwsh -File scripts/run-backend-local.ps1 -Background  # 后台
# 或在当前 shell 设置后自行启动：
#   $env:RUOYI_PROFILE='D:\work\data\gis\web\ruoyi\uploadPath'
#   $env:LOG_PATH='D:\work\data\gis\web\home\ruoyi\logs'
#   $env:GIS_DATA_ROOT='D:\work\data\gis\web\data'
#   mvn -pl ruoyi-admin -am spring-boot:run -Dspring-boot.run.profiles=dev `
#       -Dspring-boot.run.jvmArguments="-Dgis.data.root=$env:GIS_DATA_ROOT"

# 前端
cd ruoyi-ui && npm install && npm run dev

# 改插件后重建并重启地图应用
cd geolibre-plugins && pnpm build:all && cd ../geolibre-image && ./build.sh --inject-only
```

---

## 4.1 不变量套件（提交前必跑）

构建通过只证明「编译得过」，不证明「行为还对」。可证伪的断言集中在 `scripts/invariants/`：

```bash
node scripts/invariants/run-all.mjs --fast     # 秒级静态守卫，提交前跑这个
node scripts/invariants/run-all.mjs            # 全量：静态 + 三套前端单测 + 后端单测 + 变异验证
```

| 检查 | 钉住什么 | 改坏后的现象 |
|---|---|---|
| `offline-guard` | 默认底图 / Cesium 影像 / 插件 registry 必须本地 | 内网打开地图黑屏或一直转圈 |
| `contract-check` | mock 字段与后端响应字段一致 | E2E 全绿，但测的是一个不存在的接口 |
| `frontend-contract` | layerCode 传递、setBasemap、kill-sw、镜像 tag、embedOrigins | 三维恒不可用、内网底图不生效、旧缓存供旧页面 |
| `sql-ownership` / `frontend-boundary` | 迁移脚本与前端页面的分层归属 | schema 串库、页面互相 import |
| `rest-contract` | **159 个** REST 端点的路径 / 动词 / 权限串指纹 | 端点悄悄改名、漏加 `@PreAuthorize` |
| `sql-immutable` | **18 个**已入库迁移脚本只读 | 线上跑过的脚本被改，新旧环境 schema 分叉 |
| `skip-ledger` | 默认 `mvn test` 跳过数 = 环境台账条数 | 用 skip 假装通过 |
| `docs-drift` | 文档数字与现场重算逐项相等 | 文档写 179 个测试、实际 485 |
| `plugin-manifest` | 14 个插件（8 平台 + 6 业务）清单自洽 | 插件少一个、id 与目录名不一致 |
| `test-ratchet` | 各区域已编写测试数只许涨 | 为了让构建变绿而删测试 |

有意变更契约时（新增端点、新增迁移、插件增减）：对应守卫都支持 `--update` 重新冻结基线，
**基线文件的变化必须出现在同一个 PR 里并人工审阅 diff** —— 改基线就是改契约，不是改配置。

变异验证单独跑：

```bash
node scripts/invariants/mutation-runner.mjs --list                 # 看全部变异条目
node scripts/invariants/mutation-runner.mjs --area gis --jobs 1    # 按区域跑
```

判定语义是「变异后测试必须变红」：变异无效、或变异后测试仍通过，都算失败。
登记表与写法约定见 `scripts/invariants/README.md`。
---

## 5. 依赖来源与锁定

| 依赖 | 来源 | 锁定方式 | 落地位置 |
|---|---|---|---|
| 若依及其依赖 | Maven 中央仓 + OSGeo 仓库 | 父 pom `dependencyManagement` | `ruoyi/pom.xml` |
| OGU4J | `vendor/ogu4j` 源码现场构建后 install | submodule 指针（commit） | `vendor/ogu4j` |
| GeoLibre | 固定版本 tar 包 + sha256 校验 | `geolibre-image/VERSION` | `geolibre-image/build-cache` |
| 前端 npm | npm 公共源 | `package-lock.json` / `pnpm-lock.yaml` | `ruoyi-ui`、`geolibre-plugins` |
| 容器基础镜像 | Docker 公共源 | compose 固定 tag | `deploy/docker-compose.yml` |

三份锁文件（`package-lock.json`、`pnpm-lock.yaml`、`geolibre-image/VERSION`）是离线可复现构建的前提，变更须在提交说明中注明原因与影响范围。

---

## 6. 常见构建失败

| 现象 | 原因 | 处理 |
|---|---|---|
| `Could not resolve com.znlgis.ogu4j:ogu4j:1.0.0` | 未先 install OGU4J | 按第 3 节步骤 1 先 install |
| GeoTools 依赖解析失败 | 缺 OSGeo 仓库 | 检查 pom 中 `repo.osgeo.org` 仓库配置与网络 |
| `UnsatisfiedLinkError`（GDAL） | 原生库与 JNI 版本不一致 | 容器内固定 GDAL 3.13；启动自检版本号 |
| 前端 `node-sass` 类编译失败 | Node 版本偏离 22 | 切回 Node 22 LTS |
| compose 容器反复重启 | 端口占用或数据卷权限 | `docker compose logs <svc>`；检查 5432/6379/8081/7800 |
