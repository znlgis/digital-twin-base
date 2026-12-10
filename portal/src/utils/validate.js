/**
 * 门户用到的校验/匹配函数（只保留实际使用项，避免整文件复制）。
 */

/**
 * 判断值是否为空。
 *
 * @param {*} value 值
 * @returns {boolean} 是否为空
 */
export function isEmpty(value) {
  return value === null || value === undefined || value === '' || value === 'undefined'
}

/**
 * 通配符路径匹配（* 匹配单段，** 匹配多段）。
 *
 * @param {string} pattern 模式
 * @param {string} path 路径
 * @returns {boolean} 是否匹配
 */
export function isPathMatch(pattern, path) {
  const regex = pattern
    .replace(/([.+^$()|[\]\\])/g, '\\$1')
    .replace(/\*\*/g, '__DOUBLE_STAR__')
    .replace(/\*/g, '[^/]*')
    .replace(/__DOUBLE_STAR__/g, '.*')
    .replace(/\?/g, '[^/]')
  return new RegExp('^' + regex + '$').test(path)
}
