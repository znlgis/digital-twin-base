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

/**
 * 收集一个树节点下所有「可选图层」的 id（递归，含自身是叶子时）。
 *
 * <p>目录节点的勾选要一次影响整个子树：几十个图层逐个点不可用，
 * 而把「哪些 id 属于这棵子树」算在组件里又没法单测，因此抽成纯函数。</p>
 *
 * <p>排除底图与禁用节点：禁用节点（加载失败且未上图）本来就不能勾，
 * 若把它们算进「全选」的目标集合，勾完会出现「看起来选了但没生效」。</p>
 *
 * <p>禁用判断由调用方以谓词传入：树节点是图层对象的拷贝（含 {@code error}/{@code loaded}），
 * 「可否勾选」的规则属于选择状态机（useLayerSelection.isBlocked），不该在两处各写一份。
 * 早期这里查了一个并不存在的 {@code disabledForSelect} 字段，结果勾目录会把加载失败的图层
 * 也算成「已选」，界面出现「5 / 4 已选」这种自相矛盾的计数。</p>
 *
 * @param {object} node 树节点
 * @param {Function} [isBlocked] 判定节点是否不可勾选（缺省视为都可勾）
 * @returns {Array<string>} 可选图层 id
 */
export function collectLeafIds(node, isBlocked) {
  if (!node || node.isBasemap) return []
  const out = []
  const walk = (n) => {
    if (!n) return
    if (n.leaf) {
      if (!(isBlocked && isBlocked(n))) out.push(n.id)
      return
    }
    for (const c of n.children || []) walk(c)
  }
  walk(node)
  return out
}

/**
 * 目录节点的三态勾选状态。
 *
 * @param {object} node 树节点
 * @param {Array<string>} selectedIds 已选图层 id
 * @param {Function} [isBlocked] 判定节点是否不可勾选
 * @returns {'checked'|'indeterminate'|'unchecked'} 三态
 */
export function treeCheckState(node, selectedIds, isBlocked) {
  const ids = collectLeafIds(node, isBlocked)
  if (!ids.length) return 'unchecked'
  const set = selectedIds instanceof Set ? selectedIds : new Set(selectedIds || [])
  let hit = 0
  for (const id of ids) if (set.has(id)) hit++
  if (hit === 0) return 'unchecked'
  return hit === ids.length ? 'checked' : 'indeterminate'
}
