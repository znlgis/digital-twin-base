-- ============================================================================
-- V1_12__emg_menus.sql
-- 业务系统（协同标绘）菜单与 emg:* 按钮权限（MySQL / RuoYi 主库）
--
-- 背景：P5 交付了管理端六页（房间 / 方案 / 图标 / 动作 / 模板 / 留痕），但 RuoYi 的路由
--       来自 sys_menu，不建菜单则页面无法进入，@PreAuthorize 的权限串也无处授予。
--       门户工作台（/portal/emg/room/:roomNo）是静态路由，不依赖本脚本，但它调用的
--       emg:* 接口仍需本脚本登记权限串，否则门户角色拿不到这些权限。
--
-- 结构：emg 一级菜单 + 六个 C 型页面 + 各页面的 F 型按钮权限。
-- 权限串口径（详设 §6.2 表 6-2）：emg:{模块}:{动作}，动作取 list/query/add/edit/remove/
--       publish/share/export/replay 之一；按钮权限必须与后端 @PreAuthorize 逐字一致，
--       不一致时以接口注解为准并在启动自检中报错。
--
-- 幂等：一级菜单按 path+menu_type 判存在；页面按 path+component 判存在；按钮按 perms 判存在。
--       可重复执行。
-- 执行：mysql -h <host> -u <user> -p ry-vue < sql/V1_12__emg_menus.sql
-- ============================================================================

-- ---------------------------------------------------------------- 0) 前置检查
-- @emg_id 必须在本脚本内显式求值：变量不跨脚本/会话保留，缺失时 parent_id 会写成 NULL，
-- 表现为管理端菜单树里出现一批「无父节点」的孤儿页面（现象是侧边栏点不开）。
SET @emg_id = (SELECT menu_id FROM sys_menu WHERE path = 'emg' AND menu_type = 'M' LIMIT 1);

-- ---------------------------------------------------------------- 1) 一级菜单
INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '协同标绘', 0, 6, 'emg', NULL, 'Emg', 1, 0, 'M', '0', '0', NULL, 'chart', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE path = 'emg' AND menu_type = 'M');

SET @emg_id = (SELECT menu_id FROM sys_menu WHERE path = 'emg' AND menu_type = 'M' LIMIT 1);

-- ---------------------------------------------------------------- 2) 页面菜单（C 型）
-- 房间管理：路由 /emg/room（详设 §7.5 表 7-6）
INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '房间管理', @emg_id, 1, 'room', 'emg/room/index', 'EmgRoom',
       1, 0, 'C', '0', '0', 'emg:room:list', 'peoples', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE path = 'room' AND component = 'emg/room/index');

-- 方案管理：路由 /emg/scheme（详设 §7.5 表 7-6）
INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '方案管理', @emg_id, 2, 'scheme', 'emg/scheme/index', 'EmgScheme',
       1, 0, 'C', '0', '0', 'emg:scheme:list', 'documentation', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE path = 'scheme' AND component = 'emg/scheme/index');

-- 图标库：路由 /emg/icon（详设 §7.5 表 7-6）
INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '图标库', @emg_id, 3, 'icon', 'emg/icon/index', 'EmgIcon',
       1, 0, 'C', '0', '0', 'emg:icon:list', 'star', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE path = 'icon' AND component = 'emg/icon/index');

-- 动作库：路由 /emg/action（详设 §7.5 表 7-6）
INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '动作库', @emg_id, 4, 'action', 'emg/action/index', 'EmgAction',
       1, 0, 'C', '0', '0', 'emg:action:list', 'skill', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE path = 'action' AND component = 'emg/action/index');

-- 模板管理：路由 /emg/template（详设 §7.5 表 7-6）
INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '模板管理', @emg_id, 5, 'template', 'emg/template/index', 'EmgTemplate',
       1, 0, 'C', '0', '0', 'emg:template:list', 'list', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE path = 'template' AND component = 'emg/template/index');

-- 留痕查询：路由 /emg/log（详设 §7.5 表 7-6）
INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '留痕查询', @emg_id, 6, 'log', 'emg/log/index', 'EmgLog',
       1, 0, 'C', '0', '0', 'emg:log:list', 'time', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE path = 'log' AND component = 'emg/log/index');

-- 页面 ID 回填（按钮的 parent_id）
SET @menu_room = (SELECT menu_id FROM sys_menu WHERE path = 'room' AND component = 'emg/room/index' LIMIT 1);
SET @menu_scheme = (SELECT menu_id FROM sys_menu WHERE path = 'scheme' AND component = 'emg/scheme/index' LIMIT 1);
SET @menu_icon = (SELECT menu_id FROM sys_menu WHERE path = 'icon' AND component = 'emg/icon/index' LIMIT 1);
SET @menu_action = (SELECT menu_id FROM sys_menu WHERE path = 'action' AND component = 'emg/action/index' LIMIT 1);
SET @menu_template = (SELECT menu_id FROM sys_menu WHERE path = 'template' AND component = 'emg/template/index' LIMIT 1);
SET @menu_log = (SELECT menu_id FROM sys_menu WHERE path = 'log' AND component = 'emg/log/index' LIMIT 1);

-- ---------------------------------------------------------------- 3) 按钮权限（F 型）
-- 说明：同一页面下的按钮按 order_num 递增；不同页面各自从 1 开始编号。
-- 密码类与口令类接口没有独立权限串（走 emg:room:query），不在本处登记。
INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '房间查询', @menu_room, 1, '', NULL, '', 1, 0, 'F', '0', '0', 'emg:room:query', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'emg:room:query');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '房间新增', @menu_room, 2, '', NULL, '', 1, 0, 'F', '0', '0', 'emg:room:add', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'emg:room:add');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '房间修改', @menu_room, 3, '', NULL, '', 1, 0, 'F', '0', '0', 'emg:room:edit', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'emg:room:edit');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '房间删除', @menu_room, 4, '', NULL, '', 1, 0, 'F', '0', '0', 'emg:room:remove', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'emg:room:remove');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '房间邀请', @menu_room, 5, '', NULL, '', 1, 0, 'F', '0', '0', 'emg:room:share', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'emg:room:share');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '成员查询', @menu_room, 6, '', NULL, '', 1, 0, 'F', '0', '0', 'emg:member:list', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'emg:member:list');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '成员新增', @menu_room, 7, '', NULL, '', 1, 0, 'F', '0', '0', 'emg:member:add', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'emg:member:add');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '成员修改', @menu_room, 8, '', NULL, '', 1, 0, 'F', '0', '0', 'emg:member:edit', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'emg:member:edit');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '成员移除', @menu_room, 9, '', NULL, '', 1, 0, 'F', '0', '0', 'emg:member:remove', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'emg:member:remove');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '方案归档', @menu_scheme, 1, '', NULL, '', 1, 0, 'F', '0', '0', 'emg:scheme:add', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'emg:scheme:add');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '方案查询', @menu_scheme, 2, '', NULL, '', 1, 0, 'F', '0', '0', 'emg:scheme:query', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'emg:scheme:query');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '方案修改', @menu_scheme, 3, '', NULL, '', 1, 0, 'F', '0', '0', 'emg:scheme:edit', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'emg:scheme:edit');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '方案发布', @menu_scheme, 4, '', NULL, '', 1, 0, 'F', '0', '0', 'emg:scheme:publish', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'emg:scheme:publish');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '方案共享', @menu_scheme, 5, '', NULL, '', 1, 0, 'F', '0', '0', 'emg:scheme:share', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'emg:scheme:share');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '方案删除', @menu_scheme, 6, '', NULL, '', 1, 0, 'F', '0', '0', 'emg:scheme:remove', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'emg:scheme:remove');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '方案导出', @menu_scheme, 7, '', NULL, '', 1, 0, 'F', '0', '0', 'emg:scheme:export', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'emg:scheme:export');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '图标查询', @menu_icon, 1, '', NULL, '', 1, 0, 'F', '0', '0', 'emg:icon:query', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'emg:icon:query');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '图标新增', @menu_icon, 2, '', NULL, '', 1, 0, 'F', '0', '0', 'emg:icon:add', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'emg:icon:add');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '图标修改', @menu_icon, 3, '', NULL, '', 1, 0, 'F', '0', '0', 'emg:icon:edit', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'emg:icon:edit');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '图标删除', @menu_icon, 4, '', NULL, '', 1, 0, 'F', '0', '0', 'emg:icon:remove', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'emg:icon:remove');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '动作新增', @menu_action, 1, '', NULL, '', 1, 0, 'F', '0', '0', 'emg:action:add', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'emg:action:add');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '动作修改', @menu_action, 2, '', NULL, '', 1, 0, 'F', '0', '0', 'emg:action:edit', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'emg:action:edit');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '动作删除', @menu_action, 3, '', NULL, '', 1, 0, 'F', '0', '0', 'emg:action:remove', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'emg:action:remove');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '模板查询', @menu_template, 1, '', NULL, '', 1, 0, 'F', '0', '0', 'emg:template:query', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'emg:template:query');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '模板新增', @menu_template, 2, '', NULL, '', 1, 0, 'F', '0', '0', 'emg:template:add', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'emg:template:add');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '模板修改', @menu_template, 3, '', NULL, '', 1, 0, 'F', '0', '0', 'emg:template:edit', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'emg:template:edit');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '模板删除', @menu_template, 4, '', NULL, '', 1, 0, 'F', '0', '0', 'emg:template:remove', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'emg:template:remove');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '留痕查询详情', @menu_log, 1, '', NULL, '', 1, 0, 'F', '0', '0', 'emg:log:query', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'emg:log:query');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '留痕回放', @menu_log, 2, '', NULL, '', 1, 0, 'F', '0', '0', 'emg:log:replay', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'emg:log:replay');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '留痕导出', @menu_log, 3, '', NULL, '', 1, 0, 'F', '0', '0', 'emg:log:export', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'emg:log:export');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '图形查询', @menu_room, 10, '', NULL, '', 1, 0, 'F', '0', '0', 'emg:plot:list', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'emg:plot:list');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '图形查询详情', @menu_room, 11, '', NULL, '', 1, 0, 'F', '0', '0', 'emg:plot:query', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'emg:plot:query');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '图形新增', @menu_room, 12, '', NULL, '', 1, 0, 'F', '0', '0', 'emg:plot:add', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'emg:plot:add');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '图形修改', @menu_room, 13, '', NULL, '', 1, 0, 'F', '0', '0', 'emg:plot:edit', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'emg:plot:edit');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '图形删除', @menu_room, 14, '', NULL, '', 1, 0, 'F', '0', '0', 'emg:plot:remove', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'emg:plot:remove');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '图形导出', @menu_room, 15, '', NULL, '', 1, 0, 'F', '0', '0', 'emg:plot:export', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'emg:plot:export');

-- ---------------------------------------------------------------- 4) 超级管理员授权
-- 只给 role_id=1（admin）授权；其他角色的授予走「系统管理 → 角色管理」按需勾选，
-- 避免把业务写权限默认发给所有账号。
INSERT INTO sys_role_menu (role_id, menu_id)
SELECT 1, m.menu_id FROM sys_menu m
WHERE (m.path = 'emg' OR m.parent_id = @emg_id OR m.parent_id IN (@menu_room, @menu_scheme, @menu_icon, @menu_action, @menu_template, @menu_log))
  AND NOT EXISTS (SELECT 1 FROM sys_role_menu rm WHERE rm.role_id = 1 AND rm.menu_id = m.menu_id);

-- ---------------------------------------------------------------- 5) 门户只读角色（可选）
-- 门户工作台需要成员/图形/留痕/方案只读权限与标绘写权限（协同标绘本身就是门户的职责）。
-- 这里按权限串白名单授予 role_key = 'gis_viewer'（门户「地图用户」，V1_7 建立）。
-- 用 FIND_IN_SET 精确匹配，不用 LIKE 前缀：'emg:room:%' 会把 add/edit/remove 一起放进来。
SET @emg_portal_perms = CONCAT(
    'emg:room:list,emg:room:query,',
    'emg:member:list,',
    'emg:plot:list,emg:plot:query,emg:plot:add,emg:plot:edit,emg:plot:remove,',
    'emg:action:add,emg:action:remove,emg:icon:list,emg:template:list,emg:template:query,',
    'emg:log:list,emg:log:query,emg:log:replay,',
    'emg:scheme:list,emg:scheme:query'
);

INSERT INTO sys_role_menu (role_id, menu_id)
SELECT r.role_id, m.menu_id
FROM sys_role r
JOIN sys_menu m ON FIND_IN_SET(m.perms, @emg_portal_perms) > 0
WHERE r.role_key = 'gis_viewer'
  AND NOT EXISTS (SELECT 1 FROM sys_role_menu rm WHERE rm.role_id = r.role_id AND rm.menu_id = m.menu_id);

-- ---------------------------------------------------------------- 6) 自检（手工执行）
-- 列出所有 emg 权限串，核对是否与后端 @PreAuthorize 一致：
--   SELECT perms, COUNT(*) FROM sys_menu WHERE perms LIKE 'emg:%' GROUP BY perms ORDER BY perms;
-- 列出门户角色实际拿到的 emg 权限：
--   SELECT m.perms FROM sys_role r
--     JOIN sys_role_menu rm ON rm.role_id = r.role_id
--     JOIN sys_menu m ON m.menu_id = rm.menu_id
--    WHERE r.role_key = 'gis_viewer' AND m.perms LIKE 'emg:%' ORDER BY m.perms;

-- ---------------------------------------------------------------- 7) 不授予的权限（明确记录）
-- 以下权限串刻意不发给门户角色：
--   emg:room:add / emg:room:edit / emg:room:remove / emg:room:share   房间生命周期管理
--   emg:member:add / emg:member:edit / emg:member:remove             成员与席位管理
--   emg:scheme:add / emg:scheme:edit / emg:scheme:publish / emg:scheme:share / emg:scheme:remove / emg:scheme:export
--   emg:icon:add / emg:icon:edit / emg:icon:remove                   符号库维护
--   emg:action:list / emg:action:edit                               动作库维护
--   emg:template:add / emg:template:edit / emg:template:remove       模板维护
--   emg:log:export                                                   证据链批量导出
-- 注意：emg:plot:add / edit / remove 是门户标绘工作台的核心动作，必须授予；
--   门户只读角色若只想要「看」，应在角色管理里改用自定义只读角色，而不是改本脚本。
