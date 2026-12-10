/**
 * 门户运行期配置。
 *
 * 为什么不用 .env：
 *   1. 门户只有一个构建产物、一种部署形态（Nginx /portal/），环境差异只有
 *      「开发直连 / 生产同源」两类，用 import.meta.env.DEV 足够；
 *   2. .env 文件在离线交付与安全扫描中都是额外的敏感面，少一个是一个。
 */

/**
 * 后端接口前缀。
 * 开发期走 Vite 代理（/dev-api 剥前缀转发到 8080），生产由 Nginx 的 /api/ 反代。
 */
export const API_BASE = import.meta.env.DEV ? '/dev-api' : '/api'

/**
 * 地图 iframe 地址。
 *
 * 开发期直连 GeoLibre 容器（127.0.0.1:8081），生产走同源反代 /geo/。
 *
 * 【开发期为什么不能改成 /geo/ 代理】实测过：GeoLibre 构建产物的资源是绝对根路径
 * （/assets/main-*.js、/favicon.ico），Vite 代理如果剥掉 /geo 前缀，这些资源全部 404，
 * iframe 起不来；如果不剥前缀，GeoLibre 又不认 /geo/assets 路径。
 * 因此开发期保持直连。跨源时 embed 握手会失败（GeoLibre 3.13 的 postMessage
 * targetOrigin 在跨源场景下算错），属上游行为，门户侧不做规避——
 * **同源是部署约束，验证必须走生产同源路径（Nginx /portal/ + /geo/）**。
 */
/**
 * 传给 GeoLibre 的启动参数。
 *
 * layerPanel=false：门户自己渲染图层树（二三维一体化），隐藏 GeoLibre 自带图层面板，
 * 避免两棵树打架；stylePanel 保留，用户仍可调色。
 */
const MAP_QUERY = '?layerPanel=false&stylePanel=true'

export const MAP_SRC = (import.meta.env.DEV ? 'http://127.0.0.1:8081/' : '/geo/') + MAP_QUERY

/**
 * 地图 iframe 的源，供 @geolibre/embed 校验消息来源。
 * 开发期是 GeoLibre 容器地址；生产与门户同源，直接取当前源。
 */
export const MAP_ORIGIN = import.meta.env.DEV ? 'http://127.0.0.1:8081' : window.location.origin

/** 应用名称（顶栏、登录页、浏览器标题共用） */
export const APP_TITLE = '数字孪生底座'

/** 门户名称 */
export const PORTAL_TITLE = '空间数据服务门户'

/** 图层树里底图节点的名称（底图由 GeoLibre 的 setBasemap 承载，不在图层栈中） */
export const MAP_BASEMAP_LABEL = '底图'

/** 默认地图视图：佛山市域范围（与详细设计 §7.3 的默认视图一致） */
export const DEFAULT_VIEW = { center: [113.12, 23.02], zoom: 10 }