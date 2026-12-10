#!/bin/bash
# ============================================================================
# 离线包制作脚本（WBS-P408 / 详细设计 §11.6 代码 11-6）
#
# 用途：在<b>联网环境</b>制作离线包，拷入政务内网导入。
# 政务内网无法访问互联网，所有镜像与依赖必须打进包里，
# §11.6 明确「导入步骤固定四步，不允许现场临时下载」。
#
# 产物结构：
#   offline-YYYYMMDD/
#     ├── images/     7 个镜像 tar（应用/地图/基础）
#     ├── deploy/     compose + nginx 配置 + Dockerfile + .env.example
#     ├── web/        管理端前端产物（ruoyi-ui/dist）→ /data/web
#     ├── portal/     门户前端产物（portal/dist）    → /data/portal
#     ├── sql/        初始化与升级脚本
#     ├── docs/       部署手册
#     ├── manifest.json   版本与内容登记
#     ├── sha256sums.txt  校验清单
#     ├── import.sh       导入脚本（内网执行）
#     └── smoke_test.sh   冒烟验证：五项业务 + 门户三项（§11.6）
# ============================================================================
set -euo pipefail

# ---------------------------------------------------------------- 参数
OUT_DIR="${1:-offline-$(date +%Y%m%d)}"
APP_IMAGE="${APP_IMAGE:-ruoyi-app:1.0.0}"
GEOLIBRE_IMAGE="${GEOLIBRE_IMAGE:-geolibre:3.13.0-cn.4}"

# 基础镜像清单（§11.6 表 11-3）
POSTGIS_IMAGE="postgis/postgis:16-3.5"
NGINX_IMAGE="nginx:1.30"
REDIS_IMAGE="redis:7-alpine"
MYSQL_IMAGE="mariadb:11"
TILESERV_IMAGE="pramsey/pg_tileserv:latest"

log() { echo "[$(date '+%H:%M:%S')] $*"; }
die() { echo "ERROR: $*" >&2; exit 1; }

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"

# ---------------------------------------------------------------- 前置检查
log "检查 docker 可用性"
command -v docker >/dev/null 2>&1 || die "未找到 docker"

log "创建目录：${OUT_DIR}"
mkdir -p "${OUT_DIR}"/{images,deploy,web,portal,sql,docs}
cd "${OUT_DIR}"

# ---------------------------------------------------------------- 导出镜像
# 逐个检查镜像是否存在：缺失时直接报错，不能静默跳过——
# 离线包少一个镜像，内网导入时才会发现，返工成本极高。
save_image() {
    local image="$1"
    local outfile="$2"
    log "检查镜像 ${image}"
    docker image inspect "${image}" >/dev/null 2>&1 \
        || die "镜像不存在：${image}（请先构建或拉取）"
    log "导出 ${image} → images/${outfile}"
    docker save "${image}" -o "images/${outfile}"
    [ -s "images/${outfile}" ] || die "镜像导出为空：${outfile}"
}

save_image "${APP_IMAGE}"      "ruoyi-app_1.0.0.tar"
save_image "${GEOLIBRE_IMAGE}" "geolibre_3.13.0-cn.4.tar"
save_image "${POSTGIS_IMAGE}"  "postgis_16-3.5.tar"
save_image "${NGINX_IMAGE}"    "nginx_1.30.tar"
save_image "${REDIS_IMAGE}"    "redis_7-alpine.tar"
save_image "${MYSQL_IMAGE}"    "mariadb_11.tar"
save_image "${TILESERV_IMAGE}" "tileserv.tar"

# ---------------------------------------------------------------- 拷贝部署文件
log "拷贝部署文件"
[ -f "${REPO_ROOT}/deploy/docker-compose.yml" ] || die "缺少 deploy/docker-compose.yml"
cp "${REPO_ROOT}/deploy/docker-compose.yml" deploy/
cp "${REPO_ROOT}/deploy/Dockerfile.app"     deploy/
mkdir -p deploy/nginx/conf.d
cp -r "${REPO_ROOT}/deploy/nginx/." deploy/nginx/
# 地图应用部署策略：prod.json 只提供能力与插件基线，
# 真实白名单由 .env 的 GEOLIBRE_EMBED_ORIGINS 注入。缺目录会导致容器启动失败。
if [ -d "${REPO_ROOT}/deploy/deployment" ]; then
    mkdir -p deploy/deployment
    cp -r "${REPO_ROOT}/deploy/deployment/." deploy/deployment/
    log "  已拷贝 deployment 策略"
else
    die "缺少 deploy/deployment 目录（地图应用策略）"
fi
[ -f "${REPO_ROOT}/deploy/.env.example" ] && cp "${REPO_ROOT}/deploy/.env.example" deploy/

# ---------------------------------------------------------------- 前端产物
# 前端 dist 不进镜像，由 Nginx 从宿主机 /data 只读挂载（/data/web、/data/portal）。
# 必须打进离线包：政务内网没有 npm 也没有外网源，现场补构建是不可能的。
# 缺失时直接报错——少一个 dist，内网导入后整个站点 404，返工成本极高。
log "收集前端构建产物"
collect_frontend() {
    local src="$1"
    local dest="$2"
    local label="$3"
    [ -d "${REPO_ROOT}/${src}" ] \
        || die "缺少 ${src}（${label}未构建，请先在联网环境跑 npm run build:prod）"
    [ -f "${REPO_ROOT}/${src}/index.html" ] \
        || die "${src} 里没有 index.html，构建产物不完整"
    mkdir -p "${dest}"
    cp -r "${REPO_ROOT}/${src}/." "${dest}/"
    log "  ${label}：${src} → ${dest}/"
}
collect_frontend "ruoyi-ui/dist" "web"    "管理端"
collect_frontend "portal/dist"   "portal" "门户"

# 内网底图：MapLibre style + 底图数据表（SQL 由 import_basemap.sh 导入 PostGIS）。
# 外网底图在内网不可达，这份 style 是地图能否显示的关键，缺了地图就是空白底图。
log "收集内网底图 style"
[ -f "${REPO_ROOT}/deploy/basemap/style.json" ] \
    || die "缺少 deploy/basemap/style.json（内网底图样式，必须随包交付）"
mkdir -p basemap
cp "${REPO_ROOT}/deploy/basemap/style.json" basemap/
log "  basemap/style.json → basemap/"
cp "${REPO_ROOT}/deploy/scripts/import_basemap.sh" ./import_basemap.sh
chmod +x import_basemap.sh

# ---------------------------------------------------------------- SQL
log "拷贝 SQL 脚本"
[ -d "${REPO_ROOT}/sql" ] || die "缺少 sql 目录"
cp "${REPO_ROOT}/sql"/*.sql sql/ 2>/dev/null || true
COUNT=$(ls -1 sql/*.sql 2>/dev/null | wc -l)
[ "${COUNT}" -gt 0 ] || die "sql 目录没有 SQL 脚本"
log "  已拷贝 ${COUNT} 个 SQL 脚本"

# ---------------------------------------------------------------- 导入与冒烟脚本
log "生成导入与冒烟脚本"
cp "${REPO_ROOT}/deploy/scripts/import.sh"     ./import.sh
cp "${REPO_ROOT}/deploy/scripts/smoke_test.sh" ./smoke_test.sh
chmod +x import.sh smoke_test.sh

# ---------------------------------------------------------------- 文档
log "生成部署说明"
cat > docs/README.md <<'DOC'
# 离线包部署说明

## 一、校验完整性（第 1 步）

    sha256sum -c sha256sums.txt

任何一项失败立即停止，不要继续导入——损坏的镜像导入后会在启动阶段报错，更难排查。

## 二、导入镜像与前端产物（第 2 步）

    ./import.sh

脚本会逐个 docker load，校验导入后的镜像 tag 与 manifest.json 一致，再把包内
`web/`、`portal/` 拷到宿主机 `/data/web`、`/data/portal`（Nginx 只读挂载）。

前端 dist 不在镜像里，缺了这两个目录 Nginx 对 `/` 与 `/portal/` 会直接 404，
表现是整个站点打不开，不是前端白屏。数据目录不在 `/data` 时用
`DATA_ROOT=/your/data ./import.sh` 指定。

## 三、配置环境（第 3 步）

    cd deploy
    cp .env.example .env
    vi .env

**必须修改的项**：
- DB_PASSWORD / MYSQL_ROOT_PASSWORD / REDIS_PASSWORD：改成现场密码
- GIS_OPEN_APP_SECRETS：开放接口应用密钥（生产必须更换，不能沿用演示值）

## 四、启动与验证（第 4 步）

    docker compose up -d
    ./smoke_test.sh

**五项业务冒烟（§11.6）：登录、底图加载、SHP 上图、三维加载、标准出图；
另加门户三项：门户首页、门户接口匿名拦截、管理端接口不回归。
任一项失败停止上线。**

## 常见问题

- 容器起不来先看 `docker compose logs <service>`
- postgis 首次初始化需要 30~60 秒，期间 app 会重试连接
- 若 443 无证书会导致 nginx 启动失败，离线内网可先只用 80
DOC

# ---------------------------------------------------------------- manifest
log "生成 manifest.json"
BUILD_DATE=$(date -u +%Y-%m-%dT%H:%M:%SZ)
GIT_COMMIT=$(cd "${REPO_ROOT}" && git rev-parse --short HEAD 2>/dev/null || echo "unknown")

SQL_JSON=$(ls -1 sql/*.sql 2>/dev/null | sed 's/.*/"&"/' | paste -sd, - 2>/dev/null || echo "")

cat > manifest.json <<EOF
{
  "packageVersion": "1.0.0",
  "buildDate": "${BUILD_DATE}",
  "gitCommit": "${GIT_COMMIT}",
  "images": [
    { "name": "${APP_IMAGE}",      "file": "images/ruoyi-app_1.0.0.tar",      "role": "应用与 worker 共用" },
    { "name": "${GEOLIBRE_IMAGE}", "file": "images/geolibre_3.13.0-cn.4.tar", "role": "地图应用" },
    { "name": "${POSTGIS_IMAGE}",  "file": "images/postgis_16-3.5.tar",      "role": "GIS 数据库" },
    { "name": "${NGINX_IMAGE}",    "file": "images/nginx_1.30.tar",          "role": "统一入口" },
    { "name": "${REDIS_IMAGE}",    "file": "images/redis_7-alpine.tar",      "role": "缓存" },
    { "name": "${MYSQL_IMAGE}",    "file": "images/mariadb_11.tar",          "role": "RuoYi 控制面数据库" },
    { "name": "${TILESERV_IMAGE}", "file": "images/tileserv.tar",            "role": "矢量瓦片服务" }
  ],
  "frontend": [
    { "name": "管理端", "source": "ruoyi-ui/dist", "dir": "web",    "target": "/data/web" },
    { "name": "门户",   "source": "portal/dist",   "dir": "portal", "target": "/data/portal" }
  ],
  "sqlScripts": [${SQL_JSON}],
  "smokeTests": ["登录", "底图加载", "SHP 上图", "三维加载", "标准出图", "门户首页加载", "门户接口匿名拦截", "管理端接口不回归"]
}
EOF

# ---------------------------------------------------------------- 校验清单
log "生成 sha256sums.txt"
find images deploy web portal sql docs -type f | sort | xargs sha256sum > sha256sums.txt
sha256sum manifest.json import.sh smoke_test.sh >> sha256sums.txt

# ---------------------------------------------------------------- 汇总
TOTAL_SIZE=$(du -sh . | cut -f1)
IMG_COUNT=$(ls -1 images/*.tar | wc -l)
cat <<EOF

============================================================
离线包制作完成
------------------------------------------------------------
目录    : ${OUT_DIR}
镜像    : ${IMG_COUNT} 个
前端    : 管理端 web/、门户 portal/
SQL     : $(ls -1 sql/*.sql | wc -l) 个
总大小  : ${TOTAL_SIZE}
校验项  : $(wc -l < sha256sums.txt) 个文件

下一步：把整个目录拷入内网，按 docs/README.md 四步导入
============================================================
EOF