-- ============================================================================
-- V1_11__import_asset_menus.sql
-- 数据上图与数据资产页面（MySQL / RuoYi 主库）
--
-- 背景：API-301~309 与 API-205~207 已实现，但管理端没有对应页面；
--       快速上图插件提示「请在宿主页数据上图上传」，而宿主页此前并不存在——
--       用户照提示操作只会看到 404。本脚本补上两个页面菜单与其按钮权限。
--
-- 幂等：按 path/perms 判断，可重复执行。
-- 执行：mysql -h <host> -u <user> -p ry-vue < sql/V1_11__import_asset_menus.sql
-- ============================================================================

-- @gis_id 必须在本脚本内重新取：变量不跨脚本/会话保留，
-- 缺了它插入的菜单 parent_id 会是 NULL，表现为管理端整站白屏。
SET @gis_id = (SELECT menu_id FROM sys_menu WHERE path = 'gis' AND menu_type = 'M' LIMIT 1);

-- ---------------------------------------------------------------- 1) 数据上图
INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '数据上图', @gis_id, 1, 'import', 'gis/import/index', 'GisImport',
       1, 0, 'C', '0', '0', 'gis:layer:add', 'upload', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE path = 'import' AND component = 'gis/import/index');

-- ---------------------------------------------------------------- 2) 数据资产
INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '数据资产', @gis_id, 5, 'asset', 'gis/asset/index', 'GisAsset',
       1, 0, 'C', '0', '0', 'gis:asset:list', 'documentation', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE path = 'asset' AND component = 'gis/asset/index');

-- ---------------------------------------------------------------- 3) 数据资产按钮权限
INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '资产查询', m.menu_id, 1, '', NULL, '', 1, 0, 'F', '0', '0', 'gis:asset:query', '#', 'admin', NOW()
FROM sys_menu m
WHERE m.path = 'asset' AND m.component = 'gis/asset/index'
  AND NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'gis:asset:query');

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, route_name,
                      is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
SELECT '资产删除', m.menu_id, 2, '', NULL, '', 1, 0, 'F', '0', '0', 'gis:asset:remove', '#', 'admin', NOW()
FROM sys_menu m
WHERE m.path = 'asset' AND m.component = 'gis/asset/index'
  AND NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'gis:asset:remove');

-- ---------------------------------------------------------------- 4) 任务日志按钮
-- 日志抽屉本身只读，复用 gis:task:query；这里不新增权限串，只确认菜单存在任务页面。
-- 若历史环境缺少任务中心页面，本脚本不负责补（V1_3 已建）。

-- ---------------------------------------------------------------- 5) 授给门户只读角色
-- 门户「地图用户」（role_key = gis_viewer）只需要能看资产列表与上图结果，不给删除。
--
-- 用 INSERT 而不是 UPDATE：sys_role_menu 只有 (role_id, menu_id) 两列，
-- 没有 permission scope 之类的字段可改——授权关系就是"有没有这一行"。
-- 第一版脚本写成 UPDATE ... SET perm_scope，在真实库上直接报
-- 1054 Unknown column 'rm.perm_scope'，属于联调阶段发现的迁移缺陷。
INSERT INTO sys_role_menu (role_id, menu_id)
SELECT r.role_id, m.menu_id
FROM sys_role r
JOIN sys_menu m ON m.perms = 'gis:asset:list'
WHERE r.role_key = 'gis_viewer'
  AND NOT EXISTS (
    SELECT 1 FROM sys_role_menu rm
    WHERE rm.role_id = r.role_id AND rm.menu_id = m.menu_id
  );
