/**
 * 管理端 E2E 公共常量。
 *
 * 端口取 4176：避开门户 E2E 的 4175、vite preview 默认 4173、管理端部署的 80/8080，
 * 以及 GeoLibre 容器的 8081 —— 两个 E2E 套件能在同一台机器上并行跑。
 */

/** preview 服务端口 */
export const ADMIN_PORT = 4176

/** preview 服务源 */
export const ADMIN_ORIGIN = 'http://127.0.0.1:' + ADMIN_PORT

/** 令牌键名，与 RuoYi src/utils/auth.js 的 TokenKey 一致 */
export const TOKEN_KEY = 'Admin-Token'

/** 桩令牌：不参与真实鉴权，只用于让路由守卫放行 */
export const TOKEN_VALUE = 'e2e-admin-token-0000-1111'
