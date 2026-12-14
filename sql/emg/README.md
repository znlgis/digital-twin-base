# sql/emg —— 业务迁移（emg schema）

> 本目录承载应急协同标绘推演业务系统（`ruoyi-emg`）的迁移脚本。

## 命名与约定

| 项 | 值 |
|---|---|
| schema | `emg`（与平台 `public` 同实例、不同 schema） |
| 表 / 视图前缀 | `emg_` / `v_emg_` |
| 文件命名 | `E1_x描述.sql` |
| 迁移历史表 | `emg_schema_history`（与平台 `flyway_schema_history` 互不影响） |
| 跨 schema 外键 | **禁止**（业务只存平台对象 ID，如 layer_id / asset_id / bookmark_id） |

## 脚本清单

| 文件 | 内容 | 阶段 |
|---|---|---|
| `E1_0__init_schema.sql` | 建 `emg` schema、账号授权、只读视图 | B0 |
| `E1_1__session_domain.sql` | 会话域：`emg_room`、`emg_room_member`、`emg_room_invite` | B0 |
| `E1_2__plot_domain.sql` | 标绘域：`emg_plot`、`emg_plot_perm`、`emg_plot_log`、`emg_plot_action` | B0 |
| `E1_3__library_domain.sql` | 库域：图标、动作、文本/卡片模板、事件模板 | B2 |
| `E1_4__scheme_domain.sql` | 方案域：`emg_scheme`、`emg_scheme_version`、`emg_scheme_share` | B3 |

## 硬约束（V1.2 §5.11）

- 业务账号 `emg` 对 `public` 只有 `SELECT`，写操作在数据库层就被拒绝；
- 业务表不建跨 schema 外键，平台 DDL 变更不被业务锁死；
- 每条 DDL 必须带 `COMMENT ON`（评审硬要求）；
- 脚本幂等：`CREATE ... IF NOT EXISTS` / `ON CONFLICT`，重复执行不报错。

归属由 `scripts/check-sql-ownership.mjs` 自动校验：本目录出现 `gis_` 表即 CI 失败。
