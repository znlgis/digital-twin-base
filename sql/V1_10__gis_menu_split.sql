-- ============================================================================
-- V1_10__gis_menu_split.sql
-- 管理端与门户地图职责分离：菜单与权限调整（MySQL / RuoYi 主库）
--
-- 背景：V1_9 只处理 PostgreSQL 侧的图层排序与底图表；菜单属于 sys_menu，
--       在 RuoYi 主库（MySQL），必须单独执行。早期把菜单混进 V1_9 时
--       在 PostGIS 上执行会报 relation "sys_menu" does not exist。
--
-- 三件事：
--   1) 新增「底图管理」页面（C）+ gis:basemap:* 按钮权限（F）
--   2) 新增排序权限按钮（F）：gis:layer:sort / gis:catalog:sort
--   3) 停用「地图」与「三维图层」页面：展示归门户，管理端只做服务管理
--
-- 幂等：按 path/perms 判断，可重复执行。
-- 执行：mysql -h <host> -u <user> -p ry-vue < sql/V1_10__gis_menu_split.sql
-- ============================================================================

-- ---------------------------------------------------------------- 0) 前置
-- @gis_id 必须在本脚本内重新取：变量不跨脚本/会话保留，缺了它插入的菜单 parent_id 会是 NULL，
-- 表现为管理端启动报「getParentId() is null」整站白屏。
SET @gis_id = (SELECT menu_id FROM sys_menu WHERE path = 'gis' AND menu_type = 'M' LIMIT 1);

-- 修复历史误插（parent_id 为 NULL 的菜单会让 RuoYi 构建路由时 NPE）：
UPDATE sys_menu SET parent_id = @gis_id
WHERE parent_id IS NULL AND path = 'basemap' AND component = 'gis/basemap/index';

-- 底图管理页面（C 类型）
INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '底图管理', @gis_id, 2, 'basemap', 'gis/basemap/index', 'GisBasemap',
       1, 0, 'C', '0', '0', 'gis:basemap:list', 'picture', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE path = 'basemap' AND component = 'gis/basemap/index');

-- 底图按钮权限（F 类型）
INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '底图新增', m.menu_id, 1, '', NULL, '', 1, 0, 'F', '0', '0', 'gis:basemap:add', '#', 'admin', NOW()
FROM sys_menu m
WHERE m.path = 'basemap' AND m.component = 'gis/basemap/index'
  AND NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'gis:basemap:add');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '底图修改', m.menu_id, 2, '', NULL, '', 1, 0, 'F', '0', '0', 'gis:basemap:edit', '#', 'admin', NOW()
FROM sys_menu m
WHERE m.path = 'basemap' AND m.component = 'gis/basemap/index'
  AND NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'gis:basemap:edit');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '底图删除', m.menu_id, 3, '', NULL, '', 1, 0, 'F', '0', '0', 'gis:basemap:remove', '#', 'admin', NOW()
FROM sys_menu m
WHERE m.path = 'basemap' AND m.component = 'gis/basemap/index'
  AND NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'gis:basemap:remove');

-- 排序权限（拖拽排序是写操作，单独一个权限串便于审计）
INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '图层排序', m.menu_id, 10, '', NULL, '', 1, 0, 'F', '0', '0', 'gis:layer:sort', '#', 'admin', NOW()
FROM sys_menu m
WHERE m.path = 'layer' AND m.component = 'gis/layer/index'
  AND NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'gis:layer:sort');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '目录排序', m.menu_id, 11, '', NULL, '', 1, 0, 'F', '0', '0', 'gis:catalog:sort', '#', 'admin', NOW()
FROM sys_menu m
WHERE m.path = 'layer' AND m.component = 'gis/layer/index'
  AND NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'gis:catalog:sort');

-- ---------------------------------------------------------------- 3) 停用管理端地图页
-- 用「隐藏」而不是物理删除：菜单行保留，回滚时改回 visible='0' 即可恢复，
-- 也保留了历史上的权限串归属（gis:layer:list 仍挂在图层管理/三维图层上）。
UPDATE sys_menu SET visible = '1'
WHERE path = 'map' AND component = 'gis/map/index';

-- 三维图层页面并入图层管理：三维的可用性检查/BIM 楼层已折入图层页（按类型筛选），
-- 独立页面不再需要，隐藏入口（同样是改 visible 而非物理删除，保留回滚余地）。
UPDATE sys_menu SET visible = '1' WHERE path = 'threeD' AND component = 'gis/threeD/index';