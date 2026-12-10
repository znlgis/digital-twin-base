/**
 * 请求层的小块纯逻辑（从 request.js 抽出，便于单测）。
 */

/**
 * 读取令牌是否已过期（后端 401 语义）。
 *
 * @param {number} code 响应体 code
 * @returns {boolean} 是否未授权
 */
export function isUnauthorized(code) {
  return code === 401
}

/**
 * 判断重复提交。
 *
 * @param {object|null} previous 上一次请求记录
 * @param {{url:string, data:string, time:number}} current 当前请求
 * @param {number} [interval] 间隔毫秒
 * @returns {boolean} 是否判为重复
 */
export function isDuplicateSubmit(previous, current, interval = 1000) {
  if (!previous || !current) return false
  return (
    previous.url === current.url &&
    previous.data === current.data &&
    current.time - previous.time < interval
  )
}

/**
 * 生成 Authorization 头。
 *
 * @param {string|undefined} token 令牌
 * @param {boolean} [withToken] 是否需要带令牌
 * @returns {object} headers
 */
export function authHeaders(token, withToken = true) {
  if (!withToken || !token) return {}
  return { Authorization: 'Bearer ' + token }
}

/**
 * 序列化 GET 参数（数组/对象展平）。
 *
 * @param {object|null} params 参数
 * @returns {string} 查询串（不含前导 ?）
 */
export function toQueryString(params) {
  if (!params || typeof params !== 'object') return ''
  const parts = []
  for (const [key, value] of Object.entries(params)) {
    if (value === undefined || value === null || value === '') continue
    if (Array.isArray(value)) {
      for (const item of value) parts.push(encodeURIComponent(key) + '=' + encodeURIComponent(item))
    } else if (typeof value === 'object') {
      for (const [sub, subValue] of Object.entries(value)) {
        parts.push(encodeURIComponent(key + '[' + sub + ']') + '=' + encodeURIComponent(subValue))
      }
    } else {
      parts.push(encodeURIComponent(key) + '=' + encodeURIComponent(value))
    }
  }
  return parts.join('&')
}
