import { describe, it, expect } from 'vitest'
import { moveItem, sortPayload, collectSiblings } from '@/views/gis/layer/sortUtils'

/**
 * 管理端排序纯逻辑（「管理端改顺序 → 门户生效」链路的计算环节）。
 *
 * 之前这块 0 测试，只能人工点。它出错的表现是「界面有反馈、接口也成功，
 * 但门户顺序没变」—— 属于最难排查的一类。
 */
describe('moveItem：↑↓ 换位', () => {
  const list = ['a', 'b', 'c']

  it('上移/下移各一步', () => {
    expect(moveItem(list, 1, -1)).toEqual(['b', 'a', 'c'])
    expect(moveItem(list, 1, 1)).toEqual(['a', 'c', 'b'])
  })

  it('首元素上移、末元素下移：返回 null（调用方据此跳过请求）', () => {
    expect(moveItem(list, 0, -1)).toBeNull()
    expect(moveItem(list, 2, 1)).toBeNull()
  })

  it('不修改原数组（调用方可能依赖旧顺序做回滚）', () => {
    const src = ['a', 'b', 'c']
    moveItem(src, 0, 1)
    expect(src).toEqual(['a', 'b', 'c'])
  })

  it('空数组与非法下标返回 null（不抛错）', () => {
    expect(moveItem([], 0, 1)).toBeNull()
    expect(moveItem(list, -1, 1)).toBeNull()
    expect(moveItem(list, 5, -1)).toBeNull()
  })
})

describe('sortPayload：批量排序请求体', () => {
  it('下标从 0 连续，按传入顺序生成', () => {
    const rows = [{ layerId: 5 }, { layerId: 2 }, { layerId: 9 }]
    expect(sortPayload(rows, 'layerId')).toEqual({ ids: [5, 2, 9], sortOrders: [0, 1, 2] })
  })

  it('目录用 catalogId 作主键', () => {
    const rows = [{ catalogId: 3 }, { catalogId: 1 }]
    expect(sortPayload(rows, 'catalogId')).toEqual({ ids: [3, 1], sortOrders: [0, 1] })
  })

  it('空列表生成空请求体（调用方可据此跳过请求）', () => {
    expect(sortPayload([], 'layerId')).toEqual({ ids: [], sortOrders: [] })
  })
})

describe('collectSiblings：同级节点', () => {
  const tree = [
    { catalogId: 1, children: [{ catalogId: 11, children: [] }, { catalogId: 12, children: [] }] },
    { catalogId: 2, children: [{ catalogId: 21, children: [{ catalogId: 211, children: [] }] }] }
  ]

  it('根层返回全部根节点', () => {
    expect(collectSiblings(tree, 0).map((n) => n.catalogId)).toEqual([1, 2])
  })

  it('返回指定父目录的 children（保持顺序）', () => {
    expect(collectSiblings(tree, 1).map((n) => n.catalogId)).toEqual([11, 12])
  })

  it('支持多级嵌套：取到孙级父目录的子节点', () => {
    expect(collectSiblings(tree, 21).map((n) => n.catalogId)).toEqual([211])
  })

  it('父目录不存在时返回空数组（不抛错）', () => {
    expect(collectSiblings(tree, 999)).toEqual([])
    expect(collectSiblings(null, 0)).toEqual([])
  })
})
