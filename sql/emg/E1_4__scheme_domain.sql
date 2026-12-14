-- =======================================================================
-- E1_4__scheme_domain.sql —— 方案域（B3 / V1.0 §5.7 代码 5-5、业务方案 §5.6）
--
-- 内容：emg_scheme（方案）、emg_scheme_version（版本快照）、emg_scheme_share（共享授权）。
-- 幂等：CREATE TABLE / INDEX / VIEW 带 IF NOT EXISTS 或 OR REPLACE，重复执行不报错。
--
-- 取舍记录（与详设正文的差异，均在对应表注释里重述）：
-- 1) emg_scheme_version.snapshot_path 由 NOT NULL 改为可空，并新增 snapshot_status：
--    详设 §6.8 要求「先冻结图形快照 → 写版本记录 → 异步上传快照文件」，而代码 5-5 的
--    snapshot_path NOT NULL 要求写版本记录时路径已存在，两句话不可同时成立。
--    取 §6.8 的时序（它是验收步骤），路径与状态由异步上传回填；上传失败置 PENDING 待补，
--    与表 8-8「快照上传失败 → 标记待补」一致。
-- 2) 新增 snapshot_data jsonb 与 snapshot_seq：
--    - snapshot_data 是版本快照的库内权威副本。业务方案 §6.7 写「快照内容存对象存储，
--      库内只存路径」，但 §5.6 又要求「版本详情可分别还原」「重放以版本快照为首帧」；
--      若详情与首帧都依赖对象存储，一次存储不可用就会让历史版本全部不可读，
--      与「版本不可变、只读可回看」的承诺冲突。因此库内保存快照正文（受 20MB 上限约束），
--      对象存储副本用于下载与导出。
--    - snapshot_seq 记录冻结时房间的最大序号，E804/E712 据此选「不晚于回放起点」的最近快照
--      （EmgReplayBaseProvider#base 的 fromSeq 语义）。
-- 3) 新增 materialize_* 四列：详设 §6.8「物化失败保留可重试标记」，代码 5-5 没有承载列。
-- 4) emg_scheme 的 description 取 varchar(500)（代码 5-5），业务方案表 6-14 写 1000；
--    以可执行 DDL 为准，并在列注释标注。event_ref 同理取 varchar(64)。
-- 5) emg_scheme_share 增加部分唯一索引 uk_emg_share_active：业务方案 §5.6 异常处理
--    「重复共享同一目标时更新原记录而非新增」，用「未撤销记录唯一」在库层兜住幂等。
-- 6) 不建物理外键（§5.1）；scheme_id / version_id / room_id 均为逻辑引用。
-- =======================================================================

-- ---------------------------------------------------------------------------
-- emg_scheme 方案（元数据与当前版本）
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS emg.emg_scheme (
    scheme_id       bigserial    PRIMARY KEY,
    scheme_no       varchar(32)  NOT NULL,
    scheme_name     varchar(120) NOT NULL,
    event_type      varchar(32)  NOT NULL,
    event_ref       varchar(64),
    region_code     varchar(12),
    description     varchar(500),
    room_id         bigint,
    status          varchar(16)  NOT NULL DEFAULT 'DRAFT',
    current_version integer      NOT NULL DEFAULT 0,
    publisher_id    bigint,
    publish_time    timestamptz,
    created_by      bigint       NOT NULL,
    create_time     timestamptz  NOT NULL DEFAULT now(),
    update_time     timestamptz,
    deleted         boolean      NOT NULL DEFAULT false,
    materialize_status   varchar(16) NOT NULL DEFAULT 'NONE',
    materialize_layer_id bigint,
    materialize_time     timestamptz,
    materialize_note     varchar(500),
    CONSTRAINT uk_emg_scheme_no UNIQUE (scheme_no),
    CONSTRAINT ck_emg_scheme_status
        CHECK (status IN ('DRAFT', 'PUBLISHED', 'SHARED', 'ARCHIVED')),
    CONSTRAINT ck_emg_scheme_version CHECK (current_version >= 0),
    CONSTRAINT ck_emg_scheme_materialize
        CHECK (materialize_status IN ('NONE', 'SUCCESS', 'FAILED'))
);

COMMENT ON TABLE  emg.emg_scheme IS '标绘方案：元数据与当前版本号；删除为软删，已发布方案须先撤销共享';
COMMENT ON COLUMN emg.emg_scheme.scheme_id       IS '方案主键，bigserial';
COMMENT ON COLUMN emg.emg_scheme.scheme_no       IS '方案编号，全局唯一；格式 SC + 事件类型 + 日期 + 4 位序列';
COMMENT ON COLUMN emg.emg_scheme.scheme_name     IS '方案名称，2 至 120 字；同类型下允许重名，以编号区分';
COMMENT ON COLUMN emg.emg_scheme.event_type      IS '事件类型编码，参与检索索引 idx_emg_scheme_search';
COMMENT ON COLUMN emg.emg_scheme.event_ref       IS '关联事件标识或名称，可空（代码 5-5 为 varchar(64)）';
COMMENT ON COLUMN emg.emg_scheme.region_code     IS '行政区划代码，可空；检索支持等值或前缀';
COMMENT ON COLUMN emg.emg_scheme.description     IS '方案描述，可空（代码 5-5 为 varchar(500)）';
COMMENT ON COLUMN emg.emg_scheme.room_id         IS '来源房间 ID，逻辑引用 emg_room.room_id；方案引用房间是单向关系';
COMMENT ON COLUMN emg.emg_scheme.status          IS '方案状态：DRAFT 草稿 / PUBLISHED 已发布 / SHARED 已共享 / ARCHIVED 已归档；迁移路径见业务方案表 5-8';
COMMENT ON COLUMN emg.emg_scheme.current_version IS '当前版本号，从 1 起递增、不跳号不复用；0 表示尚无版本';
COMMENT ON COLUMN emg.emg_scheme.publisher_id    IS '发布人用户 ID，逻辑关联平台 sys_user.user_id；未发布为空';
COMMENT ON COLUMN emg.emg_scheme.publish_time    IS '发布时间；未发布为空';
COMMENT ON COLUMN emg.emg_scheme.created_by      IS '创建（首次归档）人用户 ID';
COMMENT ON COLUMN emg.emg_scheme.create_time     IS '创建时间，默认 now()';
COMMENT ON COLUMN emg.emg_scheme.update_time     IS '最后修改时间';
COMMENT ON COLUMN emg.emg_scheme.deleted         IS '逻辑删除标记：true 表示已删除；检索与详情一律过滤';
COMMENT ON COLUMN emg.emg_scheme.materialize_status   IS '物化状态：NONE 未物化 / SUCCESS 成功 / FAILED 失败可重试（E711 的 6032 后置为该值）';
COMMENT ON COLUMN emg.emg_scheme.materialize_layer_id IS '物化目标图层 ID，逻辑引用平台图层；重试时复用，避免重复注册';
COMMENT ON COLUMN emg.emg_scheme.materialize_time     IS '最近一次物化尝试时间';
COMMENT ON COLUMN emg.emg_scheme.materialize_note     IS '物化失败原因摘要，供运维手工重试时核对';

-- 检索索引：等值（event_type / region_code / status）+ 时间范围，对应业务方案表 6-16 的
-- 「idx_emg_scheme_search 命中」与 §5.6「10 万方案 P95 ≤1 秒」。时间列放最后并降序，
-- 使「等值条件 + 按时间倒序分页」可以只扫索引前缀。
CREATE INDEX IF NOT EXISTS idx_emg_scheme_search
    ON emg.emg_scheme (event_type, region_code, status, create_time DESC)
    WHERE deleted = false;
COMMENT ON INDEX emg.idx_emg_scheme_search IS '方案检索：等值条件 + 时间范围与倒序分页（E708 / S-07）';
CREATE INDEX IF NOT EXISTS idx_emg_scheme_room ON emg.emg_scheme (room_id);
COMMENT ON INDEX emg.idx_emg_scheme_room IS '按来源房间取方案（归档复用方案、E804 快照首帧）';
CREATE INDEX IF NOT EXISTS idx_emg_scheme_creator ON emg.emg_scheme (created_by, create_time DESC);
COMMENT ON INDEX emg.idx_emg_scheme_creator IS '「仅看本人方案」检索（E708 的 mine 条件）';
CREATE INDEX IF NOT EXISTS idx_emg_scheme_name ON emg.emg_scheme (scheme_name);
COMMENT ON INDEX emg.idx_emg_scheme_name IS '方案名称前缀/模糊检索（E708，最小长度 2 字由服务层校验）';

-- ---------------------------------------------------------------------------
-- emg_scheme_version 方案版本快照（只增不改）
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS emg.emg_scheme_version (
    version_id      bigserial    PRIMARY KEY,
    scheme_id       bigint       NOT NULL,
    version_no      integer      NOT NULL,
    snapshot_path   varchar(300),
    snapshot_size   bigint,
    checksum        varchar(64),
    snapshot_data   jsonb,
    snapshot_seq    bigint,
    plot_count      integer      NOT NULL DEFAULT 0,
    action_count    integer      NOT NULL DEFAULT 0,
    change_note     varchar(500),
    created_by      bigint       NOT NULL,
    create_time     timestamptz  NOT NULL DEFAULT now(),
    is_published    boolean      NOT NULL DEFAULT false,
    snapshot_status varchar(16)  NOT NULL DEFAULT 'PENDING',
    CONSTRAINT uk_emg_scheme_ver UNIQUE (scheme_id, version_no),
    CONSTRAINT ck_emg_scheme_ver_no CHECK (version_no >= 1),
    CONSTRAINT ck_emg_scheme_ver_counts CHECK (plot_count >= 0 AND action_count >= 0),
    CONSTRAINT ck_emg_scheme_ver_status
        CHECK (snapshot_status IN ('PENDING', 'READY', 'FAILED'))
);

COMMENT ON TABLE  emg.emg_scheme_version IS '方案版本快照：只增不改，已归档版本不可在线编辑，编辑须恢复为新版本';
COMMENT ON COLUMN emg.emg_scheme_version.version_id      IS '版本主键，bigserial';
COMMENT ON COLUMN emg.emg_scheme_version.scheme_id       IS '所属方案 ID，逻辑引用 emg_scheme.scheme_id';
COMMENT ON COLUMN emg.emg_scheme_version.version_no      IS '方案内版本号，从 1 起单调递增、不跳号不复用（部分唯一约束 uk_emg_scheme_ver）';
COMMENT ON COLUMN emg.emg_scheme_version.snapshot_path   IS '快照在对象存储中的路径；异步上传成功前为空（见脚本头取舍 1）';
COMMENT ON COLUMN emg.emg_scheme_version.snapshot_size   IS '快照序列化后的字节数，用于 20MB 上限核对与回读校验';
COMMENT ON COLUMN emg.emg_scheme_version.checksum        IS '快照正文的 SHA-256 摘要，用于回读校验与版本完整性核对';
COMMENT ON COLUMN emg.emg_scheme_version.snapshot_data   IS '版本快照正文（JSON）：meta/view/plots/actions/legends/checksum，库内权威副本';
COMMENT ON COLUMN emg.emg_scheme_version.snapshot_seq    IS '冻结快照时房间的最大序号；回放据此选不晚于起点的最近快照';
COMMENT ON COLUMN emg.emg_scheme_version.plot_count      IS '快照内图形数';
COMMENT ON COLUMN emg.emg_scheme_version.action_count    IS '快照内动作绑定数';
COMMENT ON COLUMN emg.emg_scheme_version.change_note     IS '变更说明，可空；恢复操作会写入「恢复自版本 N」';
COMMENT ON COLUMN emg.emg_scheme_version.created_by      IS '归档人用户 ID';
COMMENT ON COLUMN emg.emg_scheme_version.create_time     IS '归档时间，默认 now()';
COMMENT ON COLUMN emg.emg_scheme_version.is_published    IS '该版本是否曾发布；发布只标记当前版本';
COMMENT ON COLUMN emg.emg_scheme_version.snapshot_status IS '快照文件状态：PENDING 待上传或待补 / READY 已就绪 / FAILED 校验失败（表 8-8 补偿口径）';

CREATE INDEX IF NOT EXISTS idx_emg_scheme_ver ON emg.emg_scheme_version (scheme_id, version_no DESC);
COMMENT ON INDEX emg.idx_emg_scheme_ver IS '方案版本列表倒序（E702 / S-08）';
CREATE INDEX IF NOT EXISTS idx_emg_scheme_ver_seq ON emg.emg_scheme_version (scheme_id, snapshot_seq DESC);
COMMENT ON INDEX emg.idx_emg_scheme_ver_seq IS '回放首帧按序号选最近快照（E804 / EmgReplayBaseProvider）';

-- ---------------------------------------------------------------------------
-- emg_scheme_share 方案共享授权（指向具体版本，权限固定 READ）
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS emg.emg_scheme_share (
    share_id    bigserial    PRIMARY KEY,
    scheme_id   bigint       NOT NULL,
    version_id  bigint,
    target_type varchar(16)  NOT NULL,
    target_id   bigint       NOT NULL,
    perm        varchar(8)   NOT NULL DEFAULT 'READ',
    shared_by   bigint       NOT NULL,
    share_time  timestamptz  NOT NULL DEFAULT now(),
    expire_at   timestamptz,
    revoked     boolean      NOT NULL DEFAULT false,
    revoke_time timestamptz,
    CONSTRAINT ck_emg_share_perm CHECK (perm IN ('READ')),
    CONSTRAINT ck_emg_share_target CHECK (target_type IN ('DEPT', 'ROLE', 'USER'))
);

COMMENT ON TABLE  emg.emg_scheme_share IS '方案共享授权：指向具体版本，权限固定 READ，可撤销';
COMMENT ON COLUMN emg.emg_scheme_share.share_id    IS '共享主键，bigserial';
COMMENT ON COLUMN emg.emg_scheme_share.scheme_id   IS '方案 ID，逻辑引用 emg_scheme.scheme_id';
COMMENT ON COLUMN emg.emg_scheme_share.version_id  IS '共享的具体版本 ID，逻辑引用 emg_scheme_version.version_id；避免「共享后又归档」的语义歧义';
COMMENT ON COLUMN emg.emg_scheme_share.target_type IS '共享目标类型：DEPT 部门 / ROLE 角色 / USER 用户';
COMMENT ON COLUMN emg.emg_scheme_share.target_id   IS '目标对象 ID，随 target_type 指向平台对应表';
COMMENT ON COLUMN emg.emg_scheme_share.perm        IS '共享权限，固定 READ（不提供编辑）';
COMMENT ON COLUMN emg.emg_scheme_share.shared_by   IS '共享操作人用户 ID';
COMMENT ON COLUMN emg.emg_scheme_share.share_time  IS '共享时间，默认 now()；重复共享同一目标时更新本列';
COMMENT ON COLUMN emg.emg_scheme_share.expire_at   IS '共享到期时间，可空表示不限期；到期后目标不可见';
COMMENT ON COLUMN emg.emg_scheme_share.revoked     IS '是否已撤销：true 表示已撤销，目标立即不可见';
COMMENT ON COLUMN emg.emg_scheme_share.revoke_time IS '撤销时间；未撤销为空';

CREATE INDEX IF NOT EXISTS idx_emg_share_target ON emg.emg_scheme_share (target_type, target_id, revoked);
COMMENT ON INDEX emg.idx_emg_share_target IS '按目标单位/用户查可见方案（E708 共享可见性）';
CREATE INDEX IF NOT EXISTS idx_emg_share_scheme ON emg.emg_scheme_share (scheme_id, revoked);
COMMENT ON INDEX emg.idx_emg_share_scheme IS '按方案查共享清单与「是否仍有有效共享」（E707/E709）';
-- 未撤销的共享记录对「方案 + 版本 + 目标」唯一：重复共享走 UPDATE 而不是新增（幂等）。
CREATE UNIQUE INDEX IF NOT EXISTS uk_emg_share_active
    ON emg.emg_scheme_share (scheme_id, version_id, target_type, target_id)
    WHERE revoked = false;
COMMENT ON INDEX emg.uk_emg_share_active IS '同一方案版本对同一目标仅一条有效共享（重复共享更新原记录）';

-- ---------------------------------------------------------------------------
-- 只读视图：方案摘要（剔除快照正文，列表检索不取大字段）。
-- 检索超时降级为只查摘要字段时，直接读本视图即可（业务方案 §6.8 末段）。
-- ---------------------------------------------------------------------------
CREATE OR REPLACE VIEW emg.v_emg_scheme_summary AS
SELECT s.scheme_id, s.scheme_no, s.scheme_name, s.event_type, s.event_ref, s.region_code,
       s.description, s.room_id, s.status, s.current_version, s.publisher_id, s.publish_time,
       s.created_by, s.create_time, s.update_time, s.materialize_status, s.materialize_layer_id,
       r.room_no
FROM emg.emg_scheme s
LEFT JOIN emg.emg_room r ON r.room_id = s.room_id
WHERE s.deleted = false;

COMMENT ON VIEW emg.v_emg_scheme_summary IS '方案摘要只读视图：剔除快照正文，用于列表检索与降级查询';

CREATE OR REPLACE VIEW emg.v_emg_scheme_version AS
SELECT v.version_id, v.scheme_id, s.scheme_no, v.version_no, v.snapshot_path, v.snapshot_size,
       v.checksum, v.snapshot_seq, v.plot_count, v.action_count, v.change_note, v.created_by,
       v.create_time, v.is_published, v.snapshot_status
FROM emg.emg_scheme_version v
JOIN emg.emg_scheme s ON s.scheme_id = v.scheme_id
WHERE s.deleted = false;

COMMENT ON VIEW emg.v_emg_scheme_version IS '版本摘要只读视图：剔除 snapshot_data，用于版本列表';
