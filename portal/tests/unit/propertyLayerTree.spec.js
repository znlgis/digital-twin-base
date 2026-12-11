import { describe, expect, it } from 'vitest'
import { buildCatalogTree, collectLeafIds, treeCheckState } from '../../src/composables/useCatalogTree'
import { useLayerSelection } from '../../src/composables/useLayerSelection'
import {
  mulberry32, randomCatalogs, randomLayers, randomSelection, collectLeaves
} from './support/propertyGen'

/**
 * 门户图层树 + 选择状态机的属性测试。
 *
 * <p>为什么不再「举几个例子」：这一块的 bug 全是「某类结构下才出错」——图层没挂目录、
 * 目录被删、父子目录都空、加载失败混在中间。举例永远举不全，属性测试用 500 组
 * 随机结构去撞不变量，出反例时凭种子精确重放。</p>
 *
 * <p>不变量（对应 docs/design/过程缺陷回归映射.md 的 INV-* 编号）：</p>
 * <ul>
 *   <li>INV-1 已选集合 ⊆ 可选集合（不可能出现「5 / 4 已选」）</li>
 *   <li>INV-2 目录全选再全不选 = 回到原集合（幂等）</li>
 *   <li>INV-3 树的叶子 = 输入图层（不漏、不重、catalogId 不丢）</li>
 *   <li>INV-4 空目录不显示；无目录/目录已删的图层必在「未分类」</li>
 *   <li>INV-5 三态与已选一致（全选=checked、部分=indeterminate、无非选=unchecked）</li>
 * </ul>
 */

const SEEDS = [1, 42, 20261211, 7, 2024, 314159]
const CASES_PER_SEED = 84 // 6 × 84 ≈ 500 组

/**
 * 跑一组随机结构，对不变量做断言。
 *
 * @param {number} seed 种子
 */
function runPropertyCase(seed) {
  const rand = mulberry32(seed)
  const { catalogs, ids } = randomCatalogs(rand)
  const layers = randomLayers(rand, ids)
  const tree = buildCatalogTree(layers, catalogs, '底图')
  const leaves = collectLeaves(tree)

  // INV-3：不漏、不重，catalogId 原样保留
  expect(new Set(leaves.map((l) => l.id)).size).toBe(leaves.length)
  expect(leaves.length).toBe(layers.length)
  const byId = new Map(layers.map((l) => [l.id, l]))
  for (const leaf of leaves) {
    const src = byId.get(leaf.id)
    expect(src, '叶子必须来自输入图层：' + leaf.id).toBeTruthy()
    expect(leaf.catalogId).toBe(src.catalogId)
    expect(leaf.layerCode).toBe(src.layerCode)
  }

  // INV-4：空目录不显示；孤儿图层必在「未分类」
  const catalogNodes = tree.filter((n) => !n.isBasemap && n.id !== 'group:uncategorized')
  for (const node of catalogNodes) expect(node.children.length, '空目录不应显示').toBeGreaterThan(0)
  const un = tree.find((n) => n.id === 'group:uncategorized')
  const known = new Set(ids)
  const orphans = layers.filter((l) => !l.catalogId || !known.has(l.catalogId))
  expect(un ? un.children.length : 0).toBe(orphans.length)

  // INV-1 / INV-5
  const sel = useLayerSelection(() => layers)
  for (const id of randomSelection(rand, layers)) sel.setOne(id, true)
  const selected = new Set(sel.selectedIds.value)
  const selectable = new Set(sel.selectableIds.value)
  for (const id of selected) {
    expect(selectable.has(id), '已选必须是可选（INV-1）：' + id).toBe(true)
  }
  expect(selected.size).toBeLessThanOrEqual(selectable.size)

  for (const node of catalogNodes) {
    // INV-1b：目录勾选收集到的 id 必须全部可选（禁用图层不能进集合）。
    // 直接断言，而不是只依赖「勾选后计数对不对」——早期 collectLeafIds 漏了这层过滤，
    // 界面出现「5 / 4 已选」，但如果只断言计数就会漏掉。
    for (const id of collectLeafIds(node, sel.isBlocked)) {
      expect(selectable.has(id), 'collectLeafIds 不应包含不可选图层：' + id).toBe(true)
    }
    const state = treeCheckState(node, [...selected], sel.isBlocked)
    const ids2 = collectLeafIds(node, sel.isBlocked)
    const hit = ids2.filter((id) => selected.has(id)).length
    const expected = hit === 0 ? 'unchecked' : hit === ids2.length ? 'checked' : 'indeterminate'
    // 空子树时 hit===0 且 ids2 长度 0，按 unchecked 约定
    expect(state).toBe(ids2.length === 0 ? 'unchecked' : expected)
  }

  // INV-2：对同一组 id，setMany(true) 再 setMany(false) 的结果 =
  //        「原集合 减去 该组」（组内一律清空，组外一律保留）。
  //
  // 这里最容易写错的是把它表述成「回到原集合」—— 那只在组内原本没选任何图层时成立。
  // 真实语义是：取消勾选目录 = 把该子树全部关掉，不管它们之前是否已选。
  for (const node of catalogNodes) {
    const ids2 = collectLeafIds(node, sel.isBlocked)
    if (!ids2.length) continue
    const before = new Set(sel.selectedIds.value)
    sel.setMany(ids2, true)
    for (const id of ids2) {
      expect(sel.selectedIds.value.includes(id), '全选后组成员应在集合内').toBe(true)
    }
    sel.setMany(ids2, false)
    for (const id of ids2) {
      expect(sel.selectedIds.value.includes(id), '全不选后组成员应被移除').toBe(false)
    }
    const expected = new Set([...before].filter((id) => !ids2.includes(id)))
    expect(new Set(sel.selectedIds.value)).toEqual(expected)
    // 还原，避免影响后续目录的断言
    sel.sync([...before])
  }
}

describe('属性测试：图层树与选择状态机（INV-1..5）', () => {
  for (const seed of SEEDS) {
    it('固定种子 ' + seed + ' 下 ' + CASES_PER_SEED + ' 组随机结构零反例', () => {
      for (let i = 0; i < CASES_PER_SEED; i++) runPropertyCase(seed * 1000 + i)
    })
  }

  it('覆盖度自检：随机样本确实产生了「无目录」「孤儿目录」「加载失败」等边界结构', () => {
    let noCatalog = 0
    let orphan = 0
    let blocked = 0
    for (const seed of SEEDS) {
      for (let i = 0; i < CASES_PER_SEED; i++) {
        const rand = mulberry32(seed * 1000 + i)
        const { catalogs, ids } = randomCatalogs(rand)
        const layers = randomLayers(rand, ids)
        if (!catalogs.length) noCatalog++
        const known = new Set(ids)
        if (layers.some((l) => !l.catalogId || !known.has(l.catalogId))) orphan++
        if (layers.some((l) => l.error && !l.loaded)) blocked++
      }
    }
    // 样本必须真的覆盖这些边界，否则属性测试只是「在简单结构上跑很多次」
    expect(noCatalog).toBeGreaterThan(10)
    expect(orphan).toBeGreaterThan(10)
    expect(blocked).toBeGreaterThan(10)
  })
})
