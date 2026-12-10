/**
 * 请求参数序列化与响应类型判断。
 *
 * 只保留门户实际用到的两个函数（原先从管理端整文件复制了 220 行工具集，
 * 其中 selectDictLabel / handleTree / parseStrEmpty / getNormalPath 门户根本不用）。
 */

/**
 * 序列化 GET 参数。
 *
 * 规则与服务端及管理端一致：对象展开成 a[b]=1，空值跳过，末尾带一个 &，
 * 由调用方统一去掉（request.js 里 url.slice(0, -1)）。
 *
 * @param {object} params 参数
 * @returns {string} 查询串
 */
export function tansParams(params) {
  let result = ''
  if (!params || typeof params !== 'object') return result
  for (const propName of Object.keys(params)) {
    const value = params[propName]
    const part = encodeURIComponent(propName) + '='
    if (value === null || value === '' || typeof value === 'undefined') continue
    if (typeof value === 'object' && !(value instanceof Date)) {
      for (const key of Object.keys(value)) {
        const sub = value[key]
        if (sub === null || sub === '' || typeof sub === 'undefined') continue
        result += encodeURIComponent(propName + '[' + key + ']') + '=' + encodeURIComponent(sub) + '&'
      }
    } else if (value instanceof Date) {
      result += part + encodeURIComponent(value.toISOString()) + '&'
    } else {
      result += part + encodeURIComponent(value) + '&'
    }
  }
  return result
}

/**
 * 判断响应是否为二进制文件（下载接口用）。
 *
 * 与后端约定：JSON 响应的 content-type 为 application/json，其余按文件处理。
 *
 * @param {*} data 响应体
 * @returns {boolean} 是否文件流
 */
export function blobValidate(data) {
  return !data || data.type !== 'application/json'
}
