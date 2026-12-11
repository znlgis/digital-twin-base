/**
 * /api/** 接口桩。
 *
 * 为什么必须拦截真实后端：
 *   1. 用例要证明的是「门户对后端契约的消费方式」——相对服务地址补全成绝对地址、
 *      2017 超限如实提示、书签 viewState 结构——真实后端每次返回的数据不一定相同，
 *      断言会退化成抽查；
 *   2. 10 连跑要求零重试，而 CI 与离线交付机上根本没有 8080 的 Spring 服务。
 *
 * 响应体一律遵循 RuoYi 的 {code,msg,data}。2017 按 GisExceptionHandler 的真实行为返回
 * HTTP 422 + body {code:2017}：GisErrorCode.SEARCH_OVERFLOW 定义的 httpStatus 就是 422
 * （见 ruoyi/ruoyi-gis/src/main/java/com/ruoyi/gis/common/GisErrorCode.java:76）。
 */
import { TOKEN_VALUE } from '../constants.js'

/** /getInfo：gis_viewer 是门户普通用户角色，个人中心据此显示「地图用户」 */
export const PROFILE = {
  user: { userId: 1001, userName: 'portal', nickName: '门户用户', avatar: '' },
  roles: ['gis_viewer'],
  permissions: ['gis:search:query', 'gis:search:export', 'gis:bookmark:list']
}

/**
 * 目录树（API-101）：覆盖两级与三级嵌套。
 *
 * <p>「专题数据 → 地下管线 → 图层」是刻意留的三级结构：门户的分组是递归渲染的，
 * 只有两级时递归退化成了循环，测不出「多级嵌套」这条路径。</p>
 */
export const CATALOGS = [
  { catalogId: 1, catalogName: '基础地理', children: [] },
  { catalogId: 2, catalogName: '公共设施', children: [] },
  {
    catalogId: 3,
    catalogName: '专题数据',
    children: [{ catalogId: 4, catalogName: '地下管线', children: [] }]
  }
]

/** 图层列表（API-105） */
export const LAYERS = [
  { layerId: 11, catalogId: 1, layerName: '行政区划', layerCode: 'adm_district', layerType: 'MVT', crs: 'EPSG:3857' },
  { layerId: 12, catalogId: 2, layerName: 'POI 兴趣点', layerCode: 'poi', layerType: 'MVT', crs: 'EPSG:3857' },
  // 挂在三级目录（专题数据 → 地下管线）下：验证门户递归渲染多级分组
  { layerId: 13, catalogId: 4, layerName: '给水管线', layerCode: 'water_pipe', layerType: 'MVT', crs: 'EPSG:3857' }
]

/**
 * 图层服务地址：故意返回站内相对路径 + {z}/{x}/{y} 模板，
 * 同时检验门户的「补全为绝对地址」与「不得把占位符百分号编码」两条行为。
 */
export const LAYER_SERVICES = {
  11: ['/tile/pg-tileserv/adm_district/{z}/{x}/{y}.pbf'],
  12: ['/tile/pg-tileserv/poi/{z}/{x}/{y}.pbf']
}

/**
 * 三维图层列表（P206）。
 *
 * <p>带 catalogId 是刻意的：门户的树按管理端目录分组，二维与三维可以同目录共存
 * （维度用 3D 徽标表达），E2E 需要覆盖这种混合目录，否则「把三维单独分一组」
 * 的老实现回归了也发现不了。</p>
 */
export const THREE_D_LAYERS = [
  { layerId: 21, catalogId: 1, layerName: '佛山市倾斜摄影', layerType: 'OSGB', layerCode: 'fs_osgb', crs: 'EPSG:4490' },
  { layerId: 22, catalogId: 2, layerName: '轨道交通 BIM', layerType: 'BIM', layerCode: 'rail_bim', crs: 'EPSG:3857' }
]

/** 地名检索正常响应（用例可以用 state.searchPlace 换成 2017 超限） */
export const PLACE_SEARCH_OK = {
  status: 200,
  body: {
    code: 200,
    msg: '操作成功',
    data: {
      total: 2,
      items: [
        { name: '季华路', place_type: 'road', lon: 113.1212, lat: 23.0241 },
        { name: '季华公园', place_type: 'place', lon: 113.131, lat: 23.018 }
      ]
    }
  }
}

/** 成功响应的简写 */
function ok(data) {
  return { status: 200, body: { code: 200, msg: '操作成功', data } }
}

/**
 * 按路径分发桩响应。
 *
 * @param {string} path 去掉 /api 前缀的路径
 * @param {string} method HTTP 方法
 * @param {import('@playwright/test').Request} request 请求对象
 * @param {object} state 可被用例替换的响应
 * @param {object[]} bookmarkPosts 书签 POST 请求体收集器
 * @returns {{status:number, body:object}} 响应
 */
function resolve(path, method, request, state, bookmarkPosts) {
  if (path === '/login' && method === 'POST') {
    return { status: 200, body: { code: 200, msg: '操作成功', token: TOKEN_VALUE } }
  }
  if (path === '/logout') {
    return ok(null)
  }
  if (path === '/getInfo') {
    return { status: 200, body: { code: 200, msg: '操作成功', ...PROFILE } }
  }
  if (path === '/captchaImage') {
    // 关闭验证码：登录表单只留账号密码，用例不依赖图片 OCR
    return { status: 200, body: { code: 200, captchaEnabled: false } }
  }
  if (path === '/system/user/profile') {
    return ok({ user: PROFILE.user })
  }
  if (path === '/gis/catalog/tree') {
    return ok(CATALOGS)
  }
  if (path === '/gis/layer/page') {
    return ok(LAYERS)
  }
  const services = path.match(/^\/gis\/layer\/(\d+)\/services$/)
  if (services) {
    return ok(LAYER_SERVICES[services[1]] || [])
  }
  if (path === '/gis/bookmark/page') {
    return ok({ rows: [], total: 0 })
  }
  if (path === '/gis/bookmark' && method === 'POST') {
    bookmarkPosts.push(request.postDataJSON())
    return ok(null)
  }
  if (path === '/gis/search/place') {
    return state.searchPlace
  }
  if (path === '/gis/3d/layers') {
    return ok(THREE_D_LAYERS)
  }
  if (/^\/gis\/3d\/layers\/[^/]+\/check$/.test(path)) {
    // 契约字段是 available（不是 ok）：门户按 available 决定是否把三维图层交给 GeoLibre，
    // mock 用错字段会让三维图层恒被判不可用，「全选」因此少两个图层。
    return ok({ available: true, tileCount: 1, contentCount: 1, errors: [], warnings: [] })
  }
  // 未登记的接口给空成功响应：与本套件无关的接口不应把用例带成网络错误
  return ok(null)
}

/**
 * 安装 /api/** 接口桩。
 *
 * @param {import('@playwright/test').Page} page 页面
 * @returns {Promise<object>} { state, calls, bookmarkPosts, countTo }
 */
export async function installApiMock(page) {
  /** 可替换的单接口响应，供用例构造 2017 等异常分支 */
  const state = { searchPlace: PLACE_SEARCH_OK }
  /** 全部请求流水，用例据此断言「勾选图层确实请求了 /services」 */
  const calls = []
  /** 书签 POST 请求体，用例据此断言 viewState 结构 */
  const bookmarkPosts = []

  await page.route('**/api/**', async (route) => {
    const request = route.request()
    const url = new URL(request.url())
    const path = url.pathname.replace(/^\/api/, '')
    calls.push({
      method: request.method(),
      path,
      query: url.search,
      postData: request.postData()
    })

    const response = resolve(path, request.method(), request, state, bookmarkPosts)
    await route.fulfill({
      status: response.status || 200,
      contentType: 'application/json; charset=utf-8',
      body: JSON.stringify(response.body)
    })
  })

  return {
    state,
    calls,
    bookmarkPosts,
    /** 某路径的请求次数 */
    countTo(path) {
      return calls.filter((c) => c.path === path).length
    }
  }
}
