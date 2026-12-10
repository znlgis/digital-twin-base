import request from '@/utils/request'

/**
 * 空间检索接口（门户开放的五类检索 + 导出）。
 *
 * 注意超限语义：命中超过上限时后端返回 code=2017 且不返回部分结果，
 * 页面必须如实提示（见 utils/searchResult.js 的 classifySearchError）。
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

/** 绘制范围检索（API-705） */
export function searchWithin(data) {
  return request({ url: '/gis/search/within', method: 'post', data })
}

/** 缓冲区检索（API-707） */
export function searchBuffer(data) {
  return request({ url: '/gis/search/buffer', method: 'post', data })
}

/** 结果导出（API-708） */
export function exportSearch(data) {
  return request({ url: '/gis/search/export', method: 'post', data })
}
