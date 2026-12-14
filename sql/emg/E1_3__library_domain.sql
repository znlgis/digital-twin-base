-- =======================================================================
-- E1_3__library_domain.sql —— 库域（B2 / V1.0 §5.6 代码 5-4、业务方案 §5.7—§5.9）
--
-- 内容：emg_icon_catalog（图标分类树）、emg_icon（图标）、emg_action_lib（动作库）、
--       emg_text_template（文本模板）、emg_card_template（信息卡片模板）、
--       emg_room_template（事件模板）。
-- 幂等：CREATE TABLE / INDEX / VIEW 带 IF NOT EXISTS 或 OR REPLACE；种子数据用
--       ON CONFLICT DO NOTHING 或 NOT EXISTS 守卫，重复执行不报错、不重复插入。
--
-- 取舍记录（与详设正文的差异，均在对应表注释里重述）：
-- 1) 详设 §5.9 表 5-4 的脚本清单把 emg_plot_log 与 emg_action_lib、emg_plot_action 放在
--    同一个 E1_3 里；但 P3 已把 emg_plot_log 与 emg_plot_action 落在 E1_2（标绘域先交付），
--    为避免同名脚本职责重叠，本脚本只补建 emg_action_lib，不重复建已存在的两张表。
-- 2) emg_text_template.bg_alpha 采用 smallint 0—100（业务方案表 6-12「背景透明度 0 至 100」），
--    而不是代码 5-4 的 numeric(3,2) 默认 0.6。理由：接口与前端传的都是整数百分比，
--    用 numeric(3,2) 会让「50」被存成 50.00 而含义变成 5000%，两侧必须有一侧做转换；
--    直接把列定义成整数并加检查约束，语义只有一处。
-- 3) emg_icon 增加 mime_type / use_count / update_time / deleted 四列（业务方案表 6-10 有
--    mime_type 与 use_count，代码 5-4 未列）。mime_type 用于文件流接口直接回 Content-Type，
--    避免每次按 svg_text 是否为空再猜一次；use_count 供「最近使用」排序；
--    update_time / deleted 与其余业务表保持一致（软删 + 修改时间）。
-- 4) emg_room_template 增加 scope / owner_id / update_time：业务方案 §5.7 要求模板分
--    系统预置与自定义两类、系统预置不可删除仅可停用，代码 5-4 没有区分字段，
--    只能靠「谁都能删」或「谁都不能删」二选一，两者都不对。
-- 5) 不存二进制：图标位图经 SPI-05 落平台对象存储，本 schema 只存 asset_id 与 svg_text。
-- 6) 不建物理外键（§5.1）：category_id / icon_category_id 均为逻辑引用。
-- =======================================================================

-- ---------------------------------------------------------------------------
-- emg_icon_catalog 图标分类树（parent_id 自关联，层级不超过三级）
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS emg.emg_icon_catalog (
    category_id   bigserial    PRIMARY KEY,
    parent_id     bigint,
    category_name varchar(64)  NOT NULL,
    category_code varchar(32)  NOT NULL,
    sort_no       integer      NOT NULL DEFAULT 0,
    scope         varchar(8)   NOT NULL DEFAULT 'SYSTEM',
    owner_id      bigint,
    status        varchar(8)   NOT NULL DEFAULT 'ON',
    create_time   timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT uk_emg_icon_catalog_code UNIQUE (category_code),
    CONSTRAINT ck_emg_icon_catalog_scope CHECK (scope IN ('SYSTEM', 'PERSONAL')),
    CONSTRAINT ck_emg_icon_catalog_status CHECK (status IN ('ON', 'OFF'))
);

COMMENT ON TABLE  emg.emg_icon_catalog IS '图标分类树：parent_id 自关联，服务层限制层级不超过三级';
COMMENT ON COLUMN emg.emg_icon_catalog.category_id   IS '分类主键，bigserial';
COMMENT ON COLUMN emg.emg_icon_catalog.parent_id     IS '上级分类 ID，空表示一级分类；逻辑引用本表 category_id';
COMMENT ON COLUMN emg.emg_icon_catalog.category_name IS '分类名称，如「消防」';
COMMENT ON COLUMN emg.emg_icon_catalog.category_code IS '分类编码，全局唯一，供批量导入按编码映射分类';
COMMENT ON COLUMN emg.emg_icon_catalog.sort_no       IS '同级排序号，升序展示';
COMMENT ON COLUMN emg.emg_icon_catalog.scope         IS '作用域：SYSTEM 系统预置全员可见 / PERSONAL 个性分类仅属主与部门可见';
COMMENT ON COLUMN emg.emg_icon_catalog.owner_id      IS '个性分类属主用户 ID，逻辑关联平台 sys_user.user_id；系统分类为空';
COMMENT ON COLUMN emg.emg_icon_catalog.status        IS '状态：ON 启用 / OFF 停用；停用后不再出现在分类树与选择面板';
COMMENT ON COLUMN emg.emg_icon_catalog.create_time   IS '创建时间，默认 now()';

CREATE INDEX IF NOT EXISTS idx_emg_icon_catalog_parent ON emg.emg_icon_catalog (parent_id, sort_no);
COMMENT ON INDEX emg.idx_emg_icon_catalog_parent IS '分类树按父节点取子节点并排序（E501）';

-- ---------------------------------------------------------------------------
-- emg_icon 图标（矢量存 svg_text，位图存 asset_id，二选一）
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS emg.emg_icon (
    icon_id     bigserial    PRIMARY KEY,
    category_id bigint       NOT NULL,
    icon_name   varchar(64)  NOT NULL,
    icon_code   varchar(64)  NOT NULL,
    asset_id    varchar(64),
    svg_text    text,
    mime_type   varchar(32),
    width       integer      NOT NULL DEFAULT 32,
    height      integer      NOT NULL DEFAULT 32,
    keywords    varchar(200),
    scope       varchar(8)   NOT NULL DEFAULT 'SYSTEM',
    status      varchar(8)   NOT NULL DEFAULT 'ON',
    owner_id    bigint,
    use_count   integer      NOT NULL DEFAULT 0,
    create_time timestamptz  NOT NULL DEFAULT now(),
    update_time timestamptz,
    deleted     boolean      NOT NULL DEFAULT false,
    CONSTRAINT uk_emg_icon_code UNIQUE (icon_code),
    CONSTRAINT ck_emg_icon_scope CHECK (scope IN ('SYSTEM', 'PERSONAL')),
    CONSTRAINT ck_emg_icon_status CHECK (status IN ('ON', 'OFF')),
    CONSTRAINT ck_emg_icon_size CHECK (width > 0 AND height > 0),
    CONSTRAINT ck_emg_icon_use_count CHECK (use_count >= 0)
);

COMMENT ON TABLE  emg.emg_icon IS '图标：矢量存 svg_text、位图存 asset_id；数据库不存二进制（§6.7）';
COMMENT ON COLUMN emg.emg_icon.icon_id     IS '图标主键，bigserial';
COMMENT ON COLUMN emg.emg_icon.category_id IS '所属分类 ID，逻辑引用 emg_icon_catalog.category_id';
COMMENT ON COLUMN emg.emg_icon.icon_name   IS '图标名称，同一分类内不可重复（服务层校验）';
COMMENT ON COLUMN emg.emg_icon.icon_code   IS '图标编码，全局唯一；检索时编码精确匹配';
COMMENT ON COLUMN emg.emg_icon.asset_id    IS '平台资产 ID（SPI-05 上传所得），位图必填、矢量可空';
COMMENT ON COLUMN emg.emg_icon.svg_text    IS 'SVG 源码，优先于 asset_id 使用；已通过内容安全校验（禁 script/onload 等）';
COMMENT ON COLUMN emg.emg_icon.mime_type   IS 'MIME 类型：image/svg+xml 或 image/png；文件流接口直接回该值';
COMMENT ON COLUMN emg.emg_icon.width       IS '图标宽度（像素），默认 32；PNG 上传时取自文件头';
COMMENT ON COLUMN emg.emg_icon.height      IS '图标高度（像素），默认 32；PNG 上传时取自文件头';
COMMENT ON COLUMN emg.emg_icon.keywords    IS '检索关键词，逗号分隔，参与关键词模糊检索';
COMMENT ON COLUMN emg.emg_icon.scope       IS '作用域：SYSTEM 全员可见 / PERSONAL 仅上传者与其部门可见';
COMMENT ON COLUMN emg.emg_icon.status      IS '状态：ON 启用 / OFF 停用；停用后标绘面板不可选（6020）';
COMMENT ON COLUMN emg.emg_icon.owner_id    IS '上传者用户 ID；系统图标为空';
COMMENT ON COLUMN emg.emg_icon.use_count   IS '被引用次数，用于「最近使用」排序；由服务层在落图时累加';
COMMENT ON COLUMN emg.emg_icon.create_time IS '创建时间，默认 now()';
COMMENT ON COLUMN emg.emg_icon.update_time IS '最后修改时间';
COMMENT ON COLUMN emg.emg_icon.deleted     IS '逻辑删除标记；被图形引用的图标不得删除（6022），删除改为置 status=OFF';

CREATE INDEX IF NOT EXISTS idx_emg_icon_cat ON emg.emg_icon (category_id, status) WHERE deleted = false;
COMMENT ON INDEX emg.idx_emg_icon_cat IS '按分类取启用图标（E502）与分类内检索（S-10）';
CREATE INDEX IF NOT EXISTS idx_emg_icon_name ON emg.emg_icon (icon_name);
COMMENT ON INDEX emg.idx_emg_icon_name IS '关键词检索按名称前缀/模糊匹配（E506）';
CREATE INDEX IF NOT EXISTS idx_emg_icon_code ON emg.emg_icon (icon_code);
COMMENT ON INDEX emg.idx_emg_icon_code IS '编码精确检索与批量导入判重（E506/E507）';

-- ---------------------------------------------------------------------------
-- emg_action_lib 动作库（四类动作：BLINK / SCALE / ROTATE / PATH）
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS emg.emg_action_lib (
    action_id      bigserial    PRIMARY KEY,
    action_name    varchar(64)  NOT NULL,
    action_type    varchar(16)  NOT NULL,
    params_default jsonb        NOT NULL DEFAULT '{}'::jsonb,
    category       varchar(32),
    builtin        boolean      NOT NULL DEFAULT false,
    owner_id       bigint,
    status         varchar(8)   NOT NULL DEFAULT 'ON',
    create_time    timestamptz  NOT NULL DEFAULT now(),
    update_time    timestamptz,
    CONSTRAINT ck_emg_action_type CHECK (action_type IN ('BLINK', 'SCALE', 'ROTATE', 'PATH')),
    CONSTRAINT ck_emg_action_status CHECK (status IN ('ON', 'OFF'))
);

COMMENT ON TABLE  emg.emg_action_lib IS '动作库：四类预设动作，内置动作可停用不可删除';
COMMENT ON COLUMN emg.emg_action_lib.action_id      IS '动作主键，bigserial';
COMMENT ON COLUMN emg.emg_action_lib.action_name    IS '动作名称，2 至 64 字';
COMMENT ON COLUMN emg.emg_action_lib.action_type    IS '动作类型：BLINK 闪烁 / SCALE 放大 / ROTATE 旋转 / PATH 路径移动';
COMMENT ON COLUMN emg.emg_action_lib.params_default IS '默认参数 JSON；绑定时可覆盖，覆盖值存 emg_plot_action.params';
COMMENT ON COLUMN emg.emg_action_lib.category       IS '动作分类，用于面板分组';
COMMENT ON COLUMN emg.emg_action_lib.builtin        IS '是否内置：内置动作不可硬删，只能置 status=OFF 下线';
COMMENT ON COLUMN emg.emg_action_lib.owner_id       IS '自定义动作属主用户 ID；内置动作为空';
COMMENT ON COLUMN emg.emg_action_lib.status         IS '状态：ON 启用 / OFF 停用；停用不会解除既有绑定（业务方案 §5.9）';
COMMENT ON COLUMN emg.emg_action_lib.create_time    IS '创建时间，默认 now()';
COMMENT ON COLUMN emg.emg_action_lib.update_time    IS '最后修改时间';

CREATE INDEX IF NOT EXISTS idx_emg_action_type ON emg.emg_action_lib (action_type, status);
COMMENT ON INDEX emg.idx_emg_action_type IS '动作库按类型筛选（E401）';

-- ---------------------------------------------------------------------------
-- emg_text_template 文本模板（标题/说明/标注/图名四类）
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS emg.emg_text_template (
    text_tpl_id  bigserial    PRIMARY KEY,
    tpl_name     varchar(64)  NOT NULL,
    text_type    varchar(16)  NOT NULL,
    font_family  varchar(32)  NOT NULL DEFAULT '思源黑体',
    font_size    integer      NOT NULL DEFAULT 14,
    font_color   varchar(16)  NOT NULL DEFAULT '#FFFFFF',
    border_style varchar(16),
    bg_color     varchar(16),
    bg_alpha     integer      NOT NULL DEFAULT 60,
    align        varchar(8)   NOT NULL DEFAULT 'LEFT',
    scope        varchar(8)   NOT NULL DEFAULT 'SYSTEM',
    owner_id     bigint,
    status       varchar(8)   NOT NULL DEFAULT 'ON',
    create_time  timestamptz  NOT NULL DEFAULT now(),
    update_time  timestamptz,
    CONSTRAINT ck_emg_text_type CHECK (text_type IN ('TITLE', 'NOTE', 'LABEL', 'MAPNAME')),
    CONSTRAINT ck_emg_text_scope CHECK (scope IN ('SYSTEM', 'PERSONAL')),
    CONSTRAINT ck_emg_text_status CHECK (status IN ('ON', 'OFF')),
    CONSTRAINT ck_emg_text_font_size CHECK (font_size BETWEEN 8 AND 72),
    CONSTRAINT ck_emg_text_bg_alpha CHECK (bg_alpha BETWEEN 0 AND 100),
    CONSTRAINT ck_emg_text_border CHECK (border_style IS NULL OR border_style IN ('SOLID', 'DASHED', 'NONE')),
    CONSTRAINT ck_emg_text_align CHECK (align IN ('LEFT', 'CENTER', 'RIGHT'))
);

COMMENT ON TABLE  emg.emg_text_template IS '文本模板：标题 TITLE / 说明 NOTE / 标注 LABEL / 图名 MAPNAME';
COMMENT ON COLUMN emg.emg_text_template.text_tpl_id  IS '文本模板主键，bigserial';
COMMENT ON COLUMN emg.emg_text_template.tpl_name     IS '模板名称';
COMMENT ON COLUMN emg.emg_text_template.text_type    IS '文本类型：TITLE / NOTE / LABEL / MAPNAME，决定默认字号与对齐';
COMMENT ON COLUMN emg.emg_text_template.font_family IS '字体，取平台已安装的受限集合，避免跨端渲染差异';
COMMENT ON COLUMN emg.emg_text_template.font_size   IS '字号，8 至 72';
COMMENT ON COLUMN emg.emg_text_template.font_color  IS '字体颜色，十六进制 #RRGGBB';
COMMENT ON COLUMN emg.emg_text_template.border_style IS '边框样式：SOLID 实线 / DASHED 虚线 / NONE 无；空按无处理';
COMMENT ON COLUMN emg.emg_text_template.bg_color    IS '背景颜色，十六进制；空表示透明背景';
COMMENT ON COLUMN emg.emg_text_template.bg_alpha    IS '背景透明度，0 至 100 的整数百分比（见脚本头取舍 2）';
COMMENT ON COLUMN emg.emg_text_template.align       IS '对齐方式：LEFT 左 / CENTER 中 / RIGHT 右';
COMMENT ON COLUMN emg.emg_text_template.scope       IS '作用域：SYSTEM 系统预置不可删 / PERSONAL 个人模板仅本人与部门可见';
COMMENT ON COLUMN emg.emg_text_template.owner_id    IS '个人模板属主用户 ID；系统模板为空';
COMMENT ON COLUMN emg.emg_text_template.status      IS '状态：ON 启用 / OFF 停用；系统模板删除即置停用';
COMMENT ON COLUMN emg.emg_text_template.create_time IS '创建时间，默认 now()';
COMMENT ON COLUMN emg.emg_text_template.update_time IS '最后修改时间';

CREATE INDEX IF NOT EXISTS idx_emg_text_type ON emg.emg_text_template (text_type, scope);
COMMENT ON INDEX emg.idx_emg_text_type IS '文本模板按类型与作用域分页（E605）';

-- ---------------------------------------------------------------------------
-- emg_card_template 信息卡片模板（fields 最多 12 项，服务层校验）
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS emg.emg_card_template (
    card_tpl_id  bigserial    PRIMARY KEY,
    tpl_name     varchar(64)  NOT NULL,
    event_type   varchar(32),
    fields       jsonb        NOT NULL DEFAULT '[]'::jsonb,
    jump_url_tpl varchar(300),
    scope        varchar(8)   NOT NULL DEFAULT 'SYSTEM',
    owner_id     bigint,
    status       varchar(8)   NOT NULL DEFAULT 'ON',
    create_time  timestamptz  NOT NULL DEFAULT now(),
    update_time  timestamptz,
    CONSTRAINT ck_emg_card_scope CHECK (scope IN ('SYSTEM', 'PERSONAL')),
    CONSTRAINT ck_emg_card_status CHECK (status IN ('ON', 'OFF'))
);

COMMENT ON TABLE  emg.emg_card_template IS '信息卡片模板：字段定义与跳转地址模板；被引用时不可删除只能停用';
COMMENT ON COLUMN emg.emg_card_template.card_tpl_id  IS '卡片模板主键，bigserial';
COMMENT ON COLUMN emg.emg_card_template.tpl_name     IS '模板名称';
COMMENT ON COLUMN emg.emg_card_template.event_type   IS '适用事件类型，可空表示全部';
COMMENT ON COLUMN emg.emg_card_template.fields       IS '字段数组 JSON：key/label/source(static|api|geom)/value/apiPath/pathExpr/format/unit/visible，最多 12 项';
COMMENT ON COLUMN emg.emg_card_template.jump_url_tpl IS '跳转地址模板，含 {key} 占位符；只允许站内相对路径或 https 绝对地址，禁止 javascript 伪协议';
COMMENT ON COLUMN emg.emg_card_template.scope        IS '作用域：SYSTEM 系统预置不可删 / PERSONAL 个人模板';
COMMENT ON COLUMN emg.emg_card_template.owner_id     IS '个人模板属主用户 ID；系统模板为空';
COMMENT ON COLUMN emg.emg_card_template.status       IS '状态：ON 启用 / OFF 停用';
COMMENT ON COLUMN emg.emg_card_template.create_time  IS '创建时间，默认 now()';
COMMENT ON COLUMN emg.emg_card_template.update_time  IS '最后修改时间';

CREATE INDEX IF NOT EXISTS idx_emg_card_event ON emg.emg_card_template (event_type, status);
COMMENT ON INDEX emg.idx_emg_card_event IS '卡片模板按事件类型分页（E607）与 E310 取模板';

-- ---------------------------------------------------------------------------
-- emg_room_template 事件模板（图元、图层结构、配色；建房时读取一次）
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS emg.emg_room_template (
    template_id      bigserial    PRIMARY KEY,
    template_name    varchar(64)  NOT NULL,
    event_type       varchar(32)  NOT NULL,
    icon_category_id bigint,
    layer_schema     jsonb        NOT NULL DEFAULT '{}'::jsonb,
    color_scheme     jsonb        NOT NULL DEFAULT '{}'::jsonb,
    is_default       boolean      NOT NULL DEFAULT false,
    status           varchar(8)   NOT NULL DEFAULT 'ON',
    scope            varchar(8)   NOT NULL DEFAULT 'SYSTEM',
    owner_id         bigint,
    create_time      timestamptz  NOT NULL DEFAULT now(),
    update_time      timestamptz,
    CONSTRAINT ck_emg_room_tpl_status CHECK (status IN ('ON', 'OFF')),
    CONSTRAINT ck_emg_room_tpl_scope CHECK (scope IN ('SYSTEM', 'PERSONAL'))
);

COMMENT ON TABLE  emg.emg_room_template IS '事件标绘模板：图元、图层结构、配色；模板变更不影响已创建房间';
COMMENT ON COLUMN emg.emg_room_template.template_id     IS '模板主键，bigserial';
COMMENT ON COLUMN emg.emg_room_template.template_name   IS '模板名称，2 至 64 字';
COMMENT ON COLUMN emg.emg_room_template.event_type      IS '适用事件类型；同类型只允许一个默认模板（部分唯一索引保证）';
COMMENT ON COLUMN emg.emg_room_template.icon_category_id IS '默认展开的图标分类 ID，逻辑引用 emg_icon_catalog.category_id';
COMMENT ON COLUMN emg.emg_room_template.layer_schema    IS '图层结构 JSON：layers[].key/name/visible/plots[]，模板应用据此生成图元（E609 幂等键）';
COMMENT ON COLUMN emg.emg_room_template.color_scheme    IS '配色 JSON：primary/accent/labelBg，作为新建图形的样式初值';
COMMENT ON COLUMN emg.emg_room_template.is_default      IS '是否该事件类型的默认模板；同类型唯一，设为默认时服务层自动取消原默认';
COMMENT ON COLUMN emg.emg_room_template.status          IS '状态：ON 启用 / OFF 停用；停用后不可被新房间选择，已建房间不受影响';
COMMENT ON COLUMN emg.emg_room_template.scope           IS '作用域：SYSTEM 系统预置不可删 / PERSONAL 自定义模板';
COMMENT ON COLUMN emg.emg_room_template.owner_id        IS '自定义模板属主用户 ID；系统模板为空';
COMMENT ON COLUMN emg.emg_room_template.create_time     IS '创建时间，默认 now()';
COMMENT ON COLUMN emg.emg_room_template.update_time     IS '最后修改时间';

CREATE INDEX IF NOT EXISTS idx_emg_room_tpl_event ON emg.emg_room_template (event_type, status);
COMMENT ON INDEX emg.idx_emg_room_tpl_event IS '事件模板按类型分页（E601）与建房时按类型取默认模板';
-- 同一事件类型只允许一个默认模板：用部分唯一索引在数据库层兜住并发设置默认的竞态，
-- 服务层「先取消原默认再设新默认」会先释放唯一键，因此两条 UPDATE 不会互相冲突。
-- 索引只覆盖 SYSTEM 模板：默认模板是「全局初值」，个人模板若也能设默认，
-- 同一事件类型下每个用户各有一个默认，库层的唯一性就无从谈起；
-- 服务层因此拒绝 PERSONAL 模板设为默认（见 EmgTemplateServiceImpl）。
CREATE UNIQUE INDEX IF NOT EXISTS uk_emg_room_tpl_default ON emg.emg_room_template (event_type)
    WHERE is_default = true AND status = 'ON' AND scope = 'SYSTEM';
COMMENT ON INDEX emg.uk_emg_room_tpl_default IS '同一事件类型仅一个启用中的默认模板（业务方案 §5.7 关键规则）';

-- ---------------------------------------------------------------------------
-- 种子数据：六类图标分类（业务方案表 5-12）与四类内置动作（表 5-14）。
--
-- 放在脚本末尾并全部带幂等守卫，理由：种子是「字典基线」，没有它标绘面板与动作面板
-- 首屏是空的；但它又是数据而非结构，因此与建表分段而不是混排（§5.9 迁移评审要求）。
-- ---------------------------------------------------------------------------
INSERT INTO emg.emg_icon_catalog (parent_id, category_name, category_code, sort_no, scope, status)
VALUES (NULL, '应急', 'EMG_EMERGENCY', 10, 'SYSTEM', 'ON')
ON CONFLICT (category_code) DO NOTHING;
INSERT INTO emg.emg_icon_catalog (parent_id, category_name, category_code, sort_no, scope, status)
VALUES (NULL, '公安', 'EMG_POLICE', 20, 'SYSTEM', 'ON')
ON CONFLICT (category_code) DO NOTHING;
INSERT INTO emg.emg_icon_catalog (parent_id, category_name, category_code, sort_no, scope, status)
VALUES (NULL, '消防', 'EMG_FIRE', 30, 'SYSTEM', 'ON')
ON CONFLICT (category_code) DO NOTHING;
INSERT INTO emg.emg_icon_catalog (parent_id, category_name, category_code, sort_no, scope, status)
VALUES (NULL, '医疗', 'EMG_MEDICAL', 40, 'SYSTEM', 'ON')
ON CONFLICT (category_code) DO NOTHING;
INSERT INTO emg.emg_icon_catalog (parent_id, category_name, category_code, sort_no, scope, status)
VALUES (NULL, '物资', 'EMG_SUPPLY', 50, 'SYSTEM', 'ON')
ON CONFLICT (category_code) DO NOTHING;
INSERT INTO emg.emg_icon_catalog (parent_id, category_name, category_code, sort_no, scope, status)
VALUES (NULL, '危险源', 'EMG_HAZARD', 60, 'SYSTEM', 'ON')
ON CONFLICT (category_code) DO NOTHING;

INSERT INTO emg.emg_action_lib (action_name, action_type, params_default, category, builtin, status)
SELECT '闪烁', 'BLINK', '{"frequency":2,"color":"#FF3B30","opacity":1.0}'::jsonb, '基础动效', true, 'ON'
WHERE NOT EXISTS (SELECT 1 FROM emg.emg_action_lib WHERE action_name = '闪烁' AND builtin = true);
INSERT INTO emg.emg_action_lib (action_name, action_type, params_default, category, builtin, status)
SELECT '放大', 'SCALE', '{"fromScale":1.0,"toScale":2.0,"anchor":"CENTER"}'::jsonb, '基础动效', true, 'ON'
WHERE NOT EXISTS (SELECT 1 FROM emg.emg_action_lib WHERE action_name = '放大' AND builtin = true);
INSERT INTO emg.emg_action_lib (action_name, action_type, params_default, category, builtin, status)
SELECT '旋转', 'ROTATE', '{"fromAngle":0,"toAngle":360,"direction":"CW"}'::jsonb, '基础动效', true, 'ON'
WHERE NOT EXISTS (SELECT 1 FROM emg.emg_action_lib WHERE action_name = '旋转' AND builtin = true);
INSERT INTO emg.emg_action_lib (action_name, action_type, params_default, category, builtin, status)
SELECT '路径移动', 'PATH', '{"points":[],"speed":100,"roundTrip":false}'::jsonb, '路径动效', true, 'ON'
WHERE NOT EXISTS (SELECT 1 FROM emg.emg_action_lib WHERE action_name = '路径移动' AND builtin = true);

-- ---------------------------------------------------------------------------
-- 只读视图：图标摘要（剔除 svg_text 大字段，列表与选择面板不取源码）。
-- ---------------------------------------------------------------------------
CREATE OR REPLACE VIEW emg.v_emg_icon_summary AS
SELECT i.icon_id, i.category_id, c.category_code, c.category_name, i.icon_name, i.icon_code,
       i.asset_id, i.mime_type, i.width, i.height, i.keywords, i.scope, i.status,
       i.owner_id, i.use_count, i.create_time, i.update_time
FROM emg.emg_icon i
JOIN emg.emg_icon_catalog c ON c.category_id = i.category_id
WHERE i.deleted = false;

COMMENT ON VIEW emg.v_emg_icon_summary IS '图标摘要只读视图：剔除 svg_text，用于列表、检索与选择面板';
