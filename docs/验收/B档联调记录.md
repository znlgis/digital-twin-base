# B 档联调记录（ACB-01～ACB-20 实跑）

> 执行日期：2026-12-14 ｜ 环境：本机 Docker（gis-postgis / gis-mysql / gis-redis / gis-tileserv）
> 后端：ruoyi-admin.jar --emg.enabled=true --server.port=8080
> 脚本：scripts/emg-acb-check.mjs ｜ 结果：**44 项全通过**

---

## 一、环境与迁移

| 组件 | 版本/来源 | 说明 |
|---|---|---|
| PostgreSQL + PostGIS | postgis/postgis:16-3.5，5432 | 平台表在 public，业务表在 emg |
| MariaDB | mariadb:11，3306 | RuoYi 系统表 31 张 + 菜单权限 |
| Redis | redis:7-alpine，6379 | 房间序号、在线态 |
| pg_tileserv | pramsey/pg_tileserv，7800 | MVT 发布 |

迁移执行情况：

| 库 | 脚本 | 结果 |
|---|---|---|
| PostgreSQL | 平台 sql/V1_0～V1_10 | 17 张 gis_* 表已存在（此前已迁移） |
| PostgreSQL | 业务 sql/emg/E1_0～E1_4 | 新执行，16 张 emg_* 表 + 只读视图 + 种子（6 类图标分类、4 条内置动作） |
| MySQL | sql/V1_11__import_asset_menus.sql | **首次执行失败**（见 §三 缺陷 1），修复后成功 |
| MySQL | sql/V1_12__emg_menus.sql | 成功，emg 菜单 43 行 |

---

## 二、验收结果（44 项）

| 编号 | 判定 | 关键证据 |
|---|---|---|
| ACB-01a/01b | 通过 | 建房返回 FIRE202612140002；错误口令 6004 |
| ACB-02a～02d | 通过 | targetIds 邀请成功；房主与第二账号均可凭口令入房；权限可调为 PLOT |
| ACB-03 | 通过 | 成员列表 2 行，含 perm |
| ACB-05a～05d | 通过 | 增/改/移动/隐藏/显示/锁定/解锁/层级/授权均 200；留痕 21 行、9 种 opType |
| ACB-06a/06b | 通过 | 隐藏与恢复均 200；显隐只写留痕不改 visible/update_time（库内比对） |
| ACB-07a～07e | 通过 | 锁定后非房主写入 6012；版本冲突 6013 且 data.plot 带最新图形；批量层级 200 |
| ACB-08a～08d | 通过 | permScope=CUSTOM + 仅授 dept103 时，非创建者的 ry(dept105) 列表不可见；批量授权 affected=5 |
| ACB-09a/09b | 通过 | 连续三次归档得 v1/v2/v3；版本列表 3 条 |
| ACB-10a/10b | 通过 | 无条件检索 6001；组合检索命中 |
| ACB-11a | 通过 | v1 与 v3 详情可分别还原 |
| ACB-12a/12b/12c | 通过 | 发布 200；共享返回 share.shareId；撤销成功 |
| ACB-13a/13b | 通过 | 事件模板分页 200；预览对不存在模板回 6023（符合语义） |
| ACB-14a/14b | 通过 | 按 opType=CREATE 筛选只回 CREATE；回放 21 个事件、seq 升序、带 base |
| ACB-15a～15c | 通过 | 分类树 200；图标分页 200；关键词检索 200 |
| ACB-16a/16b | 通过 | 动作库含 4 条内置；绑定动作返回 bindId |
| ACB-17a/17b | 通过 | 文本模板新增 200，检索命中且 fontSize=24 / bgAlpha=60 一致 |
| ACB-18 | 通过 | 未绑卡片模板回 6114（不伪造空卡片） |
| ACB-19 | 通过 | 面积图形 新增→样式→列表可见 三步 200 |
| ACB-20 | 通过 | 图形可回读，含 versionNo 与 style |

**AC-31 关闭业务后的平台可用性（真实启动）**：

| 项 | 结果 |
|---|---|
| --emg.enabled=false 启动 | 成功，19 秒 |
| 平台 5 条主链路（health / catalog / layer / bookmark / print） | 全部 200 |
| /api/emg/** | 落到静态资源处理器（No static resource api/emg/room/page），业务控制器未注册 |
| 启动日志中 com.ruoyi.emg 初始化记录 | 无 |

> 注意：RuoYi 对未知路径返回 HTTP 200 + 业务码，所以「状态码 200」不能作为业务可用的判据，
> 必须看响应体（此处为 No static resource）。这正是历史缺陷 #17 的同型问题。

---

## 三、联调发现并修复的 6 个真实缺陷

这些缺陷**单测全部发现不了**——分别属于「运行时才解析」「容器才装配」「事务边界」三类。

### 缺陷 1：V1_11 迁移引用不存在的列

`UPDATE sys_role_menu ... SET rm.perm_scope = 1` → `ERROR 1054 Unknown column rm.perm_scope`。

`sys_role_menu` 只有 (role_id, menu_id) 两列，授权关系就是「有没有这一行」。
改为 `INSERT ... SELECT ... WHERE NOT EXISTS`。**该脚本在任何环境首次执行都会失败。**

### 缺陷 2：MyBatis 无法映射 PostgreSQL uuid

启动即失败：`IllegalStateException: No typehandler found for property plotId`。

MyBatis 没有内置 UUID 处理器，四个标绘实体全部踩中；MyBatis 遇到第一个就中止，
所以修好一个还会冒出下一个。新增 UuidTypeHandler 并在 mybatis-config.xml 集中注册。

> 处理器放在 ruoyi-gis（平台实现层）而不是 ruoyi-emg：类型处理器由 mybatis-config.xml
> **无条件实例化**，若类在业务模块里，--emg.enabled=false 时仍会加载 com.ruoyi.emg 类，
> P12-33 当场失效。

### 缺陷 3：两个构造器导致 Spring 无法实例化

`EmgRoomNoGenerator` 有两个构造器且无无参构造器 → `NoSuchMethodException: <init>()`。

Spring 在「多构造器且都没有注解」时只认无参构造器。给装配用的构造器补 @Autowired。
单测直接 new，永远看不到这个问题。

### 缺陷 4：PostgreSQL 无法推断 CONCAT 参数类型

`WHERE room_no LIKE CONCAT(#{prefix}, %)` → `could not determine data type of parameter $1`。

CONCAT 是 variadic any，PG 推断不出类型。改为 `#{prefix} || %`（与库内其余写法一致）。

### 缺陷 5：事务内切换数据源无效（最隐蔽）

业务方法带 @Transactional，事务一开就把 SLAVE（PostgreSQL）连接绑到线程；
方法体内再改「当前数据源」没有作用。日志显示「切到 MASTER」，SQL 却仍打到 PostgreSQL，
报 `relation sys_user does not exist`；更糟的是失败发生在 SLAVE 事务内会把事务置为 aborted，
**同一事务后续所有语句**都报 `current transaction is aborted`，正常业务跟着失败。

修复：新增 EmgPlatformUserReader，用 @DataSource(MASTER) + @Transactional(REQUIRES_NEW)
让平台用户查询独立成一个事务（挂起外层、重新取连接）；失败也只脏自己的事务。

### 缺陷 6：emg.enabled=false 开关根本没生效

RuoYiApplication 在 com.ruoyi 包下，@SpringBootApplication 默认扫描整个包树，
把 com.ruoyi.emg 的 Controller/Service 直接注册成 Bean，**绕过了**
EmgAutoConfiguration 上的 @ConditionalOnProperty。实测 --emg.enabled=false 启动后
/api/emg/room/page 仍返回真实房间数据。

修复：启动类加 @ComponentScan(excludeFilters = REGEX com.ruoyi.emg..*)，
并把 EmgAutoConfiguration 登记到 META-INF/spring/...AutoConfiguration.imports
（不受该排除影响），使开关成为业务组件的唯一入口。

> 这条是 AC-31 的核心：不修，所谓「关闭业务后的平台可用性」永远不成立，
> 而且因为接口能调通，人工验收很容易误判为「开关正常」。

---

## 四、回归

| 项 | 结果 |
|---|---|
| mvn -B test | 479 用例通过（spi 6 / gis 199 / emg 271 / admin 3），21 跳过为既有 GDAL 依赖 |
| ACB 脚本 | 44/44 通过（node scripts/emg-acb-check.mjs） |
| 双向启动冒烟 | emg.enabled=true 业务可用；=false 业务不可达、平台全可用 |

---

## 五、仍未覆盖（如实标注）

| 项 | 原因 |
|---|---|
| 前端 E2E（管理端/门户） | 本机 Playwright 浏览器下载不可用（版本不符且下载失败），由 GitHub Actions CI 覆盖 |
| WebSocket 多席位实时同步 | 脚本走 REST 补拉验证了 seq 与回放数据；真实 50 席位并发需压测环境 |
| 图形级 ROLE 授权 | 成员快照无角色 ID，当前按 fail-closed 处理（Javadoc 已注明），部门与用户维度已验证 |
| 三维/BIM/地形端到端 | 本机无 3dtiles / ifc2gltf / ctb-tile 转换器 |
| 性能与容量 | 需真实量级数据 |
