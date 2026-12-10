import { describe, expect, it, vi } from 'vitest'
import { useLayerSelection } from '@/composables/useLayerSelection'

/**
 * 组合式函数测试：不上图、不碰 DOM，用桩客户端验证命令与状态。
 */
function makeClient(overrides = {}) {
  return {
    addData: vi.fn(async () => ['map-1']),
    setLayerVisibility: vi.fn(async () => {}),
    setView: vi.fn(async () => {}),
    ...overrides
  }
}

const toast = { warning: vi.fn(), error: vi.fn() }

vi.mock('@/api/gis/layer', () => ({
  listLayerServices: vi.fn(async () => ({ data: ['/tilejson/public.lyr_x/{z}/{x}/{y}.pbf'] })),
  getLayer: vi.fn(async () => ({ data: { minX: 1, minY: 2, maxX: 3, maxY: 4 } }))
}))

import { listLayerServices, getLayer } from '@/api/gis/layer'

describe('useLayerSelection: 上图', () => {
  it('取服务地址后 addData，并保留 {z}/{x}/{y} 模板', async () => {
    const client = makeClient()
    const sel = useLayerSelection({ getClient: () => client, getOrigin: () => 'http://127.0.0.1:3000', toast })
    const node = { layerId: 1, visible: true }
    const r = await sel.toggleVisibility(node, true)
    expect(r.ok).toBe(true)
    expect(listLayerServices).toHaveBeenCalledWith(1)
    expect(client.addData).toHaveBeenCalledTimes(1)
    const [url, opts] = client.addData.mock.calls[0]
    expect(url).toBe('http://127.0.0.1:3000/tilejson/public.lyr_x/{z}/{x}/{y}.pbf')
    expect(url).not.toContain('%7B')
    expect(opts).toEqual({ fit: false })
    expect(client.setLayerVisibility).toHaveBeenCalledWith('map-1', true)
  })

  it('重复勾选同一图层不会重复 addData', async () => {
    const client = makeClient()
    const sel = useLayerSelection({ getClient: () => client, getOrigin: () => 'http://h', toast })
    const node = { layerId: 2, visible: true }
    await sel.toggleVisibility(node, true)
    await sel.toggleVisibility(node, true)
    expect(client.addData).toHaveBeenCalledTimes(1)
    expect(client.setLayerVisibility).toHaveBeenCalledTimes(2)
  })

  it('取消勾选调用隐藏', async () => {
    const client = makeClient()
    const sel = useLayerSelection({ getClient: () => client, getOrigin: () => 'http://h', toast })
    const node = { layerId: 3, visible: false }
    await sel.toggleVisibility(node, true)
    await sel.toggleVisibility(node, false)
    expect(client.setLayerVisibility).toHaveBeenLastCalledWith('map-1', false)
  })

  it('地图未就绪时取消勾选并返回错误', async () => {
    const sel = useLayerSelection({ getClient: () => null, getOrigin: () => 'http://h', toast })
    const node = { layerId: 4, visible: true }
    const r = await sel.toggleVisibility(node, true)
    expect(r.ok).toBe(false)
    expect(node.visible).toBe(false)
  })

  it('服务地址为空时报错并回滚勾选', async () => {
    listLayerServices.mockResolvedValueOnce({ data: [] })
    const client = makeClient()
    const sel = useLayerSelection({ getClient: () => client, getOrigin: () => 'http://h', toast })
    const node = { layerId: 5, visible: true }
    const r = await sel.toggleVisibility(node, true)
    expect(r.ok).toBe(false)
    expect(node.visible).toBe(false)
    expect(toast.error).toHaveBeenCalled()
  })

  it('HTTP 404（4490 图层被 3857 地图请求）保留勾选并给警告', async () => {
    const client = makeClient({
      addData: vi.fn(async () => { throw new Error('Could not fetch http://h/x/{z}/{x}/{y}.pbf: HTTP 404') })
    })
    const sel = useLayerSelection({ getClient: () => client, getOrigin: () => 'http://h', toast })
    const node = { layerId: 6, visible: true }
    const r = await sel.toggleVisibility(node, true)
    expect(r.ok).toBe(true)
    expect(r.warning).toContain('当前视图没有该图层的数据')
    expect(node.visible).toBe(true)
  })

  it('addData 返回空 id 列表时报错', async () => {
    const client = makeClient({ addData: vi.fn(async () => []) })
    const sel = useLayerSelection({ getClient: () => client, getOrigin: () => 'http://h', toast })
    const node = { layerId: 7, visible: true }
    const r = await sel.toggleVisibility(node, true)
    expect(r.ok).toBe(false)
  })

  it('busyIds 在成功后清空', async () => {
    const sel = useLayerSelection({ getClient: () => makeClient(), getOrigin: () => 'http://h', toast })
    await sel.toggleVisibility({ layerId: 8, visible: true }, true)
    expect(sel.busyIds.value).toEqual([])
    expect(sel.isOnMap(8)).toBe(true)
  })
})

describe('useLayerSelection: 定位', () => {
  it('用 bbox 调 setView', async () => {
    const client = makeClient()
    const sel = useLayerSelection({ getClient: () => client, getOrigin: () => 'http://h', toast })
    const r = await sel.locate({ layerId: 1 })
    expect(r.ok).toBe(true)
    expect(getLayer).toHaveBeenCalledWith(1)
    expect(client.setView).toHaveBeenCalledWith({ bbox: [1, 2, 3, 4] })
  })

  it('bbox 缺失时返回原因', async () => {
    getLayer.mockResolvedValueOnce({ data: { minX: null } })
    const sel = useLayerSelection({ getClient: () => makeClient(), getOrigin: () => 'http://h', toast })
    const r = await sel.locate({ layerId: 2 })
    expect(r.ok).toBe(false)
    expect(r.reason).toContain('范围为空')
  })

  it('地图未就绪时定位失败', async () => {
    const sel = useLayerSelection({ getClient: () => null, getOrigin: () => 'http://h', toast })
    const r = await sel.locate({ layerId: 3 })
    expect(r.ok).toBe(false)
  })

  it('reset 清空映射与忙碌态', async () => {
    const sel = useLayerSelection({ getClient: () => makeClient(), getOrigin: () => 'http://h', toast })
    await sel.toggleVisibility({ layerId: 9, visible: true }, true)
    sel.reset()
    expect(sel.isOnMap(9)).toBe(false)
    expect(sel.busyIds.value).toEqual([])
  })
})
