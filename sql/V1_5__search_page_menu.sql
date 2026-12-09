-- 检索工作台菜单（WBS-P402）
SET @gis_id = (SELECT menu_id FROM sys_menu WHERE path = 'gis' AND menu_type = 'M' LIMIT 1);

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '空间检索', @gis_id, 5, 'search', 'gis/search/index', 'GisSearch',
       1, 0, 'C', '0', '0', 'gis:search:fuzzy', 'search', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE path = 'search' AND component = 'gis/search/index');

INSERT INTO sys_role_menu (role_id, menu_id)
SELECT 1, m.menu_id FROM sys_menu m
WHERE m.path = 'search' AND m.component = 'gis/search/index'
  AND NOT EXISTS (SELECT 1 FROM sys_role_menu rm WHERE rm.role_id = 1 AND rm.menu_id = m.menu_id);
