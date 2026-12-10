#!/usr/bin/env bash
# ============================================================================
# 内网底图数据导入（离线交付用）
#
#   用途：把 Natural Earth 的陆地/湖泊/省级行政区导入 PostGIS 的 basemap_* 表，
#         供 pg_tileserv 出矢量瓦片；门户 /basemap/style.json 直接引用这些表。
#
#   为什么不用外网底图：内网环境访问 tiles.openfreemap.org 全部失败，
#   GeoLibre 默认底图会持续报错；本脚本产出的底图完全本地化。
#
#   用法：./import_basemap.sh [natural-earth 数据目录]
#         缺省从 deploy/basemap/src/ 读取；该目录不入库，首次准备见 docs 部署手册。
# ============================================================================
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DATA_DIR="${1:-$SCRIPT_DIR/../basemap/src}"
PG_DSN="${PG_DSN:-PG:host=127.0.0.1 port=5432 user=gis dbname=gisbase password=gis_dev_pwd}"

log() { printf '\n[%s] %s\n' "$(date '+%H:%M:%S')" "$*"; }

[[ -d "$DATA_DIR" ]] || { echo "!! 数据目录不存在：$DATA_DIR" >&2; exit 1; }

log "导入陆地"
ogr2ogr -f PostgreSQL "$PG_DSN" "$DATA_DIR/ne_10m_land.shp" -nln basemap_land \
    -t_srs EPSG:3857 -lco GEOMETRY_NAME=geom -lco FID=gid -nlt PROMOTE_TO_MULTI -overwrite

log "导入湖泊"
ogr2ogr -f PostgreSQL "$PG_DSN" "$DATA_DIR/ne_10m_lakes.shp" -nln basemap_lakes \
    -t_srs EPSG:3857 -lco GEOMETRY_NAME=geom -lco FID=gid -nlt PROMOTE_TO_MULTI -overwrite

log "导入省级行政区"
ogr2ogr -f PostgreSQL "$PG_DSN" "$DATA_DIR/ne_10m_admin_1_states_provinces.shp" -nln basemap_admin1 \
    -t_srs EPSG:3857 -lco GEOMETRY_NAME=geom -lco FID=gid -nlt PROMOTE_TO_MULTI -overwrite

log "建立空间索引"
psql "host=127.0.0.1 port=5432 user=gis dbname=gisbase password=gis_dev_pwd" -v ON_ERROR_STOP=1 <<'SQL'
CREATE INDEX IF NOT EXISTS basemap_land_geom_idx ON basemap_land USING GIST (geom);
CREATE INDEX IF NOT EXISTS basemap_lakes_geom_idx ON basemap_lakes USING GIST (geom);
CREATE INDEX IF NOT EXISTS basemap_admin1_geom_idx ON basemap_admin1 USING GIST (geom);
ANALYZE basemap_land;
ANALYZE basemap_lakes;
ANALYZE basemap_admin1;
SQL

log "校验：pg_tileserv 应能返回 basemap_land 的 TileJSON"
echo "  curl -s http://127.0.0.1:7800/public.basemap_land.json | head -c 120"
log "完成"
