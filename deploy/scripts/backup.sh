#!/bin/bash
# ============================================================================
# 备份脚本（WBS-P408 / §11.8 表 11-5）
#
# 备份三类：数据库（pg_dump + WAL）、NAS 资产（rsync 增量）、配置（Git）。
# 瓦片不备份——可由原始数据重建（表 11-5 明确），这是重要的容量取舍。
#
# RTO 30 分钟 / RPO 5 分钟：全量 dump 每日，WAL 每 5 分钟归档。
#
# 用法：
#   ./backup.sh              全量备份（数据库 + 资产）
#   ./backup.sh db           只备份数据库
#   ./backup.sh assets       只备份资产
# ============================================================================
set -euo pipefail

MODE="${1:-all}"
BACKUP_ROOT="${BACKUP_ROOT:-/data/backup}"
DB_HOST="${DB_HOST:-127.0.0.1}"
DB_PORT="${DB_PORT:-5432}"
DB_NAME="${DB_NAME:-gisbase}"
DB_USER="${DB_USER:-gis}"
# 密码从环境变量读，不接受命令行明文（会进 shell 历史与 ps 输出）
export PGPASSWORD="${DB_PASSWORD:-}"

RETENTION_DAYS="${RETENTION_DAYS:-30}"
DATE=$(date +%Y%m%d_%H%M%S)

log() { echo "[$(date '+%H:%M:%S')] $*"; }
die() { echo "ERROR: $*" >&2; exit 1; }

[ -n "${PGPASSWORD}" ] || die "未设置 DB_PASSWORD 环境变量"

# ---------------------------------------------------------------- 数据库
backup_db() {
    local dir="${BACKUP_ROOT}/pg"
    mkdir -p "${dir}"
    local file="${dir}/gisbase_${DATE}.dump"

    log "备份数据库 ${DB_NAME} → ${file}"
    # -Fc 自定义格式：支持并行恢复（-j），比纯文本快得多
    pg_dump -h "${DB_HOST}" -p "${DB_PORT}" -U "${DB_USER}" \
        -Fc -Z 6 -f "${file}" "${DB_NAME}" \
        || die "pg_dump 失败"

    [ -s "${file}" ] || die "备份文件为空：${file}"
    local size
    size=$(du -h "${file}" | cut -f1)
    log "  完成：${size}"

    # 校验备份可读（不做恢复，只读目录）——避免备份"成功"但实际损坏
    pg_restore --list "${file}" >/dev/null 2>&1 \
        || die "备份文件无法读取，可能已损坏：${file}"
    log "  校验通过（pg_restore --list）"
}

# ---------------------------------------------------------------- 资产
backup_assets() {
    local dir="${BACKUP_ROOT}/assets"
    mkdir -p "${dir}"
    log "增量备份资产 /data → ${dir}"
    # rsync 增量：只传变化文件；--delete-after 保持镜像一致
    rsync -a --delete-after --exclude=backup \
        /data/assets /data/exports /data/3dtiles "${dir}/" \
        || die "rsync 失败"
    log "  完成"
}

# ---------------------------------------------------------------- 清理
purge_old() {
    log "清理 ${RETENTION_DAYS} 天前的备份（表 11-5：保留 30 天）"
    find "${BACKUP_ROOT}/pg" -name "gisbase_*.dump" -mtime "+${RETENTION_DAYS}" -delete 2>/dev/null || true
    log "  完成"
}

# ---------------------------------------------------------------- 执行
case "${MODE}" in
    db)     backup_db ;;
    assets) backup_assets ;;
    all)
        backup_db
        backup_assets
        purge_old
        ;;
    *)
        die "未知模式：${MODE}（支持 db / assets / all）"
        ;;
esac

# 汇总
echo ""
echo "备份完成：$(du -sh "${BACKUP_ROOT}" 2>/dev/null | cut -f1) 总计"