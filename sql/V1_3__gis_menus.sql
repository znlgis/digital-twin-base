-- ============================================================================
-- V1_3__gis_menus.sql
-- GIS 功能菜单与权限（对齐详细设计 §7.3.1 路由与菜单、§6.4 权限串）
--
-- 背景：RuoYi 的路由来自 sys_menu 表，不是前端静态路由。
-- 没有菜单记录时，前端页面无法通过导航进入，@PreAuthorize 的权限串也无处授予。
--
-- 结构：GIS 一级菜单 + 各功能页面（C 类型）+ 页面内按钮权限（F 类型）
--
-- 幂等：按 path 判断是否已存在，避免重复执行插入重复菜单。
-- ============================================================================

-- 一级菜单：GIS 底图管理
INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT 'GIS 底图管理', 0, 5, 'gis', NULL, 'Gis', 1, 0, 'M', '0', '0', NULL, 'chart', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE path = 'gis' AND menu_type = 'M');

SET @gis_id = (SELECT menu_id FROM sys_menu WHERE path = 'gis' AND menu_type = 'M' LIMIT 1);

-- 页面菜单（C 类型）
INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '图层管理', @gis_id, 1, 'layer', 'gis/layer/index', 'GisLayer',
       1, 0, 'C', '0', '0', 'gis:layer:list', 'tree', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE path = 'layer' AND component = 'gis/layer/index');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '任务中心', @gis_id, 2, 'task', 'gis/task/index', 'GisTask',
       1, 0, 'C', '0', '0', 'gis:task:list', 'job', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE path = 'task' AND component = 'gis/task/index');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '三维图层', @gis_id, 3, 'threeD', 'gis/threeD/index', 'GisThreeD',
       1, 0, 'C', '0', '0', 'gis:layer:list', 'component', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE path = 'threeD' AND component = 'gis/threeD/index');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '地图', @gis_id, 4, 'map', 'gis/map/index', 'GisMap',
       1, 0, 'C', '0', '0', 'gis:layer:list', 'map', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE path = 'map' AND component = 'gis/map/index');

SET @layer_id = (SELECT menu_id FROM sys_menu WHERE path = 'layer' AND component = 'gis/layer/index' LIMIT 1);
SET @task_id  = (SELECT menu_id FROM sys_menu WHERE path = 'task'  AND component = 'gis/task/index'  LIMIT 1);
SET @three_id = (SELECT menu_id FROM sys_menu WHERE path = 'threeD' AND component = 'gis/threeD/index' LIMIT 1);

-- 按钮权限（F 类型）：图层
INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '图层查询', @layer_id, 1, '', NULL, '', 1, 0, 'F', '0', '0', 'gis:layer:query', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'gis:layer:query');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '图层新增', @layer_id, 2, '', NULL, '', 1, 0, 'F', '0', '0', 'gis:layer:add', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'gis:layer:add');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '图层编辑', @layer_id, 3, '', NULL, '', 1, 0, 'F', '0', '0', 'gis:layer:edit', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'gis:layer:edit');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '图层删除', @layer_id, 4, '', NULL, '', 1, 0, 'F', '0', '0', 'gis:layer:remove', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'gis:layer:remove');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '图层发布', @layer_id, 5, '', NULL, '', 1, 0, 'F', '0', '0', 'gis:layer:publish', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'gis:layer:publish');

-- 按钮权限：任务
INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '任务查询', @task_id, 1, '', NULL, '', 1, 0, 'F', '0', '0', 'gis:task:query', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'gis:task:query');

-- 按钮权限：资产上传
INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '资产上传', @task_id, 2, '', NULL, '', 1, 0, 'F', '0', '0', 'gis:asset:upload', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'gis:asset:upload');

-- 按钮权限：要素
INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '要素查询', @three_id, 1, '', NULL, '', 1, 0, 'F', '0', '0', 'gis:feature:query', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'gis:feature:query');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '要素编辑', @three_id, 2, '', NULL, '', 1, 0, 'F', '0', '0', 'gis:feature:edit', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'gis:feature:edit');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '要素导出', @three_id, 3, '', NULL, '', 1, 0, 'F', '0', '0', 'gis:feature:export', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'gis:feature:export');

-- 目录/模板/书签/出图权限
INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '目录管理', @layer_id, 6, '', NULL, '', 1, 0, 'F', '0', '0', 'gis:catalog:list', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'gis:catalog:list');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '属性模板', @layer_id, 7, '', NULL, '', 1, 0, 'F', '0', '0', 'gis:template:list', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'gis:template:list');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '书签管理', @layer_id, 8, '', NULL, '', 1, 0, 'F', '0', '0', 'gis:bookmark:list', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'gis:bookmark:list');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '出图管理', @layer_id, 9, '', NULL, '', 1, 0, 'F', '0', '0', 'gis:print:list', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'gis:print:list');

-- 给超级管理员角色（role_id=1）授予全部新增 GIS 菜单
INSERT INTO sys_role_menu (role_id, menu_id)
SELECT 1, m.menu_id FROM sys_menu m
WHERE (m.path = 'gis' OR m.parent_id = @gis_id OR m.parent_id IN (@layer_id, @task_id, @three_id))
  AND NOT EXISTS (SELECT 1 FROM sys_role_menu rm WHERE rm.role_id = 1 AND rm.menu_id = m.menu_id);
