/**
 * 属性测试用的确定性生成器（零依赖）。
 *
 * <p>为什么自研而不用 fast-check：门户只允许极少的生产依赖，测试依赖也不想引入整套库；
 * 属性测试真正需要的只是「固定种子 + 可复现的随机」，mulberry32 足够，
 * 且出反例时能凭种子精确重放。</p>
 *
 * <p>种子必须显式传入、不用 Math.random —— 否则 CI 偶发失败无法复现，
 * 「有时红有时绿」的属性测试比没有更糟。</p>
 */

/**
 * mulberry32：32 位确定性 PRNG。
 *
 * @param {number} seed 种子
 * @returns {Function} 返回 [0,1) 随机数的函数
 */
export function mulberry32(seed) {
  let a = seed >>> 0
  return function next() {
    a = (a + 0x6d2b79f5) >>> 0
    let t = a
    t = Math.imul(t ^ (t >>> 15), t | 1)
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61)
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296
  }
}

/**
 * 从数组里按随机数取一个元素。
 *
 * @param {Function} rand 随机函数
 * @param {Array} arr 候选
 * @returns {*} 元素
 */
export function pick(rand, arr) {
  return arr[Math.floor(rand() * arr.length)]
}

/**
 * 生成随机目录树（覆盖空树/平铺/嵌套/空目录/只有子目录的父目录）。
 *
 * @param {Function} rand 随机函数
 * @returns {{catalogs: Array, ids: Array<number>}} 目录树与全部目录 id
 */
export function randomCatalogs(rand) {
  const total = Math.floor(rand() * 6)
  const catalogs = []
  const ids = []
  let nextId = 1
  for (let i = 0; i < total; i++) {
    const id = nextId++
    ids.push(id)
    const parent = catalogs.length && rand() < 0.4 ? pick(rand, catalogs).catalogId : 0
    const node = { catalogId: id, parentId: parent, catalogName: '目录' + id, children: [] }
    if (parent) {
      const parentNode = catalogs.find((c) => c.catalogId === parent)
      parentNode.children.push(node)
    } else {
      catalogs.push(node)
    }
  }
  return { catalogs, ids }
}

/**
 * 生成随机图层集合。
 *
 * <p>字段刻意覆盖真实场景里最容易在传递途中丢掉的几个：
 * catalogId（分组）、layerCode（三维 tileset 路径）、dimension、error/loaded（可选性）。</p>
 *
 * @param {Function} rand 随机函数
 * @param {Array<number>} catalogIds 可用目录 id
 * @returns {Array} 图层数组
 */
export function randomLayers(rand, catalogIds) {
  const total = Math.floor(rand() * 8)
  const layers = []
  for (let i = 0; i < total; i++) {
    const threeD = rand() < 0.35
    const roll = rand()
    let catalogId = null
    if (catalogIds.length && roll < 0.75) catalogId = pick(rand, catalogIds)
    else if (roll < 0.85) catalogId = 9999 + i // 不存在的目录 → 应进「未分类」
    const failed = rand() < 0.2
    layers.push({
      id: (threeD ? 't3d:' : '2d:') + (100 + i),
      name: '图层' + (100 + i),
      catalogId,
      layerCode: 'code_' + (100 + i),
      dimension: threeD ? '3d' : '2d',
      error: failed ? '服务地址获取失败' : '',
      loaded: !failed,
      layerType: threeD ? 'OSGB' : 'VECTOR'
    })
  }
  return layers
}

/**
 * 生成随机已选集合（可能含不可选图层 —— 正是要验证的入口条件）。
 *
 * @param {Function} rand 随机函数
 * @param {Array} layers 图层数组
 * @returns {Array<string>} 已选 id
 */
export function randomSelection(rand, layers) {
  return layers.filter(() => rand() < 0.4).map((l) => l.id)
}

/**
 * 收集树上的业务图层叶子（属性断言用）。
 *
 * <p>底图节点也是 {@code leaf:true}，但不是业务图层 —— 不排除它，
 * 「树的叶子数 = 输入图层数」这类断言会恒定多 1，反例全是假阳性。</p>
 *
 * @param {Array} nodes 树
 * @returns {Array} 业务图层叶子
 */
export function collectLeaves(nodes) {
  const out = []
  const walk = (list) => {
    for (const n of list || []) {
      if (n.isBasemap) continue
      if (n.leaf) out.push(n)
      else walk(n.children)
    }
  }
  walk(nodes)
  return out
}
