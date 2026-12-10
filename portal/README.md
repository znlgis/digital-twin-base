# portal · 用户门户（地图使用端）

基础数字孪生底座的**普通用户端**，与管理端（`ruoyi-ui`）物理分离，只提供地图相关的使用能力，
不含任何管理功能。

## 为什么单独一个前端

管理端是 RuoYi 的后台壳（侧边栏、菜单树、系统管理、监控、调度），它的页面与路由都服务管理员。
把「看地图、查地名、看三维」这类日常能力塞进后台壳里，带来三个问题：

1. 普通用户没有入口——菜单由后端 `sys_menu` 驱动，不给管理菜单就只能看到若依宣传页；
2. 隔离不彻底——前端隐藏菜单不等于不可访问，管理页 URL 仍然可达；
3. 无法独立发版与优化——门户首屏要与 80 多个后台页面共享同一个 bundle。

门户用静态路由（不读 `sys_menu`）从源头去掉管理入口，真正的权限边界仍在后端
`@PreAuthorize` 与图层级过滤（`selectLayerListFiltered`）。

## 页面

| 路由 | 页面 | 说明 |
|---|---|---|
| /login | 登录 | 复用 RuoYi `/login`；账号由管理员开通，无注册入口 |
| /home | 首页 | 说明本门户能做什么 + 四个功能入口 |
| /map | 地图工作台 | GeoLibre iframe（图层用其自带左侧面板）+ 自动上图 + 右下角书签 |
| /search | 空间检索 | 地名 / 模糊 / 系统数据 / 范围 / 缓冲，结果可定位 |
| /threeD | 三维浏览 | 三维图层列表、可用性检查、在地图加载 |
| /profile | 个人中心 | 账号信息 + 修改密码 |

管理功能（图层/目录 CRUD、发布、权限授权、上传、任务中心、模板管理、系统管理）**不在此包内**。

## 与地图应用的集成

- 地图仍然是 GeoLibre 3.13 派生镜像，通过 iframe 嵌入，宿主页不引入任何渲染库；
- 生产由 Nginx 的 `/geo/` 与门户**同源**，iframe 与门户共享 Cookie；
- 8 个 GeoLibre 插件的令牌读取已补 Cookie 回退（见 `geolibre-plugins/`），
  门户登录后同时把令牌写入 Cookie 与 `localStorage['Admin-Token']`（`src/utils/auth.js`），
  两条路径任一可用即可。**过渡方案**：JWT 落 localStorage 有 XSS 暴露面，二期应改为
  postMessage 下发短期令牌。

## 开发

```bash
npm install
npm run dev          # 端口 3000，/dev-api 代理到 localhost:8080
```

开发期地图 iframe 直连 `http://127.0.0.1:8081/`（GeoLibre 容器），
该源已在 `geolibre-image/deployment/dev.json` 的 `embedOrigins` 白名单内。

## 构建与部署

```bash
npm run build:prod   # 产物 dist/，base=/portal/
```

- 生产路由：`/portal/` → Nginx 静态目录 `/usr/share/nginx/portal`（宿主机 `/data/portal`）；
- 接口前缀：`/api`；地图：`/geo/`；
- 管理端继续占用根路径 `/`，两者同域不同路径，共享登录 Cookie。

## 目录

```
portal/
├── index.html              # 首屏骨架 + #app 挂载点
├── vite.config.js          # base=/portal/，vendor 分包，dev 代理
└── src/
    ├── config.js           # 接口前缀 / 地图地址 / 默认视图（不用 .env）
    ├── main.js             # Element Plus + Pinia + 路由
    ├── permission.js       # 登录态守卫（无动态路由）
    ├── router/index.js     # 静态路由
    ├── layout/index.vue    # 顶栏壳
    ├── store/modules/user.js
    ├── components/map/     # MapFrame + embedClient（来自管理端，逻辑未改）
    ├── composables/        # useLayerAutoLoad（地图就绪后自动把可见图层上图）
├── components/gis/     # BookmarkPanel（右下角书签抽屉）
    ├── api/                # login / gis/*（复用既有接口路径）
    ├── views/              # login home map search threeD profile error
    └── styles/index.scss
```

## 已知限制

- **图层勾选上图依赖服务的发布坐标系**：后端 `/gis/layer/{id}/services` 返回 pg_tileserv 的 MVT 模板，
  地图按 3857 请求；若图层仅按 4490 入库（如本地 `lyr_import_test_poi_*`），tileserv 返回空瓦片，
  GeoLibre 报 `HTTP 404`。门户会保留勾选并提示"图层已加入地图，但当前视图没有该图层的数据"，
  真正的失败原因是发布链路缺 4490→3857 物化，见 `docs/design/门户拆分方案.md` 第 9.2 节。
- **地图首连需要等 GeoLibre 冷启动**：本地容器实测 15–25 秒（Cesium 资源 + 8 个插件 + 首屏渲染），
  `MapFrame` 先等 iframe `load` 再握手，连接超时 30 秒；超时显示"连接失败 + 重试"面板。
- **GeoLibre 是 `base=/` 构建**：iframe 内的 `/assets/*`、`/plugins/*`、`/deployment.json` 等是绝对根路径，
  生产 Nginx 需要把它们回源到地图容器（`deploy/nginx/conf.d/routes.conf` 已加）；
  根治方案是 `GEOLIBRE_APP_BASE=/geo/` 重建镜像，见方案文档 9.1。
- **JWT 双写 localStorage** 是过渡方案，存在 XSS 暴露面；二期应改为 postMessage 下发短期票据。
- 检索结果定位按 bbox / 经纬度写入 `sessionStorage`，由地图页消费；若结果行既无 bbox 也无坐标，
  只能给出"该结果没有坐标信息"的提示。
- 首屏 JS 中 Element Plus 占大头（gzip 约 300KB），内网场景可接受，后续可改按需引入。
