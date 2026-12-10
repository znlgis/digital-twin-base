import Cookies from 'js-cookie'

/**
 * 令牌读写。
 *
 * 与 ruoyi-ui 的差异（重要）：门户把令牌同时写 Cookie 与 localStorage。
 *
 *   - Cookie 是 RuoYi 后端与宿主 axios 的约定位置，由 js-cookie 读写；
 *   - localStorage 的 Admin-Token 是 GeoLibre iframe 内 8 个外部插件的约定读取位置。
 *     门户与地图同源部署，iframe 能读到同一份 localStorage；只写 Cookie 的话，
 *     未做 Cookie 回退的插件（3d-tools / feature-panel / print-helper / scene-link / symbols）
 *     在 iframe 内调用 /api 会 401。
 *
 * 安全取舍：JWT 落 localStorage 会增加 XSS 暴露面，这是为了兼容既有插件的过渡方案；
 * 二期应改为宿主通过 postMessage 向插件下发短期令牌，届时删除此处双写。
 */
const TokenKey = 'Admin-Token'

/**
 * 读取令牌（Cookie 优先，localStorage 兜底）。
 *
 * @returns {string|undefined} 令牌
 */
export function getToken() {
  return Cookies.get(TokenKey) || window.localStorage.getItem(TokenKey) || undefined
}

/**
 * 写入令牌（Cookie + localStorage 双写）。
 *
 * @param {string} token 令牌
 * @returns {string} 令牌
 */
export function setToken(token) {
  Cookies.set(TokenKey, token)
  try {
    window.localStorage.setItem(TokenKey, token)
  } catch (e) {
    // 隐私模式或存储配额受限时 localStorage 不可用，Cookie 仍可工作
  }
  return token
}

/**
 * 清除令牌（两处同时清除）。
 *
 * @returns {string} 空串
 */
export function removeToken() {
  Cookies.remove(TokenKey)
  try {
    window.localStorage.removeItem(TokenKey)
  } catch (e) {
    // 同上，忽略
  }
  return ''
}
