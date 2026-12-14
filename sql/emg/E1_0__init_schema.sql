-- =======================================================================
-- E1_0__init_schema.sql —— 业务 schema 初始化（B0 / V1.0 §5.9 表 5-4）
--
-- 内容：建 emg schema、业务账号与最小授权、只读对象清单视图。
-- 依据：V1.2 §5.11.2 代码 5-12；V1.0 §5.1 表 5-1；sql/emg/README.md。
--
-- 幂等：全部语句可重复执行（IF NOT EXISTS / OR REPLACE / 条件授权）。
-- 执行账号：具备建 schema 权限的迁移账号（平台部署时即 postgres）。
-- 授权语句统一放在带异常捕获的 DO 块里：托管库常把建角色权限收走，
-- 此时迁移只报 NOTICE 不中断——schema 与表仍要建出来，授权由 DBA 补。
-- =======================================================================

-- PostGIS 是库级扩展：emg_plot.geom 依赖它。已安装时本语句为空操作。
CREATE EXTENSION IF NOT EXISTS postgis;

CREATE SCHEMA IF NOT EXISTS emg;
COMMENT ON SCHEMA emg IS '应急协同标绘推演业务系统（业务专属 schema，与平台 public 同实例不同属主）';

-- ---------------------------------------------------------------------------
-- 业务账号与授权
--
-- 为什么用 DO 块而不是直接 CREATE ROLE：角色是实例级对象，脚本要在「新库」与
-- 「已升级库」两种环境下都能重跑；直接 CREATE ROLE 在第二次执行时报 duplicate。
-- 口令不写进仓库：先用 NOLOGIN 建号，口令由部署环境单独设置（V1.0 §2.7 密钥不落库）。
-- ---------------------------------------------------------------------------
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_catalog.pg_roles WHERE rolname = 'emg') THEN
        -- 动态执行：CREATE ROLE 在 PL/pgSQL 里静态书写会被解析器拒绝
        EXECUTE 'CREATE ROLE emg NOLOGIN';
    END IF;
EXCEPTION
    WHEN insufficient_privilege THEN
        RAISE NOTICE '[E1_0] 当前账号无建角色权限，跳过 emg 角色创建，请由 DBA 补建';
END
$$;

DO $$
BEGIN
    COMMENT ON ROLE emg IS '业务账号：emg schema 属主；public schema 只读（V1.2 §5.11.1）';

    -- schema 级授权：业务账号可在本 schema 建对象；public 只给 USAGE，不给 CREATE。
    GRANT USAGE, CREATE ON SCHEMA emg TO emg;
    GRANT USAGE ON SCHEMA public TO emg;

    -- public 只读：业务允许读平台字典类表，禁止写与 DDL。
    GRANT SELECT ON ALL TABLES IN SCHEMA public TO emg;
    GRANT USAGE ON ALL SEQUENCES IN SCHEMA public TO emg;

    -- 统一 search_path：业务 SQL 未写 schema 前缀时默认落 emg，public 仅兜底读。
    ALTER ROLE emg SET search_path = emg, public;

    -- 后续脚本（E1_1 起）由业务账号在 emg schema 内建表，默认权限保持一致。
    ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT ON TABLES TO emg;
    ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT USAGE ON SEQUENCES TO emg;
    ALTER DEFAULT PRIVILEGES IN SCHEMA emg GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO emg;
    ALTER DEFAULT PRIVILEGES IN SCHEMA emg GRANT USAGE, SELECT ON SEQUENCES TO emg;
EXCEPTION
    WHEN insufficient_privilege THEN
        RAISE NOTICE '[E1_0] 授权语句被拒（权限不足），请由 DBA 按 V1.2 §5.11.2 补齐 emg 账号授权';
    WHEN undefined_object THEN
        RAISE NOTICE '[E1_0] emg 角色不存在，授权已跳过';
END
$$;

-- ---------------------------------------------------------------------------
-- 只读对象清单视图
--
-- 为什么 E1_0 就要有视图：业务表在 E1_1/E1_2 才建，若把 v_emg_room 之类放在本脚本，
-- 全新库上执行必然失败（视图依赖的表还不存在）。本脚本先给一张不依赖业务表的
-- 「对象清单」视图，用于迁移后核对建了哪些表、注释是否齐全（评审硬要求：每条 DDL 带 COMMENT）。
-- 业务表的只读视图随表落在 E1_1 / E1_2，属同一设计意图：读方只看视图，不直连基表。
-- ---------------------------------------------------------------------------
CREATE OR REPLACE VIEW emg.v_emg_schema_objects AS
SELECT n.nspname                                     AS schema_name,
       c.relname                                     AS object_name,
       CASE c.relkind
           WHEN 'r' THEN 'TABLE'
           WHEN 'p' THEN 'TABLE'
           WHEN 'v' THEN 'VIEW'
           WHEN 'm' THEN 'MATERIALIZED_VIEW'
           WHEN 'S' THEN 'SEQUENCE'
           ELSE c.relkind::text
       END                                           AS object_type,
       pg_catalog.obj_description(c.oid, 'pg_class')  AS object_comment
FROM pg_catalog.pg_class c
JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
WHERE n.nspname = 'emg'
  AND c.relkind IN ('r', 'p', 'v', 'm', 'S')
  AND c.relname NOT LIKE 'pg\_%';

COMMENT ON VIEW emg.v_emg_schema_objects IS 'emg schema 内数据对象与注释清单（迁移核对用，只读）';

DO $$
BEGIN
    GRANT SELECT ON emg.v_emg_schema_objects TO emg;
EXCEPTION
    WHEN insufficient_privilege THEN
        RAISE NOTICE '[E1_0] 只读视图授权被拒，请由 DBA 补授权';
    WHEN undefined_object THEN
        RAISE NOTICE '[E1_0] emg 角色不存在，视图授权已跳过';
END
$$;

-- 迁移历史表由 Flyway 以 emg_schema_history 命名创建（V1.0 §5.1），此处只授权，
-- 不建表：建表交给 Flyway 自己管理，重复建会与校验和机制冲突。
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_catalog.pg_class c
               JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
               WHERE n.nspname = 'emg' AND c.relname = 'emg_schema_history') THEN
        GRANT SELECT, INSERT, UPDATE ON emg.emg_schema_history TO emg;
    END IF;
EXCEPTION
    WHEN insufficient_privilege THEN
        RAISE NOTICE '[E1_0] 迁移历史表授权被拒，请由 DBA 补授权';
    WHEN undefined_object THEN
        RAISE NOTICE '[E1_0] emg 角色不存在，迁移历史表授权已跳过';
END
$$;
