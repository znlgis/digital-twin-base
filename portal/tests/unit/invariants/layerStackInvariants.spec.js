import { describe, expect, it, vi } from 'vitest'
import { normalizeLayer, buildSpec, useLayerStack } from '@/composables/useLayerStack'

/**
 * 门户图层栈的不变量（新增于变异登记表扩充）。
 *
 * <p>这些点此前只有「举例式」覆盖或完全没测，而它们各自对应一次真实故障：</p>
 * <ul>
 *   <li>MVT 瓦片模板被当成 TileJSON 文档塞进 source.url → GeoLibre 去 fetch 文档，瓦片永远出不来；</li>
 *   <li>normalizeLayer 丢 layerCode 后名称退化成「图层{id}」，三维错误提示无法指认图层；</li>
 *   <li>rebuild 把「取了地址但从未上图」的图层也加回地图 → 用户没勾过它也出现了。</li>
 * </ul>
 */

/**
 * 伪 embed 客户端：记录每次 addLayer 的 spec。
 *
 * @param {object} [overrides] 覆盖项
 * @returns {object} 客户端
 */
function recordingClient(overrides = {}) {
  const calls = []
  return {
    calls,
    listLayers: vi.fn(async () => []),
    addLayer: vi.fn(async (spec) => {
      calls.push(spec)
      return spec.id
    }),
    removeLayer: vi.fn(async () => {}),
    setLayerVisibility: vi.fn(async () => {}),
    ...overrides
  }
}

describe('buildSpec：MVT 模板与 TileJSON 必须分流', () => {
  it('瓦片模板走 source.tiles，不得塞进 source.url', () => {
    const item = normalizeLayer({ layerId: 7, layerName: '瓦片' }, '2d')
    const spec = buildSpec(item, 'http://h/tilejson/a/{z}/{x}/{y}.pbf')
    expect(spec.source.type).toBe('vector')
    expect(spec.source.tiles).toEqual(['http://h/tilejson/a/{z}/{x}/{y}.pbf'])
    expect(spec.source.url).toBeUndefined()
    // 模板源要带缩放范围，否则 MapLibre 不会按图层 zoom 拉瓦片
    expect(spec.source.minzoom).toBe(3)
    expect(spec.source.maxzoom).toBe(18)
  })

  it('TileJSON 地址走 source.url（由地图端自己取文档）', () => {
    const spec = buildSpec(normalizeLayer({ layerId: 8 }, '2d'), 'http://h/tile.json')
    expect(spec.source.url).toBe('http://h/tile.json')
    expect(spec.source.tiles).toBeUndefined()
  })
})

describe('normalizeLayer：命名回退', () => {
  it('缺 layerName 时用 layerCode 命名，再缺才用「图层{id}」', () => {
    expect(normalizeLayer({ layerId: 5, layerCode: 'code_c' }, '2d').name).toBe('code_c')
    expect(normalizeLayer({ layerId: 6 }, '2d').name).toBe('图层6')
  })
})

describe('rebuild：只重建已上图图层', () => {
  it('有服务地址但从未 attach 的图层不得被加回地图栈', async () => {
    const client = recordingClient()
    const stack = useLayerStack({ getClient: () => client, getOrigin: () => 'http://h' })
    stack.register([normalizeLayer({ layerId: 1 }, '2d'), normalizeLayer({ layerId: 2 }, '2d')])
    await stack.attach('2d:1', '/a.json')
    // 只回写了地址、没有 attach：loaded 仍为 false
    stack.setServiceUrl('2d:2', '/b.json')
    client.calls.length = 0
    await stack.rebuild()
    expect(client.calls.map((s) => s.id)).toEqual(['2d:1'])
  })

  it('重建后恢复已上图图层的显隐状态', async () => {
    const client = recordingClient()
    const stack = useLayerStack({ getClient: () => client, getOrigin: () => 'http://h' })
    stack.register([normalizeLayer({ layerId: 1 }, '2d')])
    await stack.attach('2d:1', '/a.json')
    await stack.setVisible('2d:1', true)
    client.calls.length = 0
    await stack.rebuild()
    expect(client.setLayerVisibility).toHaveBeenCalledWith('2d:1', true)
  })
})
