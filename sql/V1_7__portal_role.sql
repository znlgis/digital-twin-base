-- ============================================================================
-- V1_7__portal_role.sql
-- 门户只读角色「地图用户」（gis_viewer）与权限授予
--
-- 背景：管理端与用户门户拆分为两个前端（决策记录见 docs/design/门户拆分方案.md）。
--   门户部署在 /portal/，与管理端共用 RuoYi 的 sys_user、JWT 与 /gis/** 接口，
--   差别只在角色：门户用户只做「看地图、查数据」，不应持有任何管理动作。
--
--   现网角色只有 admin（全权）与 common（零 GIS 权限——V1_3/V1_4 只给 role_id=1
--   授过菜单）。门户用户配 common 连图层目录都读不出来，配 admin 等于把管理端送出去，
--   所以需要第三个角色，用权限串白名单把可用动作钉死。
--
-- 本脚本只做两件事：
--   1) 新增 sys_role 一行（role_key = gis_viewer）；
--   2) 按权限串白名单建立 sys_role_menu 关联。
--   不新增、不修改 sys_menu 记录：门户复用管理端已登记的按钮权限，
--   菜单树保持单一来源，避免两套权限登记长期漂移。
--
-- 幂等：角色按 role_key 判存在；关联按 (role_id, menu_id) 判存在。可重复执行。
-- 若角色曾被软删除（del_flag='2'），先把 del_flag 改回 '0' 再执行，否则不会重新建角色。
-- 库：MariaDB（RuoYi 控制面 ry-vue）。不涉及 PostGIS 侧。
-- ============================================================================

-- ---------------------------------------------------------------- 一、角色
-- data_scope='1'（全部数据权限）是有意为之：门户不按部门切数据。
--   图层可见性由 gis_layer_permission 与 gis_layer.is_public 在服务端判定，
--   走 data_scope 会让同一份目录出现「A 部门看得到、B 部门看不到」的分裂。
-- menu_check_strictly / dept_check_strictly 保持 RuoYi 默认值 1。
INSERT INTO sys_role (role_name, role_key, role_sort, data_scope, menu_check_strictly,
                      dept_check_strictly, status, del_flag, create_by, create_time, remark)
SELECT '地图用户', 'gis_viewer', 3, '1', 1, 1, '0', '0', 'admin', NOW(),
       '门户只读用户，无任何管理权限'
WHERE NOT EXISTS (SELECT 1 FROM sys_role WHERE role_key = 'gis_viewer');

SET @viewer_role_id = (SELECT role_id FROM sys_role WHERE role_key = 'gis_viewer' LIMIT 1);

-- ---------------------------------------------------------------- 二、授权
-- 白名单按「使用类」动作组织：读目录 / 读图层 / 五类检索 / 书签 / 出图记录 / 三维要素查询。
-- 用 FIND_IN_SET 与 sys_menu.perms 精确相等匹配，不用 LIKE 前缀——
-- 'gis:layer:%' 会把 gis:layer:add/edit/remove/publish 一起放进来。
-- 只建 sys_role_menu：菜单行由 V1_3 / V1_4 / V1_5 登记，本脚本一条 sys_menu 也不写。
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

-- 连带说明：gis:layer:list 目前只登记在「图层管理 / 三维图层 / 地图」三个 C 型页面上，
--   而菜单行同时决定页面入口，所以本角色会连带拥有这几个只读页面。
--   门户账号应只在 /portal/ 登录；若登录管理端，会看到上述页面但没有写按钮，
--   写操作仍被 @PreAuthorize 拦下（403）。要彻底隔离需拆出「只有按钮、无页面」的
--   菜单分组，属二期事项，不在本脚本内改菜单树。

-- ---------------------------------------------------------------- 三、明确不授
-- 以下权限串刻意不在白名单内，补进任何一条都会让门户变成管理端：
--   gis:layer:add / gis:layer:edit / gis:layer:remove / gis:layer:publish  图层增删改与发布
--   gis:catalog:add / gis:catalog:edit / gis:catalog:remove               目录增删改
--   gis:asset:upload                                                      资产上传
--   gis:task:add / gis:task:query / gis:task:list / gis:task:cancel / gis:task:retry
--                                                                         任务中心全部动作
--   gis:feature:edit / gis:feature:export                                 要素编辑与导出
--   gis:print:add / gis:print:edit / gis:print:remove                     出图模板管理
--   gis:search:toLayer                                                    检索结果落成新图层，本质是写
--   gis:layer:edit 同时控制图层权限授权（GisLayerPermissionController），故也不能授——
--   否则门户用户可以把图层授给自己或他人，只读边界就地失效。

-- ---------------------------------------------------------------- 四、已知缺口（授权当前少 5 条）
-- 白名单里以下 5 个权限串目前**在 sys_menu 没有对应按钮行**（V1_3 只登记了
-- gis:bookmark:list 与 gis:print:list），而 RuoYi 的角色权限来自 sys_menu.perms，
-- 所以本脚本无法把它们授出去：
--   gis:bookmark:query / gis:bookmark:add / gis:bookmark:edit / gis:bookmark:remove
--   gis:print:export
-- 后果：门户的书签保存、删除与出图导出会返回 403。
-- 处理方式二选一（都需另立迁移或改门户，不在本脚本内新增菜单行）：
--   a) 新增迁移补这 5 个 F 型按钮行（建议挂「图层管理」下），再重跑本脚本即可授出；
--   b) 门户侧把书签降为只读、出图导出仅管理端可用。
-- 自检（手工执行，列出尚缺按钮行的权限串）：
--   SELECT p.perm FROM (
--       SELECT 'gis:bookmark:query' AS perm UNION ALL SELECT 'gis:bookmark:add'
--       UNION ALL SELECT 'gis:bookmark:edit' UNION ALL SELECT 'gis:bookmark:remove'
--       UNION ALL SELECT 'gis:print:export') p
--   WHERE NOT EXISTS (SELECT 1 FROM sys_menu m WHERE m.perms = p.perm);

-- ---------------------------------------------------------------- 五、账号开通（运维说明）
-- 门户用户由管理员在「系统管理 → 用户管理」创建并分配「地图用户」角色；
-- 不要授予超级管理员角色，也不要同时分配 admin——否则管理端权限对该账号全部开放。
-- 核对某账号实际拿到的权限串（手工执行）：
--   SELECT u.user_name, GROUP_CONCAT(m.perms) AS perms
--     FROM sys_user u
--     JOIN sys_user_role ur ON ur.user_id = u.user_id
--     JOIN sys_role r       ON r.role_id = ur.role_id AND r.role_key = 'gis_viewer'
--     JOIN sys_role_menu rm ON rm.role_id = r.role_id
--     JOIN sys_menu m       ON m.menu_id = rm.menu_id
--    WHERE u.user_name = '<账号>'
--    GROUP BY u.user_name;
