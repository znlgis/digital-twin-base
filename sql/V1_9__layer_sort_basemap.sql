-- ============================================================================
-- V1_9__layer_sort_basemap.sql
-- 管理端与门户地图职责分离（docs/design/管理端与门户地图职责分离方案.md）
--
-- 三件事（本文件只覆盖 PostgreSQL 侧；菜单在 MySQL，见 V1_10）：
--   1) gis_layer 增加 sort_order：管理端定制门户图层树里的层内顺序
--      （目录顺序由 gis_layer_catalog.sort_order 管，层内顺序此前无处存）
--   2) 新增「底图管理」页面与 gis:basemap:* 权限
--      （gis_basemap 表 V1_0 就建好了，但一直没有接口与页面）
--   3) 底图配置表（gis_basemap 若已存在则跳过）
--
-- 幂等：全部用 IF NOT EXISTS / NOT EXISTS 判断，可重复执行。
-- ============================================================================

-- ---------------------------------------------------------------- 1) 图层排序
ALTER TABLE gis_layer ADD COLUMN IF NOT EXISTS sort_order int NOT NULL DEFAULT 0;

-- 回填：升级前顺序由 order by catalog_id, layer_id 决定，按同样规则初始化，
-- 保证升级后门户里的图层顺序不发生意外变化。
WITH ranked AS (
    SELECT layer_id, row_number() OVER (PARTITION BY catalog_id ORDER BY layer_id) - 1 AS rn
    FROM gis_layer
    WHERE del_flag = '0'
)
UPDATE gis_layer l
SET sort_order = r.rn
FROM ranked r
WHERE l.layer_id = r.layer_id
  AND l.sort_order = 0
  AND r.rn > 0;

COMMENT ON COLUMN gis_layer.sort_order IS '层内排序（同目录内升序），管理端拖拽维护；门户只读';

-- 查询索引：门户/管理端都按 (目录, 顺序) 取
CREATE INDEX IF NOT EXISTS idx_layer_catalog_sort ON gis_layer (catalog_id, sort_order, layer_id)
    WHERE del_flag = '0';

-- ---------------------------------------------------------------- 2) 底图管理
CREATE TABLE IF NOT EXISTS gis_basemap (
    basemap_id     bigserial PRIMARY KEY,
    basemap_name   varchar(100) NOT NULL,
    basemap_type   varchar(32)  NOT NULL,
    url_template   varchar(500) NOT NULL,
    srid           int          NOT NULL DEFAULT 3857,
    min_zoom       int          NOT NULL DEFAULT 3,
    max_zoom       int          NOT NULL DEFAULT 18,
    attribution    varchar(255),
    thumbnail_path varchar(500),
    is_default     char(1)      NOT NULL DEFAULT '0',
    sort_order     int          NOT NULL DEFAULT 0,
    status         char(1)      NOT NULL DEFAULT '0',
    del_flag       char(1)      NOT NULL DEFAULT '0',
    create_by      varchar(64),
    create_time    timestamp    DEFAULT now(),
    update_by      varchar(64),
    update_time    timestamp
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_basemap_default ON gis_basemap (is_default)
    WHERE is_default = '1' AND del_flag = '0';

-- 内置默认底图：指向部署侧 /basemap/style.json（离线版底图样式，见离线化方案 §9）。
-- 管理端可改 url_template 换成现场自建瓦片服务；门户读它决定默认底图。
INSERT INTO gis_basemap (basemap_name, basemap_type, url_template, srid, min_zoom, max_zoom,
                         attribution, is_default, sort_order, status, create_by, create_time)
SELECT '内网底图（Natural Earth）', 'STYLE', '/basemap/style.json', 3857, 3, 18,
       'Natural Earth / 本项目自建', '1', 0, '0', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM gis_basemap WHERE del_flag = '0');

-- 说明：菜单/权限属于 RuoYi 主库（MySQL 的 sys_menu），不在本库执行，
-- 见 sql/V1_10__gis_menu_split.sql（在那里停用「地图/三维图层」并新增「底图管理」）。
