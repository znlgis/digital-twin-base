-- ============================================================================
-- V1_2__three_d_metadata.sql
-- 三维图层元数据（详细设计 §8.6 步骤 8 / §8.7 表 8-11）
--
-- 背景：§8.6 步骤 8 要求转换完成后「登记元数据（名称、中心点、采集时间、
--   bbox、坐标系、精度、版本）」；§8.7 表 8-11 要求 BIM 的「楼层列表」
--   存为图元数据的 floors 字段、「构件属性」路径登记在图层元数据。
--   原 gis_layer 表没有承载这些 3D 专属字段的位置。
--
-- 做法：新增 meta_json（jsonb）通用元数据列。
--   3D 元数据键：
--     center      [lon, lat, height]  模型中心点
--     captureTime 采集时间（倾斜摄影）
--     accuracy    精度（米）
--     version     模型版本
--     tilesetPath 3D Tiles 相对路径
--     floors      BIM 楼层列表（§8.7 表 8-11）
--     components  构件属性 JSON 文件相对路径（§8.7 表 8-11）
--     anchor      BIM 锚点 {lon, lat, height, rotation}
--
-- 幂等：可重复执行。
-- ============================================================================

ALTER TABLE gis_layer
    ADD COLUMN IF NOT EXISTS meta_json jsonb;

COMMENT ON COLUMN gis_layer.meta_json IS
    '图层扩展元数据：3D 图层的 center/captureTime/accuracy/version/tilesetPath/floors/components/anchor';

-- 三维图层类型（OSGB 倾斜摄影 / BIM / 地形）按 layer_type 区分，
-- 已有列无需改动；建立部分索引便于三维图层列表查询
CREATE INDEX IF NOT EXISTS idx_layer_type_3d
    ON gis_layer (layer_type) WHERE del_flag = '0' AND layer_type IN ('OSGB', 'BIM', 'TERRAIN');
