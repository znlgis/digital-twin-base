/**
 * 检索结果处理（纯函数）。
 *
 * 后端五类检索返回结构不一致：地名/系统数据/范围/缓冲是 { total, items }，
 * 模糊检索是分组结构 { layers, features, assets }。门户把差异收敛在这里，
 * 页面只消费统一的行结构。
 */

/** 超限错误码：后端命中超过上限时返回，且不返回部分结果（§9.5 代码 6-11） */
export const SEARCH_OVERFLOW_CODE = 2017

/**
 * 把模糊检索的分组结果拍平成行。
 *
 * @param {object} data 后端 data
 * @returns {Array} 行
 */
export function flattenFuzzyGroups(data) {
  const groups = data || {}
  const rows = []
  for (const key of ['layers', 'features', 'assets']) {
    for (const item of groups[key] || []) {
      rows.push({ ...item, query_type: key })
    }
  }
  return rows
}

/**
 * 从结果行取坐标（各接口字段不统一，按可能字段依次尝试）。
 *
 * @param {object} row 结果行
 * @returns {{lon:number, lat:number}|null} 坐标
 */
export function rowLonLat(row) {
  if (!row) return null
  const lon = row.lon ?? row.lng ?? row.x ?? row.min_x ?? row.minX
  const lat = row.lat ?? row.y ?? row.min_y ?? row.minY
  if (lon == null || lat == null) return null
  const lonNum = Number(lon)
  const latNum = Number(lat)
  if (!Number.isFinite(lonNum) || !Number.isFinite(latNum)) return null
  return { lon: lonNum, lat: latNum }
}

/**
 * 从结果行取外接矩形。
 *
 * @param {object} row 结果行
 * @returns {number[]|null} [minX, minY, maxX, maxY]
 */
export function rowBbox(row) {
  if (!row) return null
  const minX = row.min_x ?? row.minX
  const minY = row.min_y ?? row.minY
  const maxX = row.max_x ?? row.maxX
  const maxY = row.max_y ?? row.maxY
  if (minX == null || minY == null || maxX == null || maxY == null) return null
  const box = [Number(minX), Number(minY), Number(maxX), Number(maxY)]
  return box.every(Number.isFinite) ? box : null
}

/**
 * 计算若干行的并集 bbox。
 *
 * @param {Array} rows 结果行
 * @returns {number[]|null} 并集 bbox
 */
export function unionBbox(rows) {
  let minX = Infinity
  let minY = Infinity
  let maxX = -Infinity
  let maxY = -Infinity
  let hit = false
  for (const row of rows || []) {
    const box = rowBbox(row)
    if (!box) continue
    hit = true
    minX = Math.min(minX, box[0])
    minY = Math.min(minY, box[1])
    maxX = Math.max(maxX, box[2])
    maxY = Math.max(maxY, box[3])
  }
  return hit ? [minX, minY, maxX, maxY] : null
}

/**
 * 识别检索错误：超限要如实提示，其它错误交给调用方。
 *
 * @param {object} error 请求异常
 * @returns {{overflow: boolean, code: number, message: string}} 分类结果
 */
export function classifySearchError(error) {
  const code = error?.response?.data?.code ?? error?.code
  const message = error?.response?.data?.msg || error?.message || ''
  return {
    overflow: code === SEARCH_OVERFLOW_CODE,
    code: typeof code === 'number' ? code : 0,
    message
  }
}

/**
 * 结果列定义：按首行字段动态生成，并做字段名中文化。
 *
 * @param {Array} rows 结果行
 * @returns {Array} 列定义
 */
export function buildColumns(rows) {
  const first = (rows || [])[0]
  if (!first) return []
  const labels = {
    name: '名称',
    alias: '别名',
    place_type: '类型',
    adcode: '区划编码',
    layer_name: '图层',
    layer_id: '图层ID',
    feature_uuid: '要素ID',
    lon: '经度',
    lat: '纬度',
    score: '相似度',
    asset_name: '资产名称',
    asset_type: '资产类型',
    file_size: '大小',
    query_type: '查询类型'
  }
  const skip = new Set(['geom', 'geometry', 'bbox', 'wkt'])
  return Object.keys(first)
    .filter((k) => !skip.has(k))
    .slice(0, 7)
    .map((k) => ({ prop: k, label: labels[k] || k, width: k === 'feature_uuid' ? 170 : 120 }))
}
