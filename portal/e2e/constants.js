/**
 * E2E 公共常量。
 *
 * 端口取 4175：避开门户 dev 的 3000、vite preview 默认的 4173、管理端部署的 80/8080，
 * 以及本地 GeoLibre 容器的 8081（e2e 不连它，但端口撞上会让排障多绕一圈）。
 */

/** preview 服务端口 */
export const PORTAL_PORT = 4175

/** preview 服务源。iframe 与门户同源，postMessage 的 targetOrigin 也取它 */
export const PORTAL_ORIGIN = `http://127.0.0.1:${PORTAL_PORT}`

/** 门户固定前缀：vite base 与 router history 保持一致 */
export const PORTAL_BASE = '/portal/'

/** 令牌键名，与 src/utils/auth.js 的 TokenKey 一致 */
export const TOKEN_KEY = 'Admin-Token'

/** 桩令牌：不参与任何真实鉴权，只用于断言 Cookie 与 localStorage 两处都写入了 */
export const TOKEN_VALUE = 'e2e-token-0000-1111-2222'
