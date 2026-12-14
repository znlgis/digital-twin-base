import { describe, expect, it, beforeEach } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { useEmgPlotStore } from '@/stores/emg/plot'

beforeEach(() => setActivePinia(createPinia()))

/**
 * 图形 store 契约。
 *
 * <p>重点是「版本号守卫」与「按 zindex 重排」：前者防乱序消息把图形改回旧状态，
 * 后者决定叠放顺序。两条都属于「错了也不会报错」的类型。</p>
 */
describe('emg plot store', () => {
  it('replaceAll 按 zindex 升序排好 order', () => {
    const store = useEmgPlotStore()
    store.replaceAll([
      { plotId: 'b', zindex: 300 },
      { plotId: 'a', zindex: 100 },
      { plotId: 'c' }
    ])
    expect(store.order).toEqual(['a', 'c', 'b'])
    expect(store.count).toBe(3)
  })

  it('upsert 插入新图形并保持顺序', () => {
    const store = useEmgPlotStore()
    store.replaceAll([{ plotId: 'a', zindex: 100 }])
    store.upsert({ plotId: 'b', zindex: 50 })
    expect(store.order).toEqual(['b', 'a'])
  })

  it('patch 拒绝低版本（乱序消息不回退状态）', () => {
    const store = useEmgPlotStore()
    store.replaceAll([{ plotId: 'a', versionNo: 5, name: 'v5' }])
    expect(store.patch('a', { name: 'v4' }, 4)).toBe(false)
    expect(store.map.a.name).toBe('v5')
    expect(store.patch('a', { name: 'v6' }, 6)).toBe(true)
    expect(store.map.a.name).toBe('v6')
    expect(store.map.a.versionNo).toBe(6)
  })

  it('remove 同时清理选中态与动作缓存', () => {
    const store = useEmgPlotStore()
    store.replaceAll([{ plotId: 'a', zindex: 1 }])
    store.select('a')
    store.setActions('a', [{ bindId: 1 }])
    store.remove('a')
    expect(store.order).toEqual([])
    expect(store.selectedIds).toEqual([])
    expect(store.actions.a).toBeUndefined()
  })

  it('setVisible 只改显隐，不动版本号', () => {
    const store = useEmgPlotStore()
    store.replaceAll([{ plotId: 'a', visible: true, versionNo: 2 }])
    store.setVisible('a', false)
    expect(store.map.a.visible).toBe(false)
    expect(store.map.a.versionNo).toBe(2)
  })

  it('显隐过滤：visiblePlots 不返回隐藏图形，但数据仍保留', () => {
    const store = useEmgPlotStore()
    store.replaceAll([{ plotId: 'a', visible: true }, { plotId: 'b', visible: false }])
    expect(store.visiblePlots.map((p) => p.plotId)).toEqual(['a'])
    expect(store.count).toBe(2)
  })

  it('additive 选择可多选并再次点击取消', () => {
    const store = useEmgPlotStore()
    store.select('a')
    store.select('b', true)
    expect(store.selectedIds).toEqual(['a', 'b'])
    store.select('a', true)
    expect(store.selectedIds).toEqual(['b'])
  })
})
