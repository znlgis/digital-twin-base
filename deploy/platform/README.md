# deploy/platform —— 平台部署编排

> **本目录是骨架。** 现有编排文件在 `deploy/` 根（`docker-compose.yml`、`docker-compose.dev.yml`、
> `Dockerfile.app`、`nginx/`、`scripts/`），`deploy/scripts/build_offline.sh` 与 `BUILD.md` 都引用这些路径。

本次**不做物理迁移**（决策见 `docs/开发计划-未实现功能补齐.md` §7.2）：平台编排保持原位，
新增的平台侧编排文件落本目录；业务独立部署编排落 `deploy/business`。

## 现状对照

| 能力 | 当前文件 | 目标位置 |
|---|---|---|
| 平台编排（默认同进程） | `deploy/docker-compose.yml` | 留在原位 |
| 开发编排 | `deploy/docker-compose.dev.yml` | 留在原位 |
| 应用镜像 | `deploy/Dockerfile.app` | 留在原位 |
| Nginx | `deploy/nginx/` | 留在原位 |
| 离线包构建 | `deploy/scripts/build_offline.sh` | 留在原位 |

## 三种启动形态（V1.2 §3.11.1）

| 形态 | 启动参数 | 装配内容 |
|---|---|---|
| 平台单跑（默认） | `--emg.enabled=false` | 平台实现 + 契约 |
| 平台与业务同跑 | `--emg.enabled=true` | 平台实现 + 契约 + 业务实现 |
| 业务独立部署 | `--spring.profiles.active=biz` | 业务实现 + 契约 + SPI 的 HTTP 适配器 |
