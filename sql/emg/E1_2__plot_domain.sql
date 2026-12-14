-- =======================================================================
-- E1_2__plot_domain.sql —— 标绘域（B0 / V1.0 §5.4 代码 5-2、§5.5 代码 5-3）
--
-- 内容：emg_plot（图形）、emg_plot_perm（图形级权限）、
--       emg_plot_log（操作留痕，回放数据源）、emg_plot_action（图形与动作绑定）。
-- 幂等：CREATE TABLE / INDEX / VIEW 带 IF NOT EXISTS 或 OR REPLACE。
--
-- 取舍记录（与详设正文的差异）：
-- 1) emg_plot_log 不按月分区。§5.5 正文提到「按月分区」，但同一段给出的唯一索引
--    uk_emg_plot_log_seq(room_id, seq_no) 不含分区键，PostgreSQL 要求分区表上的唯一
--    索引必须包含分区键，两者不可同时成立。B0 取代码 5-3 的非分区形态（可执行、
--    且与回放按 (room_id, seq_no) 区间扫描的访问方式匹配），分区与归档留给 P5 容量阶段，
--    届时应改为 (room_id, seq_no, op_time) 唯一并同步调整回放 SQL。
-- 2) emg_plot_action.action_id 逻辑引用 emg_action_lib.action_id（E1_3 建表），
--    本脚本先落绑定表，不建物理外键（§5.1）。
-- 3) emg_plot_log 增加 event_type：补拉要把留痕还原成与实时流一致的信封（§6.10 末段），
--    而 op_type 只有 11 个操作（CREATE/UPDATE/.../ACTION），17 类消息里的 MEMBER_JOIN、
--    ROOM_CLOSE、PLOT_LOCK 与 LOCK 等无法一一对应。用一列显式记录消息类型后，
--    实时广播与补拉回放共用同一 type 值，客户端不需要「按来源猜类型」。
-- 4) 不建物理外键；emg_plot.room_id 逻辑关联 emg_room.room_id。
-- =======================================================================

-- ---------------------------------------------------------------------------
-- emg_plot 标绘图形（写入最频繁的表，索引围绕 房间 + 删除标记 + 层号）
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS emg.emg_plot (
    plot_id     uuid         PRIMARY KEY,
    room_id     bigint       NOT NULL,
    plot_type   varchar(8)   NOT NULL,
    geom        geometry(Geometry, 4490) NOT NULL,
    icon_id     bigint,
    text_id     bigint,
    style       jsonb        NOT NULL DEFAULT '{}'::jsonb,
    zindex      integer      NOT NULL DEFAULT 100,
    locked      boolean      NOT NULL DEFAULT false,
    visible     boolean      NOT NULL DEFAULT true,
    perm_scope  varchar(8)   NOT NULL DEFAULT 'PUBLIC',
    card_tpl_id bigint,
    version_no  integer      NOT NULL DEFAULT 1,
    created_by  bigint       NOT NULL,
    create_time timestamptz  NOT NULL DEFAULT now(),
    update_time timestamptz,
    deleted     boolean      NOT NULL DEFAULT false,
    CONSTRAINT ck_emg_plot_type
        CHECK (plot_type IN ('ICON', 'LINE', 'POLY', 'AREA', 'TEXT')),
    CONSTRAINT ck_emg_plot_scope
        CHECK (perm_scope IN ('PUBLIC', 'DEPT', 'CUSTOM')),
    CONSTRAINT ck_emg_plot_zindex CHECK (zindex >= 0 AND zindex <= 9999)
);

COMMENT ON TABLE emg.emg_plot IS '标绘图形（逻辑删除；几何统一 EPSG 4490）';
COMMENT ON COLUMN emg.emg_plot.plot_id     IS '图形主键 UUID，由前端生成，重复提交返回 6104';
COMMENT ON COLUMN emg.emg_plot.room_id     IS '所属房间 ID，逻辑关联 emg_room.room_id';
COMMENT ON COLUMN emg.emg_plot.plot_type   IS '图形类型：ICON 图标 / LINE 线 / POLY 折线 / AREA 面 / TEXT 文本';
COMMENT ON COLUMN emg.emg_plot.geom        IS '几何，统一 EPSG 4490，GeoJSON 加 srid 落库';
COMMENT ON COLUMN emg.emg_plot.icon_id     IS '图标 ID，逻辑关联 emg_icon（E1_3 建表）；非图标图形为空';
COMMENT ON COLUMN emg.emg_plot.text_id     IS '文本模板 ID，逻辑关联 emg_text_template（E1_3 建表）；仅 TEXT 图形使用';
COMMENT ON COLUMN emg.emg_plot.style       IS '样式 JSON（线宽、填充、透明度、字号等），见 V1.0 §4.2';
COMMENT ON COLUMN emg.emg_plot.zindex      IS '层号，0—9999，默认 100；排序键为 (zindex, plot_id)';
COMMENT ON COLUMN emg.emg_plot.locked      IS '锁定标记：true 时除房主与授权者外禁止写入（返回 6012）';
COMMENT ON COLUMN emg.emg_plot.visible     IS '默认可见标记；视图级显隐不写本列（V1.0 §3.5 取舍）';
COMMENT ON COLUMN emg.emg_plot.perm_scope  IS '权限作用域：PUBLIC 全房间可见 / DEPT 部门 / CUSTOM 逐条授权';
COMMENT ON COLUMN emg.emg_plot.card_tpl_id IS '信息卡片模板 ID，逻辑关联 emg_card_template（E1_3 建表）';
COMMENT ON COLUMN emg.emg_plot.version_no  IS '版本号，乐观并发控制的比较字段，更新时自增';
COMMENT ON COLUMN emg.emg_plot.created_by  IS '创建人用户 ID，逻辑关联平台 sys_user.user_id';
COMMENT ON COLUMN emg.emg_plot.create_time IS '创建时间，默认 now()';
COMMENT ON COLUMN emg.emg_plot.update_time IS '最后修改时间';
COMMENT ON COLUMN emg.emg_plot.deleted     IS '逻辑删除标记：true 表示已删除；所有查询必须过滤';

CREATE INDEX IF NOT EXISTS idx_emg_plot_room ON emg.emg_plot (room_id, deleted, zindex);
CREATE INDEX IF NOT EXISTS idx_emg_plot_geom ON emg.emg_plot USING gist (geom);
CREATE INDEX IF NOT EXISTS idx_emg_plot_icon ON emg.emg_plot (icon_id) WHERE icon_id IS NOT NULL;

-- ---------------------------------------------------------------------------
-- emg_plot_perm 图形级权限（perm 只有 VIEW 与 EDIT 两档）
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS emg.emg_plot_perm (
    plot_perm_id bigserial   PRIMARY KEY,
    plot_id      uuid        NOT NULL,
    target_type  varchar(8)  NOT NULL,
    target_id    bigint      NOT NULL,
    perm         varchar(8)  NOT NULL DEFAULT 'VIEW',
    create_time  timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_emg_plot_perm UNIQUE (plot_id, target_type, target_id),
    CONSTRAINT ck_emg_plot_perm_target
        CHECK (target_type IN ('USER', 'DEPT', 'ROLE')),
    CONSTRAINT ck_emg_plot_perm_perm CHECK (perm IN ('VIEW', 'EDIT'))
);

COMMENT ON TABLE emg.emg_plot_perm IS '图形级权限（逐条写入便于单条撤回，不做批量合并）';
COMMENT ON COLUMN emg.emg_plot_perm.plot_perm_id IS '权限主键，bigserial';
COMMENT ON COLUMN emg.emg_plot_perm.plot_id      IS '图形 ID，逻辑关联 emg_plot.plot_id';
COMMENT ON COLUMN emg.emg_plot_perm.target_type  IS '授权对象类型：USER 用户 / DEPT 部门 / ROLE 角色';
COMMENT ON COLUMN emg.emg_plot_perm.target_id    IS '授权对象 ID，随 target_type 指向平台对应用户/部门/角色表';
COMMENT ON COLUMN emg.emg_plot_perm.perm         IS '图形权限：VIEW 可看 / EDIT 可改';
COMMENT ON COLUMN emg.emg_plot_perm.create_time  IS '授权时间，默认 now()';

CREATE INDEX IF NOT EXISTS idx_emg_plot_perm_target ON emg.emg_plot_perm (target_type, target_id);

-- ---------------------------------------------------------------------------
-- emg_plot_log 操作留痕（回放数据源，序号与实时消息同源）
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS emg.emg_plot_log (
    log_id          bigserial    PRIMARY KEY,
    room_id         bigint       NOT NULL,
    plot_id         uuid,
    seq_no          bigint       NOT NULL,
    op_type         varchar(16)  NOT NULL,
    event_type      varchar(24),
    operator_id     bigint       NOT NULL,
    operator_name   varchar(64),
    op_time         timestamptz  NOT NULL DEFAULT now(),
    before_snapshot jsonb,
    after_snapshot  jsonb,
    trace_id        varchar(64),
    CONSTRAINT ck_emg_plot_log_op CHECK (op_type IN ('CREATE', 'UPDATE', 'DELETE',
        'MOVE', 'HIDE', 'SHOW', 'LOCK', 'UNLOCK', 'ZINDEX', 'PERM', 'ACTION'))
);

COMMENT ON TABLE emg.emg_plot_log IS '标绘操作留痕，回放数据源；单房间 seq_no 唯一且与实时消息序号同源';
COMMENT ON COLUMN emg.emg_plot_log.log_id          IS '留痕主键，bigserial；消息 LOG_APPEND 的 logId 即本列';
COMMENT ON COLUMN emg.emg_plot_log.room_id         IS '房间 ID，逻辑关联 emg_room.room_id；回放按本列分区扫描';
COMMENT ON COLUMN emg.emg_plot_log.plot_id         IS '图形 ID，逻辑关联 emg_plot.plot_id；成员与房间级操作可为空';
COMMENT ON COLUMN emg.emg_plot_log.seq_no          IS '房间内单调递增序号，与 WebSocket 信封 seq 一致';
COMMENT ON COLUMN emg.emg_plot_log.op_type         IS '操作类型：CREATE/UPDATE/DELETE/MOVE/HIDE/SHOW/LOCK/UNLOCK/ZINDEX/PERM/ACTION';
COMMENT ON COLUMN emg.emg_plot_log.event_type      IS '实时消息类型（17 类之一）：补拉按本列还原信封 type；op_type 取值域不足以表达全部消息类型';
COMMENT ON COLUMN emg.emg_plot_log.operator_id     IS '操作人用户 ID，逻辑关联平台 sys_user.user_id';
COMMENT ON COLUMN emg.emg_plot_log.operator_name   IS '操作人姓名快照，避免回放时回查平台库';
COMMENT ON COLUMN emg.emg_plot_log.op_time         IS '操作时间，默认 now()；回放时间轴用本列';
COMMENT ON COLUMN emg.emg_plot_log.before_snapshot IS '变更前快照 JSON，新建时为空；体积受 emg.scheme.snapshot-max-mb 约束';
COMMENT ON COLUMN emg.emg_plot_log.after_snapshot  IS '变更后快照 JSON，删除时保留最后形态用于回放';
COMMENT ON COLUMN emg.emg_plot_log.trace_id        IS '链路标识，与请求头 X-Trace-Id 对应，排障时串联日志';

CREATE UNIQUE INDEX IF NOT EXISTS uk_emg_plot_log_seq ON emg.emg_plot_log (room_id, seq_no);
CREATE INDEX IF NOT EXISTS idx_emg_plot_log_plot ON emg.emg_plot_log (plot_id, op_time);
CREATE INDEX IF NOT EXISTS idx_emg_plot_log_op   ON emg.emg_plot_log (room_id, op_type, op_time);

-- ---------------------------------------------------------------------------
-- emg_plot_action 图形与动作绑定（动作库本身在 E1_3）
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS emg.emg_plot_action (
    bind_id     bigserial   PRIMARY KEY,
    plot_id     uuid        NOT NULL,
    action_id   bigint      NOT NULL,
    params      jsonb       NOT NULL DEFAULT '{}'::jsonb,
    duration_ms integer     NOT NULL DEFAULT 3000,
    loop_count  integer     NOT NULL DEFAULT 1,
    status      varchar(8)  NOT NULL DEFAULT 'ON',
    create_time timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_emg_plot_action UNIQUE (plot_id, action_id),
    CONSTRAINT ck_emg_plot_action_status CHECK (status IN ('ON', 'OFF')),
    CONSTRAINT ck_emg_plot_action_duration CHECK (duration_ms > 0),
    CONSTRAINT ck_emg_plot_action_loop CHECK (loop_count >= 0)
);

COMMENT ON TABLE emg.emg_plot_action IS '图形与动作绑定（同一图形同一动作仅一条，覆盖参数走更新）';
COMMENT ON COLUMN emg.emg_plot_action.bind_id     IS '绑定主键，bigserial';
COMMENT ON COLUMN emg.emg_plot_action.plot_id     IS '图形 ID，逻辑关联 emg_plot.plot_id';
COMMENT ON COLUMN emg.emg_plot_action.action_id   IS '动作库 ID，逻辑关联 emg_action_lib.action_id（E1_3 建表）';
COMMENT ON COLUMN emg.emg_plot_action.params      IS '动作参数 JSON，覆盖动作库的 params_default';
COMMENT ON COLUMN emg.emg_plot_action.duration_ms IS '单次播放时长毫秒，默认 3000';
COMMENT ON COLUMN emg.emg_plot_action.loop_count  IS '循环次数，0 表示无限循环';
COMMENT ON COLUMN emg.emg_plot_action.status      IS '绑定状态：ON 生效 / OFF 停用（逻辑下线，不物理删除）';
COMMENT ON COLUMN emg.emg_plot_action.create_time IS '绑定时间，默认 now()';

CREATE INDEX IF NOT EXISTS idx_emg_plot_action_plot ON emg.emg_plot_action (plot_id, status);

-- ---------------------------------------------------------------------------
-- 只读视图：标绘摘要与留痕摘要。
-- 摘要视图剔除 geom 与前后快照两处大字段：列表、对账、回放索引页都不需要整份几何。
-- ---------------------------------------------------------------------------
CREATE OR REPLACE VIEW emg.v_emg_plot_summary AS
SELECT p.plot_id, p.room_id, r.room_no, p.plot_type, p.icon_id, p.text_id,
       p.zindex, p.locked, p.visible, p.perm_scope, p.card_tpl_id,
       p.version_no, p.created_by, p.create_time, p.update_time
FROM emg.emg_plot p
JOIN emg.emg_room r ON r.room_id = p.room_id
WHERE p.deleted = false;

COMMENT ON VIEW emg.v_emg_plot_summary IS '图形摘要只读视图：剔除 geom 与 style，用于列表与对账';

CREATE OR REPLACE VIEW emg.v_emg_plot_log AS
SELECT l.log_id, l.room_id, r.room_no, l.plot_id, l.seq_no, l.op_type,
       l.operator_id, l.operator_name, l.op_time, l.trace_id
FROM emg.emg_plot_log l
JOIN emg.emg_room r ON r.room_id = l.room_id
WHERE r.deleted = false;

COMMENT ON VIEW emg.v_emg_plot_log IS '留痕摘要只读视图：剔除前后快照，用于回放索引与统计';

-- ---------------------------------------------------------------------------
-- P3 增补索引：留痕筛选与回放查询（E801/E804/E806）。
--
-- E801 支持按人、按类型、按时间三种筛选，原有两个索引覆盖不了「按人 + 时间」：
-- idx_emg_plot_log_op 以 op_type 为第二列，operator_id 落在过滤条件里只能顺序扫描。
-- 回放与统计按 (room_id, op_time) 区间扫描，也没有可用索引（idx_emg_plot_log_plot 的首列是 plot_id）。
-- 两张索引都只加不删，不影响既有查询计划；归属为 emg_ 前缀对象，符合 sql/emg 归属约束。
-- ---------------------------------------------------------------------------
CREATE INDEX IF NOT EXISTS idx_emg_plot_log_operator ON emg.emg_plot_log (room_id, operator_id, op_time);
CREATE INDEX IF NOT EXISTS idx_emg_plot_log_time ON emg.emg_plot_log (room_id, op_time);

COMMENT ON INDEX emg.idx_emg_plot_log_operator IS '留痕按操作人筛选（E801）与按人分组统计（E806）';
COMMENT ON INDEX emg.idx_emg_plot_log_time IS '留痕按时间范围筛选（E801/E806）与回放时间轴（E804）';
