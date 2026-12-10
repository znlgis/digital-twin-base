#!/bin/bash
# ============================================================================
# 离线包导入脚本（WBS-P408 / §11.6 第 2 步）
#
# 职责：校验 sha256 → 逐个 docker load → 核对镜像 tag 与 manifest 一致
#       → 把 web/、portal/ 部署到宿主机 /data/web、/data/portal。
#
# 为什么必须先校验 sha256：
# 离线包经 U 盘/摆渡机传输，损坏概率不低。损坏的镜像能 load 成功，
# 但启动时才报错，排查成本远高于提前校验。
# ============================================================================
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "${SCRIPT_DIR}"

log() { echo "[$(date '+%H:%M:%S')] $*"; }
die() { echo "ERROR: $*" >&2; exit 1; }

log "第 1 步：校验完整性"
[ -f sha256sums.txt ] || die "缺少 sha256sums.txt"
if ! sha256sum -c sha256sums.txt --quiet 2>/dev/null; then
    echo "以下文件校验失败：" >&2
    sha256sum -c sha256sums.txt 2>&1 | grep -v ": OK$" >&2 || true
    die "完整性校验失败，停止导入（不要带病导入）"
fi
log "  校验通过：$(wc -l < sha256sums.txt) 个文件"

log "第 2 步：导入镜像"
[ -d images ] || die "缺少 images 目录"

LOADED=0
for tar in images/*.tar; do
    [ -f "${tar}" ] || continue
    log "  docker load ← ${tar}"
    docker load -i "${tar}" >/dev/null || die "镜像导入失败：${tar}"
    LOADED=$((LOADED + 1))
done
log "  已导入 ${LOADED} 个镜像"

log "第 3 步：核对镜像 tag"
# 从 manifest.json 提取期望的镜像名，逐个确认存在
if command -v python3 >/dev/null 2>&1 && [ -f manifest.json ]; then
    EXPECTED=$(python3 -c "import json;print(chr(10).join(i['name'] for i in json.load(open('manifest.json'))['images']))" 2>/dev/null || true)
    MISSING=0
    while IFS= read -r img; do
        [ -z "${img}" ] && continue
        if ! docker image inspect "${img}" >/dev/null 2>&1; then
            echo "  缺失：${img}" >&2
            MISSING=$((MISSING + 1))
        fi
    done <<< "${EXPECTED}"
    [ "${MISSING}" -eq 0 ] || die "有 ${MISSING} 个镜像缺失"
    log "  全部镜像就位"
else
    log "  （无 python3 或 manifest.json，跳过 tag 核对）"
fi

log "第 4 步：部署前端静态资源"
# 前端 dist 不进镜像，Nginx 靠宿主机目录只读挂载。
# 少了 /data/web 或 /data/portal，Nginx 对 / 与 /portal/ 直接 404——
# 是整个站点打不开，不是前端白屏，现场很容易误判成 Nginx 配置问题。
DATA_ROOT="${DATA_ROOT:-/data}"
[ -d web ]    || die "缺少 web 目录（管理端前端产物）"
[ -d portal ] || die "缺少 portal 目录（门户前端产物）"
mkdir -p "${DATA_ROOT}/web" "${DATA_ROOT}/portal" \
    || die "无法创建 ${DATA_ROOT}/web 或 ${DATA_ROOT}/portal（需要 root 权限）"
cp -a web/.    "${DATA_ROOT}/web/"
cp -a portal/. "${DATA_ROOT}/portal/"
[ -f "${DATA_ROOT}/web/index.html" ]    || die "管理端产物缺少 index.html"
[ -f "${DATA_ROOT}/portal/index.html" ] || die "门户产物缺少 index.html"
log "  已部署：${DATA_ROOT}/web、${DATA_ROOT}/portal"

log "第 5 步：部署内网底图样式"
# 底图样式是地图能否显示的关键：style.json 里的 source 指向 /tilejson/public.basemap_*，
# 数据由 import_basemap.sh 导入 PostGIS（Natural Earth，随包或现场提供）。
[ -f basemap/style.json ] || die "缺少 basemap/style.json（内网底图样式）"
mkdir -p "${DATA_ROOT}/basemap" || die "无法创建 ${DATA_ROOT}/basemap"
cp -a basemap/style.json "${DATA_ROOT}/basemap/style.json"
log "  已部署：${DATA_ROOT}/basemap/style.json"

if [ -x ./import_basemap.sh ]; then
    log "  提示：底图数据表需要执行 ./import_basemap.sh（依赖 GDAL ogr2ogr 与 Natural Earth 数据）"
fi

cat <<EOF

============================================================
镜像导入完成
------------------------------------------------------------
下一步（第 3、4 步）：
  cd deploy
  cp .env.example .env && vi .env      # 修改密码与密钥
  docker compose up -d
  cd .. && ./smoke_test.sh             # 冒烟验证：五项业务 + 门户三项
============================================================
EOF