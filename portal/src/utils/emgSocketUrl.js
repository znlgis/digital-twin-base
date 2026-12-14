/**
 * 实时通道地址拼装（纯函数，便于单测）。
 *
 * <h3>为什么由前端拼而不是直接用 E105 返回的 wsUrl</h3>
 * <p>E105 返回的是同源相对路径 {@code /ws/emg/room/{roomNo}}（服务端刻意不写死域名与端口）。
 * 浏览器建立 WebSocket 必须给绝对地址，且握手参数（token / clientId / lastSeq）只能放查询串
 * ——WebSocket 构造函数不接受自定义请求头，令牌没法走 Authorization。</p>
 *
 * <h3>开发期为什么直连 8080</h3>
 * <p>portal 的 Vite 代理只配了 /dev-api 与 /geo，且 /dev-api 没有开 ws:true，
 * 升级请求走不过去；如果在这里硬拼 /dev-api，开发环境会表现为「一直连接中」。
 * 生产环境门户与后端同源（Nginx 反代 /ws/emg），按当前页面 origin 拼即可。</p>
 */

/** 开发期后端地址（与 vite.config.js 的 proxy target 保持一致） */
const DEV_API_ORIGIN = 'http://127.0.0.1:8080'

/**
 * 拼装 WebSocket 地址。
 *
 * @param {string} rawPath E105 返回的 wsUrl（相对路径或绝对 ws/wss 地址）
 * @param {object} options
 * @param {string} [options.token] 平台令牌
 * @param {string} [options.clientId] 席位标识
 * @param {number} [options.lastSeq] 客户端进度（缺省 0）
 * @param {boolean} [options.dev] 是否开发模式
 * @param {string} [options.origin] 页面源（缺省取 window.location.origin）
 * @returns {string} 绝对 ws/wss 地址
 */
export function buildWsUrl(rawPath, options = {}) {
  const path = String(rawPath || '').trim()
  if (!path) return ''
  const dev = options.dev != null
    ? !!options.dev
    : typeof import.meta !== 'undefined' && !!import.meta.env?.DEV
  const pageOrigin = options.origin
    || (typeof window !== 'undefined' ? window.location.origin : 'http://127.0.0.1')

  let base
  if (/^wss?:\/\//i.test(path)) {
    base = path
  } else if (/^https?:\/\//i.test(path)) {
    base = path.replace(/^http/i, 'ws')
  } else {
    const origin = dev ? DEV_API_ORIGIN : pageOrigin
    const wsOrigin = origin.replace(/^http/i, 'ws').replace(/\/+$/, '')
    base = wsOrigin + (path.startsWith('/') ? path : '/' + path)
  }

  const params = []
  if (options.token) params.push('token=' + encodeURIComponent(options.token))
  if (options.clientId) params.push('clientId=' + encodeURIComponent(options.clientId))
  params.push('lastSeq=' + (Number(options.lastSeq) || 0))
  const query = params.join('&')
  return base + (base.includes('?') ? '&' : '?') + query
}
