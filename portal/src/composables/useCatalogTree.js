/**
 * 目录驱动的门户图层树构建。
 *
 * <p>为什么单独抽出来：分组规则是「管理端配置 → 门户展示」的唯一桥接点，
 * 必须可单测（目录嵌套、空目录、未分类、图层归属），而不是埋在组件 computed 里。</p>
 *
 * <p>规则（见 docs/design/管理端与门户地图职责分离方案.md §2）：</p>
 * <ul>
 *   <li>树 = 底图节点 + 管理端目录树（可嵌套），组内顺序 = 后端返回的图层顺序</li>
 *   <li>空目录不显示：管理端刚建目录还没挂图层时，门户不该出现空分组</li>
 *   <li>没有目录 / 目录已删的图层归入「未分类」，保证不会因为配置缺失而看不到图层</li>
 * </ul>
 *
 * @param {Array} layers 图层数组（useLayerStack.layers）
 * @param {Array} catalogs 目录树（/gis/catalog/tree 返回）
 * @param {string} basemapLabel 底图节点显示名
 * @returns {Array} el-tree 可渲染的树数据
 */
export function buildCatalogTree(layers, catalogs, basemapLabel) {
  const leaf = (l) => ({ ...l, label: l.name, leaf: true })

  /** 目录 id → 该目录下的图层（保持后端顺序） */
  const byCatalog = new Map()
  for (const l of layers) {
    const key = l.catalogId ?? 0
    if (!byCatalog.has(key)) byCatalog.set(key, [])
    byCatalog.get(key).push(leaf(l))
  }

  /**
   * 递归构建目录节点。
   *
   * 子目录排在图层前面：目录是结构，图层是内容，混排会让用户以为图层能拖到目录之间。
   *
   * @param {Array} nodes 目录节点
   * @returns {Array} 树节点
   */
  const build = (nodes) =>
    (nodes || [])
      .map((c) => {
        const children = [...build(c.children), ...(byCatalog.get(c.catalogId) || [])]
        return {
          id: 'catalog:' + c.catalogId,
          label: c.catalogName,
          isGroup: !children.length,
          catalogId: c.catalogId,
          children
        }
      })
      .filter((n) => n.children.length > 0)

  const grouped = build(catalogs)

  // 未分类：目录为空（catalogId 缺失）或目录已删除的图层
  const known = new Set()
  const collectKnown = (nodes) => {
    for (const n of nodes || []) {
      known.add(n.catalogId)
      collectKnown(n.children)
    }
  }
  collectKnown(catalogs)
  const orphans = layers
    .filter((l) => !l.catalogId || !known.has(l.catalogId))
    .map(leaf)
  if (orphans.length) {
    grouped.push({ id: 'group:uncategorized', label: '未分类', isGroup: true, children: orphans })
  }

  return [
    { id: 'basemap', label: basemapLabel + '（默认显示）', isBasemap: true, leaf: true },
    ...grouped
  ]
}
