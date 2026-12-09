import request from '@/utils/request'

/**
 * 空间检索接口（API-701 ~ API-710，WBS-P401）。
 *
 * 依据：详细设计表 6-7 与 §9.5。
 *
 * 注意超限语义：命中超过上限时后端返回 code=2017 且<b>不返回部分结果</b>
 * （代码 6-11 注释：「不返回部分结果，避免误判」）。
 * 前端必须把这个错误如实展示给用户，不能当成"就这么多"。
 */

/** 道路与地名检索（API-701） */
export function searchPlace(params) {
  return request({ url: '/gis/search/place', method: 'get', params })
}

/** 系统数据检索（API-702） */
export function searchBusiness(data) {
  return request({ url: '/gis/search/business', method: 'post', data })
}

/** 关键词模糊检索（API-703） */
export function searchFuzzy(params) {
  return request({ url: '/gis/search/fuzzy', method: 'get', params })
}

/** 行政区划统计（API-704） */
export function searchRegion(params) {
  return request({ url: '/gis/search/region', method: 'get', params })
}

/** 绘制范围检索（API-705） */
export function searchWithin(data) {
  return request({ url: '/gis/search/within', method: 'post', data })
}

/** 叠加关联检索（API-706） */
export function searchOverlay(data) {
  return request({ url: '/gis/search/overlay', method: 'post', data })
}

/** 缓冲区检索（API-707） */
export function searchBuffer(data) {
  return request({ url: '/gis/search/buffer', method: 'post', data })
}

/** 结果导出（API-708） */
export function exportSearch(data) {
  return request({ url: '/gis/search/export', method: 'post', data })
}

/** 结果转图层（API-709） */
export function searchToLayer(data) {
  return request({ url: '/gis/search/to-layer', method: 'post', data })
}

/** 行政区划树（API-710） */
export function regionTree(parentCode) {
  return request({ url: '/gis/search/region/tree', method: 'get', params: { parentCode } })
}
