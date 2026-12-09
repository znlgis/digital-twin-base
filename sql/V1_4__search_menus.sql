-- 检索权限（WBS-P401，对齐 §6.4 权限串）
SET @layer_id = (SELECT menu_id FROM sys_menu WHERE path = 'layer' AND component = 'gis/layer/index' LIMIT 1);

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '地名检索', @layer_id, 20, '', NULL, '', 1, 0, 'F', '0', '0', 'gis:search:place', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'gis:search:place');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '数据检索', @layer_id, 21, '', NULL, '', 1, 0, 'F', '0', '0', 'gis:search:business', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'gis:search:business');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '模糊检索', @layer_id, 22, '', NULL, '', 1, 0, 'F', '0', '0', 'gis:search:fuzzy', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'gis:search:fuzzy');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '区划统计', @layer_id, 23, '', NULL, '', 1, 0, 'F', '0', '0', 'gis:search:region', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'gis:search:region');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '范围检索', @layer_id, 24, '', NULL, '', 1, 0, 'F', '0', '0', 'gis:search:within', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'gis:search:within');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '叠加检索', @layer_id, 25, '', NULL, '', 1, 0, 'F', '0', '0', 'gis:search:overlay', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'gis:search:overlay');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '缓冲检索', @layer_id, 26, '', NULL, '', 1, 0, 'F', '0', '0', 'gis:search:buffer', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'gis:search:buffer');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '检索导出', @layer_id, 27, '', NULL, '', 1, 0, 'F', '0', '0', 'gis:search:export', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'gis:search:export');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '检索转图层', @layer_id, 28, '', NULL, '', 1, 0, 'F', '0', '0', 'gis:search:toLayer', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'gis:search:toLayer');

INSERT INTO sys_role_menu (role_id, menu_id)
SELECT 1, m.menu_id FROM sys_menu m
WHERE m.perms LIKE 'gis:search:%'
  AND NOT EXISTS (SELECT 1 FROM sys_role_menu rm WHERE rm.role_id = 1 AND rm.menu_id = m.menu_id);
