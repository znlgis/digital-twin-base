import { describe, expect, it, vi } from 'vitest'
import { useLayerAutoLoad } from '@/composables/useLayerAutoLoad'

vi.mock('@/api/gis/layer', () => ({
  listLayer: vi.fn(async () => ({
    data: [
      { layerId: 1, layerName: '测试POI' },
      { layerId: 9, layerName: '演示倾斜摄影' },
      { layerId: 10, layerName: '演示BIM模型' }
    ]
  })),
  listLayerServices: vi.fn(async (layerId) => {
    if (layerId === 9) return { data: [] }         // 未发布服务：不是故障
    if (layerId === 10) throw new Error('HTTP 404') // 4490 图层被 3857 请求：服务可达但无数据
    return { data: ['/tilejson/public.lyr_x/{z}/{x}/{y}.pbf'] }
  })
}))

import { listLayerServices } from '@/api/gis/layer'

function makeClient(overrides = {}) {
  return { addData: vi.fn(async () => ['mvt-layer-1']), ...overrides }
}

const makeToast = () => ({ success: vi.fn(), warning: vi.fn(), error: vi.fn(), info: vi.fn() })

describe('useLayerAutoLoad: 自动上图', () => {
  it('把可见图层 addData，并区分 成功 / 无数据 / 未发布 三类', async () => {
    const client = makeClient()
    const toast = makeToast()
    const loader = useLayerAutoLoad({ getClient: () => client, getOrigin: () => 'http://127.0.0.1:3000', toast })
    const result = await loader.loadAll()
    expect(result).toEqual({ total: 3, loaded: 1, failed: 0, noData: 1, notPublished: 1 })
    expect(client.addData).toHaveBeenCalledTimes(1)
  })

  it('服务地址补成绝对 URL 且保留 {z}/{x}/{y} 模板', async () => {
    const client = makeClient()
    const loader = useLayerAutoLoad({ getClient: () => client, getOrigin: () => 'http://127.0.0.1:3000', toast: makeToast() })
    await loader.loadAll()
    const [url, opts] = client.addData.mock.calls[0]
    expect(url).toBe('http://127.0.0.1:3000/tilejson/public.lyr_x/{z}/{x}/{y}.pbf')
    expect(url).not.toContain('%7B')
    expect(opts).toEqual({ fit: false })
  })

  it('404 归入 noDataLayers，未发布归入 notPublishedLayers，两者都不算失败', async () => {
    const toast = makeToast()
    const loader = useLayerAutoLoad({ getClient: () => makeClient(), getOrigin: () => 'http://h', toast })
    const result = await loader.loadAll()
    expect(loader.noDataLayers.value.map((l) => l.layerName)).toEqual(['演示BIM模型'])
    expect(loader.notPublishedLayers.value.map((l) => l.layerName)).toEqual(['演示倾斜摄影'])
    expect(loader.failures.value).toEqual([])
    expect(result.failed).toBe(0)
    expect(toast.error).not.toHaveBeenCalled()
  })

  it('记录成功上图的图层 id', async () => {
    const loader = useLayerAutoLoad({ getClient: () => makeClient(), getOrigin: () => 'http://h', toast: makeToast() })
    await loader.loadAll()
    expect(loader.loadedLayerIds.value).toEqual([1])
    expect(loader.isLayerLoaded(1)).toBe(true)
    expect(loader.isLayerLoaded(9)).toBe(false)
  })

  it('地图未就绪时直接返回 0，不抛错', async () => {
    const loader = useLayerAutoLoad({ getClient: () => null, getOrigin: () => 'http://h', toast: makeToast() })
    expect(await loader.loadAll()).toEqual({ total: 0, loaded: 0, failed: 0 })
  })

  it('addData 返回空 id 列表时计为失败', async () => {
    const client = makeClient({ addData: vi.fn(async () => []) })
    const toast = makeToast()
    const loader = useLayerAutoLoad({ getClient: () => client, getOrigin: () => 'http://h', toast })
    const result = await loader.loadAll()
    // layer 1 → addData 空；layer 9 → 未发布；layer 10 → 404 无数据
    expect(result).toEqual({ total: 3, loaded: 0, failed: 1, noData: 1, notPublished: 1 })
    expect(toast.error).toHaveBeenCalled()
  })

  it('服务不可达时用 error 提示', async () => {
    const client = makeClient({ addData: vi.fn(async () => { throw new Error('HTTP 500') }) })
    const toast = makeToast()
    const loader = useLayerAutoLoad({ getClient: () => client, getOrigin: () => 'http://h', toast })
    const result = await loader.loadAll()
    expect(result.failed).toBe(1)
    expect(toast.error).toHaveBeenCalled()
    expect(toast.success).not.toHaveBeenCalled()
  })

  it('部分成功时给 success 提示', async () => {
    const toast = makeToast()
    const loader = useLayerAutoLoad({ getClient: () => makeClient(), getOrigin: () => 'http://h', toast })
    await loader.loadAll()
    expect(toast.success).toHaveBeenCalled()
    expect(String(toast.success.mock.calls[0][0])).toContain('1')
  })

  it('加载结束后 loading 复位', async () => {
    const loader = useLayerAutoLoad({ getClient: () => makeClient(), getOrigin: () => 'http://h', toast: makeToast() })
    await loader.loadAll()
    expect(loader.loading.value).toBe(false)
  })

  it('每次 loadAll 都重新拉服务地址', async () => {
    const loader = useLayerAutoLoad({ getClient: () => makeClient(), getOrigin: () => 'http://h', toast: makeToast() })
    await loader.loadAll()
    const first = listLayerServices.mock.calls.length
    await loader.loadAll()
    expect(listLayerServices.mock.calls.length).toBeGreaterThan(first)
  })
})
