import { describe, expect, it } from 'vitest'
import { useLayerSelection } from '../../src/composables/useLayerSelection'

/**
 * 图层树多选语义（勾选 = 显示）。
 *
 * 这套状态机决定「哪些图层上了图」，出错的表现是「勾了没反应」或「全选后有几个关不掉」，
 * 都是用户会直接投诉的问题，因此逐条钉住。
 */
const layers = [
  { id: '2d:1', error: '', loaded: true },
  { id: '2d:2', error: '', loaded: true },
  // 加载失败且从未上图：禁止勾选
  { id: '2d:3', error: '服务地址获取失败', loaded: false },
  { id: 't3d:9', error: '', loaded: true }
]

function make() {
  return useLayerSelection(() => layers)
}

describe('useLayerSelection：多选语义', () => {
  it('可选集合排除「加载失败且未上图」的图层', () => {
    const s = make()
    expect(s.selectableIds.value).toEqual(['2d:1', '2d:2', 't3d:9'])
    expect(s.isBlocked(layers[2])).toBe(true)
  })

  it('单层勾选/取消维护集合，不产生重复项', () => {
    const s = make()
    s.setOne('2d:1', true)
    s.setOne('2d:1', true)
    expect(s.selectedIds.value).toEqual(['2d:1'])
    s.setOne('2d:1', false)
    expect(s.selectedIds.value).toEqual([])
  })

  it('目录批量勾选：只加不减，取消只减不增', () => {
    const s = make()
    s.setMany(['2d:1', '2d:2'], true)
    expect(s.selectedIds.value).toEqual(['2d:1', '2d:2'])
    s.setMany(['2d:1'], false)
    expect(s.selectedIds.value).toEqual(['2d:2'])
  })

  it('全选只返回本次新增的图层（避免对已上图的重复发请求）', () => {
    const s = make()
    s.setOne('2d:1', true)
    const added = s.selectAll()
    expect(added).toEqual(['2d:2', 't3d:9'])
    expect(s.selectedIds.value).toEqual(['2d:1', '2d:2', 't3d:9'])
    // 再点一次全选：没有新增
    expect(s.selectAll()).toEqual([])
  })

  it('反选：已显示的隐藏、未显示的显示', () => {
    const s = make()
    s.setOne('2d:1', true)
    const { show, hide } = s.invert()
    expect(hide).toEqual(['2d:1'])
    expect(show).toEqual(['2d:2', 't3d:9'])
    expect(s.selectedIds.value).toEqual(['2d:2', 't3d:9'])
  })

  it('清空返回需要隐藏的图层，集合置空', () => {
    const s = make()
    s.setMany(['2d:1', 't3d:9'], true)
    expect(s.clear()).toEqual(['2d:1', 't3d:9'])
    expect(s.selectedIds.value).toEqual([])
  })

  it('sync 供父组件回写（批量隐藏后保持一致）', () => {
    const s = make()
    s.sync(['2d:2'])
    expect(s.selectedIds.value).toEqual(['2d:2'])
    s.sync(undefined)
    expect(s.selectedIds.value).toEqual([])
  })
})
