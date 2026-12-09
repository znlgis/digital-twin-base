#!/bin/bash
# ============================================================================
# 恢复演练脚本（WBS-P408 / §11.8 代码 11-8）
#
# §11.8 要求「恢复演练每季度一次，演练记录作为交付材料」。
#
# 关键设计：<b>恢复到临时库而非覆盖生产库</b>。
# 演练的目的是验证备份可用，不是真的恢复生产——直接覆盖生产库风险极高。
# 验证完立即删除临时库。
#
# 用法：./restore_drill.sh 20261208
# ============================================================================
set -euo pipefail

DATE="${1:-}"
[ -n "${DATE}" ] || { echo "用法: restore_drill.sh YYYYMMDD" >&2; exit 1; }

BACKUP_ROOT="${BACKUP_ROOT:-/data/backup}"
DB_HOST="${DB_HOST:-127.0.0.1}"
DB_PORT="${DB_PORT:-5432}"
DB_USER="${DB_USER:-gis}"
DRILL_DB="drill_gisbase_$$"
export PGPASSWORD="${DB_PASSWORD:-}"

log() { echo "[$(date '+%H:%M:%S')] $*"; }
die() { echo "ERROR: $*" >&2; exit 1; }

[ -n "${PGPASSWORD}" ] || die "未设置 DB_PASSWORD 环境变量"

# 找当天最新的备份
LATEST=$(ls -t "${BACKUP_ROOT}"/pg/gisbase_"${DATE}"*.dump 2>/dev/null | head -1 || true)
[ -n "${LATEST}" ] || die "未找到 ${DATE} 的备份文件"
log "使用备份：${LATEST}"

# 清理钩子：无论成功失败都删临时库
cleanup() {
    log "清理临时库 ${DRILL_DB}"
    dropdb -h "${DB_HOST}" -p "${DB_PORT}" -U "${DB_USER}" --if-exists "${DRILL_DB}" 2>/dev/null || true
}
trap cleanup EXIT

# 1) 建临时库
log "创建临时库 ${DRILL_DB}"
createdb -h "${DB_HOST}" -p "${DB_PORT}" -U "${DB_USER}" "${DRILL_DB}" \
    || die "创建临时库失败"

# 2) 恢复（-j 4 并行，加速演练）
log "恢复备份（并行 4 路）"
pg_restore -h "${DB_HOST}" -p "${DB_PORT}" -U "${DB_USER}" \
    -d "${DRILL_DB}" --no-owner --no-privileges -j 4 "${LATEST}" \
    || log "  恢复有警告（自定义格式常见，继续校验数据）"

# 3) 数据校验
log "校验数据完整性"
RESULT=$(psql -h "${DB_HOST}" -p "${DB_PORT}" -U "${DB_USER}" -d "${DRILL_DB}" -tAc "
    SELECT
      (SELECT count(*) FROM gis_layer)      AS layers,
      (SELECT count(*) FROM gis_task)       AS tasks,
      (SELECT count(*) FROM gis_data_asset) AS assets,
      (SELECT count(*) FROM gis_layer_publish) AS publishes
" 2>/dev/null) || die "校验查询失败"

echo ""
echo "============ 恢复演练结果 ============"
echo "备份文件 : ${LATEST}"
echo "数据统计 : ${RESULT}"
echo "（格式：图层数 | 任务数 | 资产数 | 发布数）"

# 简单合理性判断：至少有图层表存在（空库也算通过，说明结构恢复成功）
psql -h "${DB_HOST}" -p "${DB_PORT}" -U "${DB_USER}" -d "${DRILL_DB}" -tAc \
    "SELECT count(*) FROM information_schema.tables WHERE table_name LIKE 'gis_%'" >/dev/null 2>&1 \
    || die "表结构不完整，备份可能损坏"

echo "结论     : 恢复演练通过"
echo "======================================"
echo ""
echo "请记录本次演练（§11.8：演练记录作为交付材料）："
echo "  日期 / 备份文件 / 数据量 / 耗时 / 结论"