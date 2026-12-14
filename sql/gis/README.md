# sql/gis —— 平台迁移（public schema）

> **本目录是骨架，不是迁移脚本的实际位置。**

## 为什么是空的

现有迁移脚本在 `sql/` 下平铺（`V1_0__init_schema.sql` … `V1_10__gis_menu_split.sql`），已部署环境按
`psql -f sql/V1_x__*.sql` 执行，且 `deploy/scripts/build_offline.sh`、`BUILD.md`、
`scripts/authz-live-audit.mjs` 都引用平铺路径。

**本次不做物理迁移**（决策见 `docs/开发计划-未实现功能补齐.md` §7.2）：把文件挪进本目录需要同步改
4 处构建/部署脚本引用，回归面大于收益。目录先建好，新增平台迁移脚本一律落这里，
存量脚本待下一轮统一搬迁时再动。

## 归属规则（`scripts/check-sql-ownership.mjs` 自动校验）

| 项 | 平台（本目录） | 业务（`sql/emg`） |
|---|---|---|
| schema | `public` | `emg` |
| 表 / 视图前缀 | `gis_` / `lyr_` / `v_gis_` | `emg_` / `v_emg_` |
| 迁移历史表 | `flyway_schema_history` | `emg_schema_history` |
| 命名 | `V1_x描述.sql` | `E1_x描述.sql` |

CI 的「迁移脚本归属」job 会在越界时直接失败（V1.2 §12.11 用例 P12-34）。
