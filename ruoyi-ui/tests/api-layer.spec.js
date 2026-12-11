import { describe, it, expect, vi, beforeEach } from 'vitest'

/**
 * 管理端 GIS API 层契约。
 *
 * <p>为什么先测这一层：管理端此前 0 测试，「管理端改顺序 → 门户生效」这条链路
 * 完全靠人工点。而这条链路的起点就是这些函数——URL 或 method 写错，
 * 界面照常响应（mock 与后端都可能返回 200），只有真正接上后端才暴露。</p>
 *
 * <p>做法：mock `@/utils/request`，断言每个函数发出的 url / method / 参数形状。</p>
 */

// vi.mock 会被提升到 import 之前，若工厂里引用普通 const 会撞 "Cannot access before initialization"。
// vi.hoisted 把变量一起提升，这是 vitest 处理 mock 与 import 顺序的标准做法。
const { request } = vi.hoisted(() => ({ request: vi.fn(() => Promise.resolve({ data: null })) }))
vi.mock('@/utils/request', () => ({ default: request }))

import {
  listCatalogTree, addCatalog, updateCatalog, delCatalog,
  sortCatalogs, sortLayers, listLayer, getLayer,
  listLayerServices, addLayer, updateLayer, delLayer, updateLayerStatus
} from '@/api/gis/layer'

/**
 * 取最近一次 request 调用的参数。
 *
 * @returns {object} 请求配置
 */
function lastCall() {
  return request.mock.calls[request.mock.calls.length - 1][0]
}

describe('管理端图层/目录 API 契约', () => {
  beforeEach(() => request.mockClear())

  it('目录 CRUD：路径与 method 正确', () => {
    listCatalogTree()
    expect(lastCall()).toMatchObject({ url: '/gis/catalog/tree', method: 'get' })

    addCatalog({ catalogName: 'x' })
    expect(lastCall()).toMatchObject({ url: '/gis/catalog', method: 'post' })

    updateCatalog({ catalogId: 1 })
    expect(lastCall()).toMatchObject({ url: '/gis/catalog', method: 'put' })

    delCatalog(7)
    expect(lastCall()).toMatchObject({ url: '/gis/catalog/7', method: 'delete' })
  })

  it('批量排序接口：目录与图层各自的路径与请求体形状', () => {
    // 门户树的顺序完全由这两个接口决定；路径写错 = 排序静默失效
    sortCatalogs({ catalogIds: [3, 1], sortOrders: [0, 1] })
    expect(lastCall()).toMatchObject({
      url: '/gis/catalog/sort',
      method: 'put',
      data: { catalogIds: [3, 1], sortOrders: [0, 1] }
    })

    sortLayers({ layerIds: [5, 2], sortOrders: [0, 1] })
    expect(lastCall()).toMatchObject({
      url: '/gis/layer/sort',
      method: 'put',
      data: { layerIds: [5, 2], sortOrders: [0, 1] }
    })
  })

  it('图层读取：列表带 params，详情与服务地址按 id 拼路径', () => {
    listLayer({ catalogId: 2 })
    expect(lastCall()).toMatchObject({ url: '/gis/layer/page', method: 'get', params: { catalogId: 2 } })

    getLayer(11)
    expect(lastCall()).toMatchObject({ url: '/gis/layer/11', method: 'get' })

    listLayerServices(11)
    expect(lastCall()).toMatchObject({ url: '/gis/layer/11/services', method: 'get' })
  })

  it('图层写入：新增/修改/删除/启停', () => {
    addLayer({ layerName: 'x' })
    expect(lastCall()).toMatchObject({ url: '/gis/layer', method: 'post' })

    updateLayer({ layerId: 1 })
    expect(lastCall()).toMatchObject({ url: '/gis/layer', method: 'put' })

    delLayer(9)
    expect(lastCall()).toMatchObject({ url: '/gis/layer/9', method: 'delete' })

    updateLayerStatus(9, '1')
    expect(lastCall()).toMatchObject({ url: '/gis/layer/9/status', method: 'put', params: { status: '1' } })
  })
})
