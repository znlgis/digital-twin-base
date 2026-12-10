/**
 * 图层目录相关的纯数据工具。
 *
 * 说明：门户地图页不再渲染自己的图层树（GeoLibre 左侧面板已提供显隐/透明度/排序，
 * 两棵树会重叠），因此 buildLayerTree / isLayerOnMap 已随 LayerTree 组件一起删除。
 * 这里只保留「从服务地址列表里挑可用地址」，地图页自动上图与三维页都用它。
 */

/**
 * 从服务地址列表里挑第一个可用地址。
 *
 * @param {Array|object} data 后端 /gis/layer/{id}/services 的 data
 * @returns {string} 地址；没有则空串
 */
export function pickServiceUrl(data) {
  const list = Array.isArray(data) ? data : (data && Array.isArray(data.urls) ? data.urls : [])
  const hit = list.find((u) => typeof u === 'string' && u.trim())
  return hit ? hit.trim() : ''
}
