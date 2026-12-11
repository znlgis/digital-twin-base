/**
 * 管理端 /prod-api/** 接口桩。
 *
 * 为什么 mock 后端：
 *   1. 用例要证明的是「管理端对后端契约的消费方式」—— 点 ↑↓ 之后提交的 sortOrders
 *      是否连续、目录拖拽是否命中 /gis/catalog/sort。真实后端每次返回的数据不同，
 *      断言会退化成抽查；
 *   2. CI 与离线机器上没有 8080 的 Spring 服务。
 *
 * 响应体一律遵循 RuoYi 的 {code,msg,data}；getRouters 返回的菜单结构与后端
 * SysMenu → RouterVo 一致（component 是字符串，前端用 loadView 解析）。
 */
import { TOKEN_VALUE } from '../constants.js'

/** /getInfo：管理员身份 + GIS 权限串 */
export const PROFILE = {
  user: { userId: 1, userName: 'admin', nickName: '管理员', avatar: '' },
  roles: ['admin'],
  permissions: [
    'gis:layer:list', 'gis:layer:query', 'gis:layer:add', 'gis:layer:edit', 'gis:layer:remove',
    'gis:catalog:list', 'gis:catalog:add', 'gis:catalog:edit', 'gis:catalog:remove',
    'gis:basemap:list', 'gis:basemap:add', 'gis:basemap:edit', 'gis:basemap:remove'
  ]
}

/** 目录树（API-101）：两级嵌套，含一个空目录 */
export const CATALOGS = [
  { catalogId: 1, parentId: 0, catalogName: '测试目录', catalogCode: 'test_catalog', sortOrder: 0, children: [] },
  {
    catalogId: 4,
    parentId: 0,
    catalogName: '专题数据',
    catalogCode: 'theme_data',
    sortOrder: 1,
    children: [
      { catalogId: 5, parentId: 4, catalogName: '地下管线', catalogCode: 'theme_pipeline', sortOrder: 0, children: [] }
    ]
  }
]

/** 图层列表（API-105）：二维 + 三维混排，sortOrder 连续 */
export const LAYERS = [
  { layerId: 11, catalogId: 1, layerName: '行政区划', layerCode: 'adm_district', layerType: 'VECTOR', geometryType: 'POLYGON', srid: 4490, featureCount: 3, isPublic: '1', status: '0', sortOrder: 0 },
  { layerId: 12, catalogId: 1, layerName: 'POI 兴趣点', layerCode: 'poi', layerType: 'VECTOR', geometryType: 'POINT', srid: 4490, featureCount: 10, isPublic: '1', status: '0', sortOrder: 1 },
  { layerId: 21, catalogId: 1, layerName: '倾斜摄影', layerCode: 'demo_osgb', layerType: 'OSGB', srid: 4490, featureCount: 0, isPublic: '0', status: '0', sortOrder: 2 }
]

/** 底图列表 */
export const BASEMAPS = [
  { basemapId: 1, basemapName: '内网底图', basemapType: 'STYLE', urlTemplate: '/basemap/style.json', minZoom: 3, maxZoom: 18, isDefault: '1', status: '0', sortOrder: 0 }
]

/** 菜单（/getRouters）：GIS 底图管理 → 图层管理 / 底图管理 */
export const ROUTERS = [
  {
    name: 'Gis',
    path: '/gis',
    hidden: false,
    redirect: 'noRedirect',
    component: 'Layout',
    alwaysShow: true,
    meta: { title: 'GIS 底图管理', icon: 'chart' },
    children: [
      { name: 'GisLayer', path: 'layer', component: 'gis/layer/index', meta: { title: '图层管理', icon: 'tree' } },
      { name: 'GisBasemap', path: 'basemap', component: 'gis/basemap/index', meta: { title: '底图管理', icon: 'picture' } }
    ]
  }
]

/**
 * 成功响应简写。
 *
 * @param {*} data 响应数据
 * @returns {object} 响应
 */
function ok(data) {
  return { status: 200, body: { code: 200, msg: '操作成功', data } }
}

/**
 * 按路径分发桩响应。
 *
 * @param {string} path 去掉 base 前缀后的路径
 * @param {string} method HTTP 方法
 * @param {object} state 用例可读的状态（记录排序请求体）
 * @returns {object} 响应
 */
function resolve(path, method, state) {
  if (path === '/login' && method === 'POST') {
    return { status: 200, body: { code: 200, msg: '操作成功', token: TOKEN_VALUE } }
  }
  if (path === '/getInfo') {
    return { status: 200, body: { code: 200, msg: '操作成功', ...PROFILE } }
  }
  if (path === '/getRouters') {
    return ok(ROUTERS)
  }
  if (path === '/captchaImage') {
    // 关掉验证码：用例不 OCR 图片
    return { status: 200, body: { code: 200, captchaEnabled: false } }
  }
  if (path === '/gis/catalog/tree') {
    return ok(CATALOGS)
  }
  if (path === '/gis/layer/page') {
    return ok(LAYERS)
  }
  if (path === '/gis/layer/sort' && method === 'PUT') {
    state.layerSort = state.lastBody ? JSON.parse(state.lastBody) : null
    return ok(null)
  }
  if (path === '/gis/catalog/sort' && method === 'PUT') {
    state.catalogSort = state.lastBody ? JSON.parse(state.lastBody) : null
    return ok(null)
  }
  if (path === '/gis/basemap/list') {
    return ok(BASEMAPS)
  }
  if (/^\/gis\/3d\/layers\/[^/]+\/check$/.test(path)) {
    return ok({ available: true, tileCount: 1, contentCount: 1, errors: [], warnings: [] })
  }
  if (path === '/gis/3d/layers') {
    return ok(LAYERS.filter((l) => l.layerType === 'OSGB'))
  }
  if (/^\/gis\/layer\/\d+\/services$/.test(path)) {
    return ok(['/tile/pg-tileserv/adm_district/{z}/{x}/{y}.pbf'])
  }
  // 未登记的接口给空成功响应，避免把用例带成网络错误
  return ok(null)
}

/**
 * 安装 /prod-api/** 接口桩。
 *
 * @param {import('@playwright/test').Page} page 页面
 * @returns {Promise<object>} { state, calls, countTo }
 */
export async function installApiMock(page) {
  const state = { layerSort: null, catalogSort: null, lastBody: null }
  const calls = []

  await page.route('**/prod-api/**', async (route) => {
    const request = route.request()
    const url = new URL(request.url())
    const path = url.pathname.replace(/^\/prod-api/, '')
    const body = request.postData()
    state.lastBody = body
    calls.push({ method: request.method(), path, body, query: url.search })
    const response = resolve(path, request.method(), state)
    await route.fulfill({
      status: response.status || 200,
      contentType: 'application/json; charset=utf-8',
      body: JSON.stringify(response.body)
    })
  })

  return {
    state,
    calls,
    countTo(path) {
      return calls.filter((c) => c.path === path).length
    }
  }
}
