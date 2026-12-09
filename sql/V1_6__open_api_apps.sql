-- ============================================================================
-- V1_6__open_api_apps.sql
-- 开放接口应用凭据（WBS-P403 / §6.12）
--
-- 背景：开放接口供上层专题系统调用，采用 AppKey + HMAC-SHA256 签名，
--   **不使用用户 JWT**（§6.12 明确）。因此需要一张表存应用凭据。
--
-- 安全要点：
--   - app_secret 在库中只存哈希？不行——验签需要原文计算 HMAC。
--     实际做法是加密存储（AES）或通过环境变量注入。
--     本实现采用 **环境变量优先**：库中存占位符，
--     真实 secret 由 gis.open.app-secrets 配置注入，避免密钥落库。
--   - 另存 secret_hash 用于查询时校验配置是否匹配，也便于轮换审计。
-- ============================================================================

CREATE TABLE IF NOT EXISTS gis_open_app (
    app_id        bigserial PRIMARY KEY,
    app_key       varchar(64)  NOT NULL UNIQUE,
    app_name      varchar(200) NOT NULL,
    -- secret 不落明文：存 SHA-256 哈希，验签时用配置注入的原文计算 HMAC
    secret_hash   varchar(64)  NOT NULL,
    -- 授权接口白名单，逗号分隔的权限串；* 表示全部
    allowed_scopes text,
    -- 限流：QPS，默认 100（§6.12）
    qps_limit     int          NOT NULL DEFAULT 100,
    -- 状态：0 启用 1 停用
    status        char(1)      NOT NULL DEFAULT '0',
    del_flag      char(1)      NOT NULL DEFAULT '0',
    remark        varchar(500),
    create_by     varchar(64),
    create_time   timestamp    DEFAULT now(),
    update_time   timestamp
);

CREATE INDEX IF NOT EXISTS idx_open_app_key ON gis_open_app (app_key) WHERE del_flag = '0';

COMMENT ON COLUMN gis_open_app.secret_hash IS 'appSecret 的 SHA-256 哈希（原文不落库，由配置注入）';
COMMENT ON COLUMN gis_open_app.allowed_scopes IS '授权权限串，逗号分隔；* 表示全部';

-- 演示应用（secret 原文为 demo-secret-change-me，SHA-256 见下）
-- 生产环境应通过管理接口创建，不写死在迁移里
INSERT INTO gis_open_app (app_key, app_name, secret_hash, allowed_scopes, qps_limit, status, remark)
SELECT 'gis_portal', '演示门户',
       encode(sha256('demo-secret-change-me'::bytea), 'hex'),
       '*', 100, '0', '演示应用，密钥需在生产环境更换'
WHERE NOT EXISTS (SELECT 1 FROM gis_open_app WHERE app_key = 'gis_portal');
