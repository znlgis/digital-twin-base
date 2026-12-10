# 第三方代码改动记账（PATCHES）

`ruoyi/` 与 `ruoyi-ui/` 为 **vendored（内嵌）** 官方代码，原则是**以新增文件为主、修改上游文件最少**。对上游文件的每一处修改都必须在本表登记，便于升级时重新施加与回归。

未登记的改动视为违规，评审阶段直接退回。

---

## 记账规则

- 每条改动一行，字段：ID / 文件 / 改动摘要 / 原因 / 提交号 / 升级影响。
- ID 格式：`PATCH-{三位序号}`，一经分配不复用。
- 只登记对上游已有文件的**修改与删除**；新增文件（如 `ruoyi-gis/` 模块、`src/api/gis/`）不属补丁，无需登记。
- 升级上游版本时，逐条重放本表补丁并跑回归；无法重放的标记 `DROPPED` 并说明替代方案。

---

## 改动清单

| ID | 文件 | 改动摘要 | 原因 | 提交号 | 升级影响 |
|---|---|---|---|---|---|
| PATCH-001 | `ruoyi/pom.xml` | `dependencyManagement` 与 `<modules>` 增加 `ruoyi-gis` | 业务模块纳入聚合构建与版本管理 | bc4f606 | 低：上游若新增模块，合并即可 |
| PATCH-002 | `ruoyi/ruoyi-admin/pom.xml` | 增加 `ruoyi-gis` 依赖 | 启动模块需聚合 GIS 业务 | bc4f606 | 低 |
| PATCH-003 | `ruoyi-ui/vite.config.js` | 增加 `/geo` 开发代理（转发到 GeoLibre） | 本地开发打通 iframe | bc4f606 | 中：上游若重构代理配置需重放 |

> 状态说明：本表在 P0 阶段随骨架搭建逐步填充；标记 `—` 的提交号在对应提交后补录。

---

## 新增内容（无需登记，仅备忘）

| 位置 | 内容 |
|---|---|
| `ruoyi/ruoyi-gis/` | GIS 业务与空间管道模块（全新） |
| `ruoyi-ui/src/api/gis/`、`src/components/map/`、`src/views/gis/` | 前端 GIS 目录（全新） |
| `geolibre-plugins/`、`geolibre-image/`、`deploy/`、`sql/` | 插件、派生镜像、部署、迁移脚本（全新） |
| `portal/` | 用户门户前端（独立构建，部署 `/portal/`；复用 `@geolibre/embed` 与 `@/api/gis`，不从 ruoyi-ui 引用代码） |
| `sql/V1_7__portal_role.sql`、`sql/V1_8__portal_menu_buttons.sql` | 门户只读角色「地图用户」与书签/出图按钮权限（新增迁移） |
