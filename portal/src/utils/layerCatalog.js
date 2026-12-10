/**
 * 图层目录的纯数据转换。
 *
 * 从 LayerTree.vue 里抽出来，原因有二：组件只剩渲染与交互，逻辑可单测；
 * 两份前端（管理端 / 门户）不再各写一份树构建代码。
 */

/**
 * 把目录树 + 图层列表拼成两级树（目录在前、图层在后）。
 *
 * @param {Array} catalogs 目录树（后端一次返回全量）
 * @param {Array} layers 图层列表
 * @returns {Array} 树节点
 */
export function buildLayerTree(catalogs, layers) {
  const byCatalog = new Map()
  for (const layer of layers || []) {
    const cid = layer.catalogId == null ? 0 : layer.catalogId
    if (!byCatalog.has(cid)) {
      byCatalog.set(cid, [])
    }
    byCatalog.get(cid).push(layer)
  }

  const toNodes = (list) =>
    list.map((layer) => ({
      nodeKey: 'layer_' + layer.layerId,
      nodeType: 'layer',
      layerId: layer.layerId,
      layer,
      label: layer.layerName,
      visible: false,
      children: []
    }))

  const buildCatalog = (node) => {
    const children = []
    for (const child of node.children || []) {
      children.push(buildCatalog(child))
    }
    children.push(...toNodes(byCatalog.get(node.catalogId) || []))
    return {
      nodeKey: 'catalog_' + node.catalogId,
      nodeType: 'catalog',
      catalogId: node.catalogId,
      label: node.catalogName,
      children
    }
  }

  const roots = []
  /** 已被树消费的图层 id：剩下的一律进「未分类」，不允许静默丢数据 */
  const consumed = new Set()
  const mark = (nodes) => {
    for (const node of nodes) {
      consumed.add(node.layerId)
    }
  }
  for (const catalog of catalogs || []) {
    const node = buildCatalog(catalog)
    roots.push(node)
    const walk = (n) => {
      if (n.nodeType === 'layer') mark([n])
      for (const child of n.children || []) walk(child)
    }
    walk(node)
  }
  // 目录为空的图层，以及 catalogId 指向不存在目录的图层，统一归入「未分类」
  const leftovers = (layers || []).filter((layer) => !consumed.has(layer.layerId))
  if (leftovers.length) {
    roots.push({
      nodeKey: 'catalog_0',
      nodeType: 'catalog',
      catalogId: 0,
      label: '未分类',
      children: toNodes(leftovers)
    })
  }
  return roots
}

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

/**
 * 判断图层节点是否已在地图上（按内部 id 映射）。
 *
 * @param {Map} mapLayerIds 后端 layerId → 地图图层 id 列表
 * @param {number} layerId 后端图层 id
 * @returns {boolean} 是否已加载
 */
export function isLayerOnMap(mapLayerIds, layerId) {
  return mapLayerIds instanceof Map && mapLayerIds.has(layerId)
}
