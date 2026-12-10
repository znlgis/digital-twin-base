-- ============================================================================
-- V1_8__portal_menu_buttons.sql
-- 门户书签/出图按钮权限补齐，并重新执行门户授权
--
-- 背景：V1_7 给「地图用户」角色授的是权限串白名单，其中 5 条在 sys_menu 中没有
--   对应按钮行。RuoYi 的角色权限来自 sys_menu.perms 经 sys_role_menu 汇总，
--   没有菜单行就授不出去，门户的书签保存/删除与出图导出会返回 403：
--     gis:bookmark:query / gis:bookmark:add / gis:bookmark:edit / gis:bookmark:remove
--     gis:print:export
--
-- 本脚本做两件事：
--   1) 按 V1_3 的写法补 5 条 F 型按钮，挂在「图层管理」C 型菜单下（不新增页面行）；
--   2) 末尾用与 V1_7 同一份白名单、同一写法，把授权重新算一遍，补上这 5 条。
--
-- 为什么另立 V1_8 而不是改 V1_7：V1_7 已归档，按 Flyway 校验和约束不回头改；
--   拆开后 V1_7 单独执行也不报错（只是少 5 条授权）。按文件名顺序执行时
--   V1_7 先、V1_8 后，V1_8 末尾的补授把缺口封上，重跑任一个都安全。
--
-- 幂等：按钮按 perms 判存在；授权按 (role_id, menu_id) 判存在。可重复执行。
-- 库：MariaDB（RuoYi 控制面 ry-vue）。不涉及 PostGIS 侧。
-- ============================================================================

SET @layer_menu_id = (SELECT menu_id FROM sys_menu WHERE path = 'layer' AND component = 'gis/layer/index' LIMIT 1);

-- order_num 从 30 起：V1_3 已占 1-9（图层/任务/资产/要素/目录/模板/书签/出图），
-- V1_4 已占 20-28（检索类），30 之后空着，不会打乱既有排序。
INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '书签查询', @layer_menu_id, 30, '', NULL, '', 1, 0, 'F', '0', '0', 'gis:bookmark:query', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'gis:bookmark:query');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '书签新增', @layer_menu_id, 31, '', NULL, '', 1, 0, 'F', '0', '0', 'gis:bookmark:add', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'gis:bookmark:add');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '书签修改', @layer_menu_id, 32, '', NULL, '', 1, 0, 'F', '0', '0', 'gis:bookmark:edit', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'gis:bookmark:edit');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '书签删除', @layer_menu_id, 33, '', NULL, '', 1, 0, 'F', '0', '0', 'gis:bookmark:remove', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'gis:bookmark:remove');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '出图导出', @layer_menu_id, 34, '', NULL, '', 1, 0, 'F', '0', '0', 'gis:print:export', '#', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'gis:print:export');

-- ---------------------------------------------------------------- 重新授门户白名单
-- 与 V1_7 第二节完全一致：白名单相同、FIND_IN_SET 精确匹配、按 (role_id, menu_id) 幂等。
-- 超级管理员不需要登记按钮行：role_key='admin' 走 *:*:* 通配。
SET @viewer_role_id = (SELECT role_id FROM sys_role WHERE role_key = 'gis_viewer' LIMIT 1);

SET @portal_perms = CONCAT(
    'gis:catalog:list,gis:layer:list,gis:layer:query,',
    'gis:search:place,gis:search:business,gis:search:fuzzy,gis:search:region,',
    'gis:search:within,gis:search:overlay,gis:search:buffer,gis:search:export,',
    'gis:bookmark:list,gis:bookmark:query,gis:bookmark:add,gis:bookmark:edit,gis:bookmark:remove,',
    'gis:print:list,gis:print:export,gis:template:list,',
    'gis:feature:query'
);

INSERT INTO sys_role_menu (role_id, menu_id)
SELECT @viewer_role_id, m.menu_id
FROM sys_menu m
WHERE @viewer_role_id IS NOT NULL
  AND FIND_IN_SET(m.perms, @portal_perms) > 0
  AND NOT EXISTS (SELECT 1 FROM sys_role_menu rm
                  WHERE rm.role_id = @viewer_role_id AND rm.menu_id = m.menu_id);

-- ---------------------------------------------------------------- 校验（手工执行）
-- 期望：5 行按钮 + 白名单内所有已登记权限；以下查询应返回空集
--   SELECT p.perm FROM (
--       SELECT 'gis:bookmark:query' AS perm UNION ALL SELECT 'gis:bookmark:add'
--       UNION ALL SELECT 'gis:bookmark:edit' UNION ALL SELECT 'gis:bookmark:remove'
--       UNION ALL SELECT 'gis:print:export') p
--   WHERE NOT EXISTS (SELECT 1 FROM sys_menu m WHERE m.perms = p.perm);
--
-- 期望：gis_viewer 的授权覆盖白名单 20 条（去重权限串）
--   SELECT COUNT(DISTINCT m.perms) FROM sys_role_menu rm
--     JOIN sys_role r ON r.role_id = rm.role_id AND r.role_key = 'gis_viewer'
--     JOIN sys_menu m ON m.menu_id = rm.menu_id;
