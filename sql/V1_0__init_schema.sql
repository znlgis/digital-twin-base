-- ============================================================================
-- V1_0__init_schema.sql
-- 基础数字孪生底座 —— 初始化结构脚本
--
-- 依据：详细设计说明书 V1.1 第 5 章（5.3 图层组 / 5.4 数据组 / 5.5 交互与基础组）
-- 约定：
--   1) 库为 PostgreSQL 16 + PostGIS 3.5，字符集 UTF-8，时区 Asia/Shanghai
--   2) 全部语句幂等（IF NOT EXISTS / ON CONFLICT），可重复执行
--   3) 已归档脚本禁止修改，修正用新脚本（Flyway 校验和约束）
--   4) 业务表统一 gis_ 前缀，要素物理表 lyr_ 前缀
--
-- 执行：psql -h 127.0.0.1 -p 5432 -U gis -d gisbase -f sql/V1_0__init_schema.sql
-- ============================================================================

-- ---------------------------------------------------------------- 扩展
CREATE EXTENSION IF NOT EXISTS postgis;
CREATE EXTENSION IF NOT EXISTS pg_trgm;
CREATE EXTENSION IF NOT EXISTS "uuid-ossp";

-- 统一时区（会话级；生产以实例参数为准）
SET TIME ZONE 'Asia/Shanghai';


-- ============================================================================
-- 一、图层组（6 张）：目录、图层、发布、模板、字段、权限
-- ============================================================================

-- 5.3.1 图层目录
CREATE TABLE IF NOT EXISTS gis_layer_catalog (
    catalog_id    bigserial PRIMARY KEY,
    parent_id     bigint       NOT NULL DEFAULT 0,
    catalog_name  varchar(100) NOT NULL,
    catalog_code  varchar(64)  NOT NULL,
    sort_order    int          NOT NULL DEFAULT 0,
    icon          varchar(64),
    status        char(1)      NOT NULL DEFAULT '0',
    del_flag      char(1)      NOT NULL DEFAULT '0',
    create_by     varchar(64),
    create_time   timestamp    DEFAULT now(),
    update_by     varchar(64),
    update_time   timestamp
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_catalog_code ON gis_layer_catalog (catalog_code) WHERE del_flag = '0';
CREATE INDEX IF NOT EXISTS idx_catalog_parent ON gis_layer_catalog (parent_id);
COMMENT ON TABLE gis_layer_catalog IS '图层目录（树形分组）';
COMMENT ON COLUMN gis_layer_catalog.parent_id IS '父目录 ID，0 为根';
COMMENT ON COLUMN gis_layer_catalog.status IS '状态：0 正常 1 停用';

-- 5.3.2 图层元数据
CREATE TABLE IF NOT EXISTS gis_layer (
    layer_id       bigserial PRIMARY KEY,
    catalog_id     bigint       NOT NULL,
    layer_name     varchar(200) NOT NULL,
    layer_code     varchar(64)  NOT NULL,
    table_name     varchar(128),
    layer_type     varchar(32)  NOT NULL,
    geometry_type  varchar(32),
    srid           int          NOT NULL DEFAULT 4490,
    publish_srid   int          NOT NULL DEFAULT 3857,
    template_id    bigint,
    data_source    varchar(32)  NOT NULL DEFAULT 'MANUAL',
    asset_id       bigint,
    bbox           geometry(Polygon, 4490),
    feature_count  int          NOT NULL DEFAULT 0,
    min_zoom       int          NOT NULL DEFAULT 3,
    max_zoom       int          NOT NULL DEFAULT 18,
    style_json     text,
    is_public      char(1)      NOT NULL DEFAULT '0',
    status         char(1)      NOT NULL DEFAULT '0',
    del_flag       char(1)      NOT NULL DEFAULT '0',
    create_by      varchar(64),
    create_time    timestamp    DEFAULT now(),
    update_by      varchar(64),
    update_time    timestamp
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_layer_code  ON gis_layer (layer_code) WHERE del_flag = '0';
CREATE UNIQUE INDEX IF NOT EXISTS uk_layer_table ON gis_layer (table_name) WHERE table_name IS NOT NULL AND del_flag = '0';
CREATE INDEX IF NOT EXISTS idx_layer_catalog ON gis_layer (catalog_id);
CREATE INDEX IF NOT EXISTS idx_layer_status  ON gis_layer (status, del_flag);
CREATE INDEX IF NOT EXISTS idx_layer_bbox    ON gis_layer USING gist (bbox);
COMMENT ON TABLE gis_layer IS '图层元数据';
COMMENT ON COLUMN gis_layer.layer_type IS '类型：VECTOR / TILESET3D / RASTER / TERRAIN / BASEMAP';
COMMENT ON COLUMN gis_layer.geometry_type IS '几何类型：POINT / LINESTRING / POLYGON / MULTIPOINT / MULTILINESTRING / MULTIPOLYGON / GEOMETRY';
COMMENT ON COLUMN gis_layer.data_source IS '来源：MANUAL 绘制 / UPLOAD 上传 / SYSTEM 系统生成';
COMMENT ON COLUMN gis_layer.status IS '状态：0 正常 1 停用 2 草稿';

-- 5.3.3 服务发布记录
CREATE TABLE IF NOT EXISTS gis_layer_publish (
    publish_id     bigserial PRIMARY KEY,
    layer_id       bigint       NOT NULL,
    service_type   varchar(32)  NOT NULL,
    service_url    varchar(500) NOT NULL,
    srid           int          NOT NULL DEFAULT 3857,
    version        varchar(32)  NOT NULL,
    publish_status char(1)      NOT NULL DEFAULT '0',
    publish_time   timestamp    DEFAULT now(),
    offline_time   timestamp,
    create_by      varchar(64),
    create_time    timestamp    DEFAULT now()
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_publish_ver ON gis_layer_publish (layer_id, version, service_type);
CREATE INDEX IF NOT EXISTS idx_publish_layer  ON gis_layer_publish (layer_id, publish_status);
CREATE INDEX IF NOT EXISTS idx_publish_active ON gis_layer_publish (layer_id) WHERE offline_time IS NULL;
COMMENT ON TABLE gis_layer_publish IS '服务发布记录（线性版本）';
COMMENT ON COLUMN gis_layer_publish.service_type IS '服务类型：MVT / WMS / WMTS / TILES3D / TERRAIN';
COMMENT ON COLUMN gis_layer_publish.publish_status IS '状态：0 发布中 1 已发布 2 已下线 3 发布失败';
COMMENT ON COLUMN gis_layer_publish.offline_time IS '下线时间，NULL 表示当前有效';

-- 5.3.4 属性模板
CREATE TABLE IF NOT EXISTS gis_feature_template (
    template_id   bigserial PRIMARY KEY,
    template_name varchar(100) NOT NULL,
    template_code varchar(64)  NOT NULL,
    field_defs    jsonb        NOT NULL DEFAULT '[]'::jsonb,
    default_style jsonb,
    remark        varchar(500),
    del_flag      char(1)      NOT NULL DEFAULT '0',
    create_by     varchar(64),
    create_time   timestamp    DEFAULT now(),
    update_by     varchar(64),
    update_time   timestamp
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_template_code ON gis_feature_template (template_code) WHERE del_flag = '0';
COMMENT ON TABLE gis_feature_template IS '属性模板（字段可配置，不内置业务字段）';
COMMENT ON COLUMN gis_feature_template.field_defs IS '字段定义数组，元素含 key/label/type/required/options/validation';

-- 5.3.5 图层字段（物化与映射）
CREATE TABLE IF NOT EXISTS gis_layer_field (
    field_id    bigserial PRIMARY KEY,
    layer_id    bigint       NOT NULL,
    field_key   varchar(64)  NOT NULL,
    field_label varchar(100),
    field_type  varchar(32)  NOT NULL,
    column_name varchar(64),
    is_indexed  char(1)      NOT NULL DEFAULT '0',
    sort_order  int          NOT NULL DEFAULT 0,
    create_time timestamp    DEFAULT now()
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_layer_field ON gis_layer_field (layer_id, field_key);
COMMENT ON TABLE gis_layer_field IS '图层字段物化与映射';
COMMENT ON COLUMN gis_layer_field.field_type IS '字段类型：string / number / date / select / multiselect / bool / text';
COMMENT ON COLUMN gis_layer_field.column_name IS '物化列名，为空表示仅存于 props jsonb';

-- 5.3.6 图层权限
CREATE TABLE IF NOT EXISTS gis_layer_permission (
    perm_id      bigserial PRIMARY KEY,
    layer_id     bigint      NOT NULL,
    subject_type varchar(16) NOT NULL,
    subject_id   bigint      NOT NULL,
    perm_level   varchar(16) NOT NULL,
    create_by    varchar(64),
    create_time  timestamp   DEFAULT now()
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_layer_perm ON gis_layer_permission (layer_id, subject_type, subject_id);
CREATE INDEX IF NOT EXISTS idx_perm_subject ON gis_layer_permission (subject_type, subject_id);
COMMENT ON TABLE gis_layer_permission IS '图层级数据权限（设计说明书 1.2 节补充落表）';
COMMENT ON COLUMN gis_layer_permission.subject_type IS '授权对象类型：USER / ROLE / DEPT';
COMMENT ON COLUMN gis_layer_permission.perm_level IS '权限级别：READ / EDIT / MANAGE';


-- ============================================================================
-- 二、数据组（4 张）：资产、分片、任务、任务日志
-- ============================================================================

-- 5.4.1 数据资产
CREATE TABLE IF NOT EXISTS gis_data_asset (
    asset_id     bigserial PRIMARY KEY,
    asset_name   varchar(255) NOT NULL,
    asset_type   varchar(32)  NOT NULL,
    storage_path varchar(500) NOT NULL,
    file_size    bigint       NOT NULL,
    file_md5     varchar(64)  NOT NULL,
    origin_srid  int,
    bbox         geometry(Polygon, 4490),
    meta_json    jsonb        NOT NULL DEFAULT '{}'::jsonb,
    upload_by    varchar(64),
    upload_time  timestamp    DEFAULT now(),
    status       char(1)      NOT NULL DEFAULT '0',
    del_flag     char(1)      NOT NULL DEFAULT '0'
);
CREATE INDEX IF NOT EXISTS idx_asset_md5    ON gis_data_asset (file_md5);
CREATE INDEX IF NOT EXISTS idx_asset_type   ON gis_data_asset (asset_type, status);
CREATE INDEX IF NOT EXISTS idx_asset_upload ON gis_data_asset (upload_by, upload_time DESC);
COMMENT ON TABLE gis_data_asset IS '数据资产（原始文件登记）';
COMMENT ON COLUMN gis_data_asset.asset_type IS '类型：SHP / CAD / ORTHO / OSGB / IFC / DEM / OTHER';
COMMENT ON COLUMN gis_data_asset.status IS '状态：0 已上传 1 已处理 2 处理失败';
COMMENT ON COLUMN gis_data_asset.meta_json IS '解析元数据：encoding、featureCount、sensor、acquireTime、accuracy、layerList';

-- 5.4.2 分片上传会话
CREATE TABLE IF NOT EXISTS gis_upload_chunk (
    upload_id     varchar(64) PRIMARY KEY,
    file_name     varchar(255) NOT NULL,
    file_size     bigint       NOT NULL,
    chunk_size    int          NOT NULL,
    chunk_total   int          NOT NULL,
    chunk_done    int          NOT NULL DEFAULT 0,
    chunk_bitmap  text,
    file_md5      varchar(64),
    storage_path  varchar(500),
    status        varchar(16)  NOT NULL DEFAULT 'INIT',
    create_by     varchar(64),
    create_time   timestamp    DEFAULT now(),
    update_time   timestamp    DEFAULT now(),
    expire_time   timestamp    NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_chunk_user   ON gis_upload_chunk (create_by, status);
CREATE INDEX IF NOT EXISTS idx_chunk_expire ON gis_upload_chunk (expire_time);
COMMENT ON TABLE gis_upload_chunk IS '分片上传会话（设计说明书 1.2 节补充落表）';
COMMENT ON COLUMN gis_upload_chunk.status IS '状态：INIT / UPLOADING / MERGING / DONE / FAILED / EXPIRED';
COMMENT ON COLUMN gis_upload_chunk.chunk_bitmap IS '已完成分片索引的位图字符串，如 1110011';

-- 5.4.3 处理任务
CREATE TABLE IF NOT EXISTS gis_task (
    task_id      bigserial PRIMARY KEY,
    task_type    varchar(32)  NOT NULL,
    asset_id     bigint,
    layer_id     bigint,
    params_json  jsonb        NOT NULL DEFAULT '{}'::jsonb,
    status       varchar(16)  NOT NULL DEFAULT 'PENDING',
    progress     int          NOT NULL DEFAULT 0,
    current_step varchar(200),
    error_code   int,
    message      text,
    log_path     varchar(500),
    retry_count  int          NOT NULL DEFAULT 0,
    cancel_flag  char(1)      NOT NULL DEFAULT '0',
    start_time   timestamp,
    end_time     timestamp,
    create_by    varchar(64),
    create_time  timestamp    DEFAULT now(),
    update_time  timestamp
);
CREATE INDEX IF NOT EXISTS idx_task_status ON gis_task (status, create_time);
CREATE INDEX IF NOT EXISTS idx_task_type   ON gis_task (task_type, status);
CREATE INDEX IF NOT EXISTS idx_task_asset  ON gis_task (asset_id);
CREATE INDEX IF NOT EXISTS idx_task_layer  ON gis_task (layer_id);
COMMENT ON TABLE gis_task IS '处理任务';
COMMENT ON COLUMN gis_task.task_type IS '类型：SHP_IMPORT / CAD_IMPORT / RASTER_PROCESS / OSGB_CONVERT / BIM_CONVERT / TERRAIN_BUILD / MVT_PUBLISH / FEATURE_EXPORT / SEARCH_EXPORT';
COMMENT ON COLUMN gis_task.status IS '状态：PENDING / RUNNING / SUCCESS / FAILED / CANCELED';
COMMENT ON COLUMN gis_task.cancel_flag IS '取消标记：0 否 1 已请求取消';

-- 5.4.4 任务日志
CREATE TABLE IF NOT EXISTS gis_task_log (
    log_id     bigserial PRIMARY KEY,
    task_id    bigint      NOT NULL,
    log_time   timestamp   DEFAULT now(),
    log_level  varchar(8)  NOT NULL DEFAULT 'INFO',
    step       varchar(200),
    content    text
);
CREATE INDEX IF NOT EXISTS idx_task_log ON gis_task_log (task_id, log_id);
COMMENT ON TABLE gis_task_log IS '任务日志行';
COMMENT ON COLUMN gis_task_log.log_level IS '级别：INFO / WARN / ERROR';


-- ============================================================================
-- 三、交互组（3 张）：书签、出图模板、导出记录
-- ============================================================================

-- 5.5.1 地图书签
CREATE TABLE IF NOT EXISTS gis_bookmark (
    bookmark_id    bigserial PRIMARY KEY,
    bookmark_name  varchar(200) NOT NULL,
    description    varchar(500),
    view_state     jsonb        NOT NULL,
    thumbnail_path varchar(500),
    scope_type     char(1)      NOT NULL DEFAULT '0',
    owner_id       bigint       NOT NULL,
    dept_id        bigint,
    sort_order     int          NOT NULL DEFAULT 0,
    del_flag       char(1)      NOT NULL DEFAULT '0',
    create_by      varchar(64),
    create_time    timestamp    DEFAULT now(),
    update_by      varchar(64),
    update_time    timestamp
);
CREATE INDEX IF NOT EXISTS idx_bookmark_owner ON gis_bookmark (owner_id, scope_type);
CREATE INDEX IF NOT EXISTS idx_bookmark_dept  ON gis_bookmark (dept_id);
COMMENT ON TABLE gis_bookmark IS '地图书签（视图快照，通用化后的"指挥调度快照"）';
COMMENT ON COLUMN gis_bookmark.view_state IS '视图状态：center/zoom/pitch/bearing/engine/layers/drawings';
COMMENT ON COLUMN gis_bookmark.scope_type IS '可见范围：0 私有 1 部门 2 公开';

-- 5.5.2 底图配置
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
CREATE UNIQUE INDEX IF NOT EXISTS uk_basemap_default ON gis_basemap (is_default) WHERE is_default = '1' AND del_flag = '0';
COMMENT ON TABLE gis_basemap IS '底图配置';
COMMENT ON COLUMN gis_basemap.basemap_type IS '类型：XYZ / WMTS / WMS / TILES3D / TERRAIN';

-- 5.5.3 出图模板
CREATE TABLE IF NOT EXISTS gis_print_template (
    template_id   bigserial PRIMARY KEY,
    template_name varchar(200) NOT NULL,
    page_config   jsonb        NOT NULL,
    layout_config jsonb        NOT NULL,
    is_shared     char(1)      NOT NULL DEFAULT '0',
    owner_id      bigint       NOT NULL,
    del_flag      char(1)      NOT NULL DEFAULT '0',
    create_by     varchar(64),
    create_time   timestamp    DEFAULT now(),
    update_by     varchar(64),
    update_time   timestamp
);
CREATE INDEX IF NOT EXISTS idx_print_owner ON gis_print_template (owner_id, is_shared);
COMMENT ON TABLE gis_print_template IS '出图模板';
COMMENT ON COLUMN gis_print_template.page_config IS '页面：paper/orientation/margin/dpi';
COMMENT ON COLUMN gis_print_template.layout_config IS '版式元素：title/subtitle/scaleBar/northArrow/legend/grid/infoBlock';

-- 5.5.4 导出记录
CREATE TABLE IF NOT EXISTS gis_export_record (
    export_id    bigserial PRIMARY KEY,
    export_type  varchar(32) NOT NULL,
    file_name    varchar(255) NOT NULL,
    storage_path varchar(500) NOT NULL,
    file_size    bigint,
    file_md5     varchar(64),
    params_json  jsonb,
    status       char(1)     NOT NULL DEFAULT '0',
    expire_time  timestamp   NOT NULL,
    create_by    varchar(64),
    create_time  timestamp   DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_export_user   ON gis_export_record (create_by, create_time DESC);
CREATE INDEX IF NOT EXISTS idx_export_expire ON gis_export_record (expire_time);
COMMENT ON TABLE gis_export_record IS '导出产物记录';
COMMENT ON COLUMN gis_export_record.export_type IS '类型：SNAPSHOT / PRINT / FEATURE / SEARCH';


-- ============================================================================
-- 四、基础组（3 张）：行政区划、地名索引
-- ============================================================================

-- 5.5.5 行政区划
CREATE TABLE IF NOT EXISTS gis_region (
    adcode       varchar(12) PRIMARY KEY,
    region_name  varchar(100) NOT NULL,
    parent_code  varchar(12)  NOT NULL DEFAULT '0',
    region_level int          NOT NULL,
    bbox         geometry(Polygon, 4490),
    geom         geometry(MultiPolygon, 4490),
    version      varchar(16),
    update_time  timestamp
);
CREATE INDEX IF NOT EXISTS idx_region_parent ON gis_region (parent_code);
CREATE INDEX IF NOT EXISTS idx_region_geom   ON gis_region USING gist (geom);
COMMENT ON TABLE gis_region IS '行政区划（GB/T 2260）';
COMMENT ON COLUMN gis_region.region_level IS '级别：1 市 / 2 区 / 3 镇（街道）';
COMMENT ON COLUMN gis_region.version IS '数据版本，随行政区划调整升级';

-- 5.5.6 地名与道路索引
CREATE TABLE IF NOT EXISTS gis_place (
    place_id     bigserial PRIMARY KEY,
    name         varchar(200) NOT NULL,
    alias        varchar(500),
    place_type   varchar(32)  NOT NULL,
    adcode       varchar(12),
    layer_id     bigint,
    feature_uuid uuid,
    geom         geometry(Geometry, 4490) NOT NULL,
    props        jsonb        NOT NULL DEFAULT '{}'::jsonb,
    update_time  timestamp    DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_place_geom ON gis_place USING gist (geom);
CREATE INDEX IF NOT EXISTS idx_place_name_trgm  ON gis_place USING gin (name gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_place_alias_trgm ON gis_place USING gin (alias gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_place_adcode ON gis_place (adcode);
COMMENT ON TABLE gis_place IS '地名与道路索引（F6-01 道路与地名检索）';
COMMENT ON COLUMN gis_place.place_type IS '类型：ROAD 道路 / PLACE 地名 / POI 兴趣点 / FACILITY 设施';


-- ============================================================================
-- 五、要素物理表模板
-- ============================================================================
-- 每注册一个矢量图层，按下列模板建一张物理表；表名 lyr_{domain}_{name}_{yyyymmdd}。
-- 分区表主键必须包含分区键（设计风险 DR-06）。
--
-- CREATE TABLE lyr_emergency_shelter_20261208 (
--     fid          bigserial,
--     feature_uuid uuid        NOT NULL DEFAULT uuid_generate_v4(),
--     geom         geometry(Point, 4490) NOT NULL,
--     props        jsonb       NOT NULL DEFAULT '{}'::jsonb,
--     create_time  timestamp   NOT NULL DEFAULT now(),
--     PRIMARY KEY (fid, create_time)
-- ) PARTITION BY RANGE (create_time);
-- CREATE INDEX ON lyr_emergency_shelter_20261208 USING gist (geom);
-- CREATE INDEX ON lyr_emergency_shelter_20261208 USING gin (props);
