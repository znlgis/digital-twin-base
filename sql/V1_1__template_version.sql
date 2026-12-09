-- ============================================================================
-- V1_1__template_version.sql
-- 属性模板版本化（详细设计 §6.9 末尾）
--
-- 背景：原 gis_feature_template 表没有版本概念，而规范要求
--   「模板变更采取新增版本而非原地修改：field_defs 变更后版本号加 1，
--     已绑定该模板的图层继续使用原版本，避免历史要素的属性字段突然失效」
--
-- 做法：
--   1. 增加 version 字段（默认 1）标识版本号；
--   2. 增加 retired 字段标识"已被新版本取代"，用于查询最新版本；
--   3. 唯一索引改为 (template_code, version)，允许同编码多版本共存。
--
-- 幂等：全部语句可重复执行。
-- ============================================================================

ALTER TABLE gis_feature_template
    ADD COLUMN IF NOT EXISTS version int NOT NULL DEFAULT 1;

ALTER TABLE gis_feature_template
    ADD COLUMN IF NOT EXISTS retired char(1) NOT NULL DEFAULT '0';

COMMENT ON COLUMN gis_feature_template.version IS '模板版本号，field_defs 变更时递增';
COMMENT ON COLUMN gis_feature_template.retired IS '是否已被新版本取代：0 否 1 是（用于查询最新版本）';

-- 原唯一索引基于 template_code + del_flag，版本化后同编码允许多版本，
-- 改为 (template_code, version) 唯一
DROP INDEX IF EXISTS uk_template_code;
CREATE UNIQUE INDEX IF NOT EXISTS uk_template_code_version
    ON gis_feature_template (template_code, version) WHERE del_flag = '0';

-- 已存在的模板标记为非 retired
UPDATE gis_feature_template SET retired = '0' WHERE retired IS NULL;
