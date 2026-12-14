-- =======================================================================
-- E1_1__session_domain.sql —— 会话域（B0 / V1.0 §5.3 代码 5-1）
--
-- 内容：emg_room（房间）、emg_room_member（成员与席位）、emg_room_invite（邀请）。
-- 幂等：CREATE TABLE / INDEX / VIEW 均带 IF NOT EXISTS 或 OR REPLACE；
--       COMMENT ON 本身幂等。重复执行不报错、不改数据。
--
-- 取舍记录（与详设正文的差异）：
-- 1) emg_room 增加 deleted boolean：E108 删除房间是逻辑删除，而 §5.3 代码 5-1 的
--    字段清单里没有删除列。§5.1 表 5-1 明确允许「逻辑删除统一用 deleted 布尔或
--    status 枚举」，这里取 deleted，避免用 status 兼作删除标记导致状态机被污染。
-- 2) status 检查约束在 OPEN/CLOSED/EXPIRED/ARCHIVED 之外补 PENDING：V1.0 §14.2 的
--    emg_room_status 字典第一档就是「待开启」，B0 任务书的状态机也以「待开启→进行中」
--    为起手式；若不加 PENDING，建房落库即违反约束。
-- 3) 不建物理外键（§5.1 表 5-1 明确要求），表内关联靠服务层事务 + 一致性巡检。
-- =======================================================================

-- ---------------------------------------------------------------------------
-- emg_room 协同标绘房间
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS emg.emg_room (
    room_id       bigserial    PRIMARY KEY,
    room_no       varchar(32)  NOT NULL,
    event_name    varchar(120) NOT NULL,
    event_type    varchar(32)  NOT NULL,
    password_hash varchar(128),
    password_salt varchar(32),
    expire_at     timestamptz  NOT NULL,
    status        varchar(16)  NOT NULL DEFAULT 'PENDING',
    template_id   bigint,
    map_view      jsonb,
    max_members   integer      NOT NULL DEFAULT 50,
    owner_id      bigint       NOT NULL,
    dept_id       bigint,
    create_by     varchar(64),
    create_time   timestamptz  NOT NULL DEFAULT now(),
    update_time   timestamptz,
    deleted       boolean      NOT NULL DEFAULT false,
    CONSTRAINT uk_emg_room_no UNIQUE (room_no),
    CONSTRAINT ck_emg_room_status
        CHECK (status IN ('PENDING', 'OPEN', 'CLOSED', 'EXPIRED', 'ARCHIVED')),
    CONSTRAINT ck_emg_room_max_members
        CHECK (max_members >= 2 AND max_members <= 50)
);

COMMENT ON TABLE emg.emg_room IS '协同标绘房间（会话域主表，逻辑删除，状态机见 V1.0 §8.1）';
COMMENT ON COLUMN emg.emg_room.room_id       IS '房间主键，bigserial；业务内部引用统一用本列';
COMMENT ON COLUMN emg.emg_room.room_no       IS '对外房间号：事件类型编码 + 8 位日期 + 4 位序列，全局唯一';
COMMENT ON COLUMN emg.emg_room.event_name    IS '事件名称，2—120 字，用于管理端列表与工作台顶栏';
COMMENT ON COLUMN emg.emg_room.event_type    IS '事件类型编码，对应平台字典 emg_event_type';
COMMENT ON COLUMN emg.emg_room.password_hash IS '房间口令哈希（PBKDF2-HMAC-SHA256），不存明文；空表示无需口令';
COMMENT ON COLUMN emg.emg_room.password_salt IS '口令盐值（随机 16 字节 Base64）；与 password_hash 成对存在';
COMMENT ON COLUMN emg.emg_room.expire_at     IS '房间到期时间，timestamptz；到期由服务层惰性置 EXPIRED';
COMMENT ON COLUMN emg.emg_room.status        IS '房间状态：PENDING 待开启 / OPEN 进行中 / CLOSED 已关闭 / EXPIRED 已过期 / ARCHIVED 已归档';
COMMENT ON COLUMN emg.emg_room.template_id   IS '事件标绘模板 ID，逻辑关联 emg_room_template（E1_3 建表）';
COMMENT ON COLUMN emg.emg_room.map_view      IS '初始视图 JSON：center/zoom/rotate/pitch/basemap';
COMMENT ON COLUMN emg.emg_room.max_members   IS '单房间成员上限，2—50，默认 50';
COMMENT ON COLUMN emg.emg_room.owner_id      IS '房主用户 ID，逻辑关联平台 sys_user.user_id';
COMMENT ON COLUMN emg.emg_room.dept_id       IS '房主所属部门 ID，逻辑关联平台 sys_dept.dept_id';
COMMENT ON COLUMN emg.emg_room.create_by     IS '创建人登录名，冗余存储便于审计，不随改名同步';
COMMENT ON COLUMN emg.emg_room.create_time   IS '创建时间，默认 now()';
COMMENT ON COLUMN emg.emg_room.update_time   IS '最后修改时间，由服务层每次写操作刷新';
COMMENT ON COLUMN emg.emg_room.deleted       IS '逻辑删除标记：true 表示已删除，所有查询必须过滤';

CREATE INDEX IF NOT EXISTS idx_emg_room_owner  ON emg.emg_room (owner_id, status);
-- 部分索引只覆盖仍在流转的房间：到期扫描按 expire_at 范围扫，不扫历史房间。
CREATE INDEX IF NOT EXISTS idx_emg_room_expire ON emg.emg_room (expire_at)
    WHERE status IN ('PENDING', 'OPEN');

-- ---------------------------------------------------------------------------
-- emg_room_member 房间成员与席位权限
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS emg.emg_room_member (
    member_id        bigserial   PRIMARY KEY,
    room_id          bigint      NOT NULL,
    user_id          bigint      NOT NULL,
    user_name        varchar(64) NOT NULL,
    dept_id          bigint,
    dept_name        varchar(128),
    perm             varchar(8)  NOT NULL DEFAULT 'VIEW',
    online           boolean     NOT NULL DEFAULT false,
    join_time        timestamptz NOT NULL DEFAULT now(),
    last_active_time timestamptz,
    status           varchar(16) NOT NULL DEFAULT 'ACTIVE',
    CONSTRAINT uk_emg_member UNIQUE (room_id, user_id),
    CONSTRAINT ck_emg_member_perm CHECK (perm IN ('VIEW', 'PLOT', 'EDIT')),
    CONSTRAINT ck_emg_member_status
        CHECK (status IN ('ACTIVE', 'REMOVED', 'QUIT'))
);

COMMENT ON TABLE emg.emg_room_member IS '房间成员与席位权限（同一房间内 user_id 唯一）';
COMMENT ON COLUMN emg.emg_room_member.member_id        IS '成员主键，bigserial';
COMMENT ON COLUMN emg.emg_room_member.room_id          IS '所属房间 ID，逻辑关联 emg_room.room_id';
COMMENT ON COLUMN emg.emg_room_member.user_id          IS '成员用户 ID，逻辑关联平台 sys_user.user_id';
COMMENT ON COLUMN emg.emg_room_member.user_name        IS '成员姓名快照：建房/加人时从平台用户目录取，之后不随平台改名同步';
COMMENT ON COLUMN emg.emg_room_member.dept_id          IS '成员部门 ID 快照，逻辑关联平台 sys_dept.dept_id';
COMMENT ON COLUMN emg.emg_room_member.dept_name        IS '成员部门名称快照，用于成员面板展示，避免回查平台库';
COMMENT ON COLUMN emg.emg_room_member.perm             IS '席位权限：VIEW 只读 / PLOT 可标绘 / EDIT 可编辑含权限管理';
COMMENT ON COLUMN emg.emg_room_member.online           IS '在线标记，仅作冷备；权威在线态在 Redis 在线集合（V1.0 §3.4）';
COMMENT ON COLUMN emg.emg_room_member.join_time        IS '加入时间，默认 now()';
COMMENT ON COLUMN emg.emg_room_member.last_active_time IS '最后活跃时间，由心跳与写操作刷新，用于成员面板排序';
COMMENT ON COLUMN emg.emg_room_member.status           IS '成员状态：ACTIVE 正常 / REMOVED 被移除 / QUIT 主动退出（逻辑保留，不物理删除）';

CREATE INDEX IF NOT EXISTS idx_emg_member_user ON emg.emg_room_member (user_id, status);
CREATE INDEX IF NOT EXISTS idx_emg_member_room ON emg.emg_room_member (room_id, status);

-- ---------------------------------------------------------------------------
-- emg_room_invite 房间邀请记录
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS emg.emg_room_invite (
    invite_id   bigserial   PRIMARY KEY,
    room_id     bigint      NOT NULL,
    target_type varchar(16) NOT NULL,
    target_id   bigint      NOT NULL,
    token       varchar(64) NOT NULL,
    expire_at   timestamptz NOT NULL,
    status      varchar(16) NOT NULL DEFAULT 'PENDING',
    create_time timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_emg_invite_token UNIQUE (token),
    CONSTRAINT ck_emg_invite_status
        CHECK (status IN ('PENDING', 'ACCEPTED', 'EXPIRED', 'REVOKED')),
    CONSTRAINT ck_emg_invite_target_type
        CHECK (target_type IN ('USER', 'DEPT', 'ROLE'))
);

COMMENT ON TABLE emg.emg_room_invite IS '房间邀请记录（令牌一次性，接受后置 ACCEPTED）';
COMMENT ON COLUMN emg.emg_room_invite.invite_id   IS '邀请主键，bigserial';
COMMENT ON COLUMN emg.emg_room_invite.room_id     IS '所属房间 ID，逻辑关联 emg_room.room_id';
COMMENT ON COLUMN emg.emg_room_invite.target_type IS '邀请对象类型：USER 用户 / DEPT 部门 / ROLE 角色';
COMMENT ON COLUMN emg.emg_room_invite.target_id   IS '邀请对象 ID，随 target_type 指向平台对应用户/部门/角色表';
COMMENT ON COLUMN emg.emg_room_invite.token       IS '邀请令牌（随机串），示例展示不做签名；校验以本列为准';
COMMENT ON COLUMN emg.emg_room_invite.expire_at   IS '令牌到期时间，默认与房间到期时间一致';
COMMENT ON COLUMN emg.emg_room_invite.status      IS '邀请状态：PENDING 待使用 / ACCEPTED 已接受 / EXPIRED 已过期 / REVOKED 已撤销';
COMMENT ON COLUMN emg.emg_room_invite.create_time IS '创建时间，默认 now()';

CREATE INDEX IF NOT EXISTS idx_emg_invite_room ON emg.emg_room_invite (room_id, status);

-- ---------------------------------------------------------------------------
-- 只读视图：跨角色读数据只走视图，不直连基表。
-- 视图刻意剔除敏感列与大字段：房间视图不含口令哈希与盐，成员视图不含在线标记
-- （在线态以 Redis 为准，读库会得到滞后值）。
-- ---------------------------------------------------------------------------
CREATE OR REPLACE VIEW emg.v_emg_room AS
SELECT room_id, room_no, event_name, event_type, expire_at, status,
       template_id, max_members, owner_id, dept_id, create_by, create_time, update_time
FROM emg.emg_room
WHERE deleted = false;

COMMENT ON VIEW emg.v_emg_room IS '房间只读视图：已剔除口令哈希与盐、初始视图 JSON（只读）';

CREATE OR REPLACE VIEW emg.v_emg_room_member AS
SELECT m.member_id, m.room_id, r.room_no, m.user_id, m.user_name,
       m.dept_id, m.dept_name, m.perm, m.join_time, m.last_active_time, m.status
FROM emg.emg_room_member m
JOIN emg.emg_room r ON r.room_id = m.room_id
WHERE r.deleted = false;

COMMENT ON VIEW emg.v_emg_room_member IS '房间成员只读视图：关联房间号，剔除在线标记（在线态以 Redis 为准）';

CREATE OR REPLACE VIEW emg.v_emg_room_invite AS
SELECT i.invite_id, i.room_id, r.room_no, i.target_type, i.target_id,
       i.expire_at, i.status, i.create_time
FROM emg.emg_room_invite i
JOIN emg.emg_room r ON r.room_id = i.room_id
WHERE r.deleted = false;

COMMENT ON VIEW emg.v_emg_room_invite IS '房间邀请只读视图：不暴露令牌原文，防止越权读表拿到邀请链接';
