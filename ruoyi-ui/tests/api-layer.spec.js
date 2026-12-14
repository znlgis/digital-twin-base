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
import {
  inspectShp, importShp, inspectCad, importCad,
  inspectRaster, processRaster, convert3dTiles, convertBim, buildTerrain
} from '@/api/gis/import'
import { listAssetPage, getAsset, delAsset, downloadExport } from '@/api/gis/asset'
import { getTaskLog } from '@/api/gis/task'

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
/**
 * 数据上图与资产 API 契约（P1 新增）。
 *
 * <p>为什么这批要单独测：这 12 个函数对应的是「用户点了上传/删除以后到底打哪个接口」，
 * 而它们的后端端点全是本次新写的。URL 写错时前端不会报错、界面照常关闭抽屉，
 * 只有真的有人在验收环境点一次才会发现 404。
 */
describe('管理端数据上图与资产 API 契约', () => {
  beforeEach(() => request.mockClear())

  it('上图解析接口：六个端点各自独立，不能串用', () => {
    inspectShp({ assetId: 1 })
    expect(lastCall()).toMatchObject({ url: '/gis/shp/inspect', method: 'post' })

    inspectCad({ assetId: 1 })
    expect(lastCall()).toMatchObject({ url: '/gis/cad/inspect', method: 'post' })

    inspectRaster({ assetId: 1 })
    expect(lastCall()).toMatchObject({ url: '/gis/raster/inspect', method: 'post' })
  })

  it('上图提交接口：SHP/CAD 带 targetTable，影像带 layerCode', () => {
    importShp({ srcPath: '/tmp/a.shp', targetTable: 'lyr_a' })
    expect(lastCall()).toMatchObject({ url: '/gis/shp/import', method: 'post' })

    importCad({ srcPath: '/tmp/a.dxf', targetTable: 'lyr_b' })
    expect(lastCall()).toMatchObject({ url: '/gis/cad/import', method: 'post' })

    processRaster({ srcPath: '/tmp/a.tif', layerCode: 'l_ortho' })
    expect(lastCall()).toMatchObject({ url: '/gis/raster/process', method: 'post' })
  })

  it('三维转换接口：3dtiles / bim / terrain 三条路径', () => {
    convert3dTiles({ assetId: 1, layerCode: 'l_osgb' })
    expect(lastCall()).toMatchObject({ url: '/gis/3dtiles/convert', method: 'post' })

    convertBim({ assetId: 2, layerCode: 'l_bim' })
    expect(lastCall()).toMatchObject({ url: '/gis/bim/convert', method: 'post' })

    buildTerrain({ srcPath: '/tmp/dem.tif' })
    expect(lastCall()).toMatchObject({ url: '/gis/terrain/build', method: 'post' })
  })

  it('资产分页/详情/删除：路径按 id 拼接', () => {
    listAssetPage({ pageNum: 1 })
    expect(lastCall()).toMatchObject({ url: '/gis/asset/page', method: 'get', params: { pageNum: 1 } })

    getAsset(5)
    expect(lastCall()).toMatchObject({ url: '/gis/asset/5', method: 'get' })

    delAsset(5)
    expect(lastCall()).toMatchObject({ url: '/gis/asset/5', method: 'delete' })
  })

  it('导出下载必须声明 responseType=blob，否则二进制会被当 JSON 解析', () => {
    downloadExport(9)
    expect(lastCall()).toMatchObject({ url: '/gis/print/export/9', method: 'get', responseType: 'blob' })
  })

  it('任务日志接口带 limit 参数（尾部行数）', () => {
    getTaskLog(42, 200)
    expect(lastCall()).toMatchObject({ url: '/gis/task/42/log', method: 'get', params: { limit: 200 } })
  })
})
