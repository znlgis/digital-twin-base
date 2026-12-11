import { describe, expect, it, vi } from 'vitest'
import { useLayerStack, normalizeLayer, buildSpec } from '@/composables/useLayerStack'

/** 伪 embed 客户端：记录调用序列，可注入失败 */
function makeClient(overrides = {}) {
  const state = { layers: [], calls: [] }
  return {
    state,
    calls: state.calls,
    listLayers: vi.fn(async () => state.layers.map((l) => ({ ...l }))),
    addLayer: vi.fn(async (s) => {
      state.calls.push('add:' + s.id + (s.beforeId ? '@' + s.beforeId : ''))
      state.layers.push({ id: s.id, visible: s.visible, type: s.type })
      return s.id
    }),
    removeLayer: vi.fn(async (id) => {
      state.calls.push('remove:' + id)
      state.layers = state.layers.filter((l) => l.id !== id)
    }),
    setLayerVisibility: vi.fn(async (id, visible) => {
      state.calls.push('vis:' + id + ':' + visible)
      const hit = state.layers.find((l) => l.id === id)
      if (hit) hit.visible = visible
    }),
    ...overrides
  }
}

const layer2d = { layerId: 1, layerName: '测试POI', layerType: 'VECTOR' }
const layer3d = { layerId: 9, layerName: '演示倾斜摄影', layerType: 'OSGB' }

describe('useLayerStack: 归一化', () => {
  it('二维与三维 id 前缀区分，默认不可见', () => {
    const a = normalizeLayer(layer2d, '2d')
    const b = normalizeLayer(layer3d, '3d')
    expect(a.id).toBe('2d:1')
    expect(b.id).toBe('t3d:9')
    expect(a.visible).toBe(false)
    expect(a.specType).toBe('vector-tiles')
    expect(b.specType).toBe('3d-tiles')
  })

  it('保留 catalogId 与 layerCode（门户按目录分组、三维按 code 拼 tileset 路径）', () => {
    const a = normalizeLayer({ layerId: 3, layerName: 'A', catalogId: 7, layerCode: 'code_a' }, '2d')
    expect(a.catalogId).toBe(7)
    expect(a.layerCode).toBe('code_a')
    const b = normalizeLayer({ layerId: 4, layerName: 'B', catalogId: '8' }, '3d')
    expect(b.catalogId).toBe(8)
    expect(normalizeLayer({ layerId: 5, layerName: 'C' }, '2d').catalogId).toBeNull()
  })

  it('buildSpec 生成正确的 source 类型与 beforeId', () => {
    const item = normalizeLayer(layer2d, '2d')
    const spec = buildSpec(item, 'http://h/tile.json', 'other')
    expect(spec.type).toBe('vector-tiles')
    expect(spec.source).toEqual({ type: 'vector', url: 'http://h/tile.json' })
    expect(spec.visible).toBe(false)
    expect(spec.beforeId).toBe('other')
  })
})

describe('useLayerStack: 注册与上图', () => {
  it('register 后所有图层默认不可见且未上图', () => {
    const client = makeClient()
    const stack = useLayerStack({ getClient: () => client, getOrigin: () => 'http://h' })
    stack.register([normalizeLayer(layer2d, '2d'), normalizeLayer(layer3d, '3d')])
    expect(stack.layers.value).toHaveLength(2)
    expect(stack.layers.value.every((l) => !l.visible && !l.loaded)).toBe(true)
  })

  it('attach 把相对地址补成绝对并上图', async () => {
    const client = makeClient()
    const stack = useLayerStack({ getClient: () => client, getOrigin: () => 'http://127.0.0.1:3000' })
    stack.register([normalizeLayer(layer2d, '2d')])
    const ok = await stack.attach('2d:1', '/tilejson/x.json')
    expect(ok).toBe(true)
    expect(client.addLayer).toHaveBeenCalledTimes(1)
    expect(client.addLayer.mock.calls[0][0].source.url).toBe('http://127.0.0.1:3000/tilejson/x.json')
    expect(stack.layers.value[0].loaded).toBe(true)
  })

  it('空服务地址记为「未发布服务」而不是失败', async () => {
    const stack = useLayerStack({ getClient: () => makeClient(), getOrigin: () => 'http://h' })
    stack.register([normalizeLayer(layer3d, '3d')])
    const ok = await stack.attach('t3d:9', '')
    expect(ok).toBe(false)
    expect(stack.layers.value[0].error).toContain('未发布服务地址')
  })

  it('404 归类为「当前视图无数据」', async () => {
    const client = makeClient({ addLayer: vi.fn(async () => { throw new Error('HTTP 404') }) })
    const stack = useLayerStack({ getClient: () => client, getOrigin: () => 'http://h' })
    stack.register([normalizeLayer(layer2d, '2d')])
    await stack.attach('2d:1', '/x.json')
    expect(stack.layers.value[0].error).toContain('当前视图无数据')
    expect(stack.layers.value[0].loaded).toBe(false)
  })
})

describe('useLayerStack: 显隐与排序', () => {
  it('勾选调用 setLayerVisibility，取消再关掉', async () => {
    const client = makeClient()
    const stack = useLayerStack({ getClient: () => client, getOrigin: () => 'http://h' })
    stack.register([normalizeLayer(layer2d, '2d')])
    await stack.attach('2d:1', '/x.json')
    await stack.setVisible('2d:1', true)
    expect(stack.layers.value[0].visible).toBe(true)
    await stack.setVisible('2d:1', false)
    expect(stack.layers.value[0].visible).toBe(false)
    expect(client.setLayerVisibility).toHaveBeenCalledTimes(2)
  })

  it('未上图的图层勾选不产生可见性调用', async () => {
    const client = makeClient()
    const stack = useLayerStack({ getClient: () => client, getOrigin: () => 'http://h' })
    stack.register([normalizeLayer(layer2d, '2d')])
    await stack.setVisible('2d:1', true)
    expect(client.setLayerVisibility).not.toHaveBeenCalled()
  })

  it('批量显隐按顺序调用', async () => {
    const client = makeClient()
    const stack = useLayerStack({ getClient: () => client, getOrigin: () => 'http://h' })
    stack.register([normalizeLayer(layer2d, '2d'), normalizeLayer(layer3d, '3d')])
    await stack.attach('2d:1', '/a.json')
    await stack.attach('t3d:9', '/3dtiles/x/tileset.json')
    await stack.setVisibleBatch(['2d:1', 't3d:9'], true)
    expect(client.setLayerVisibility).toHaveBeenCalledTimes(2)
    expect(stack.layers.value.every((l) => l.visible)).toBe(true)
  })

  it('move 调整顺序后按逆序 beforeId 重建，地图内顺序与树一致', async () => {
    const client = makeClient()
    const stack = useLayerStack({ getClient: () => client, getOrigin: () => 'http://h' })
    stack.register([normalizeLayer(layer2d, '2d'), normalizeLayer(layer3d, '3d')])
    await stack.attach('2d:1', '/a.json')
    await stack.attach('t3d:9', '/3dtiles/x/tileset.json')
    client.calls.length = 0
    // 把三维图层移到最前
    await stack.move(1, 0)
    expect(stack.layers.value[0].id).toBe('t3d:9')
    const adds = client.calls.filter((c) => c.startsWith('add:'))
    // 逆序添加：先加数组末尾（2d:1），再加 t3d:9，并把 2d:1 作为 beforeId
    expect(adds).toEqual(['add:2d:1', 'add:t3d:9@2d:1'])
  })

  it('重建时恢复已勾选图层的可见性', async () => {
    const client = makeClient()
    const stack = useLayerStack({ getClient: () => client, getOrigin: () => 'http://h' })
    stack.register([normalizeLayer(layer2d, '2d'), normalizeLayer(layer3d, '3d')])
    await stack.attach('2d:1', '/a.json')
    await stack.attach('t3d:9', '/b.json')
    await stack.setVisible('t3d:9', true)
    client.calls.length = 0
    await stack.move(1, 0)
    expect(client.calls).toContain('vis:t3d:9:true')
  })
})
