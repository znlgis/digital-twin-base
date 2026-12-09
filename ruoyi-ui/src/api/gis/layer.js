import request from '@/utils/request'

/**
 * GIS 图层与目录接口（API-101 ~ API-113）。
 *
 * 依据：详细设计 §6.5。
 */

/** 查询目录树（API-101） */
export function listCatalogTree() {
  return request({ url: '/gis/catalog/tree', method: 'get' })
}

/** 新增目录（API-102） */
export function addCatalog(data) {
  return request({ url: '/gis/catalog', method: 'post', data })
}

/** 修改目录（API-103） */
export function updateCatalog(data) {
  return request({ url: '/gis/catalog', method: 'put', data })
}

/** 删除目录（API-104） */
export function delCatalog(catalogId) {
  return request({ url: '/gis/catalog/' + catalogId, method: 'delete' })
}

/** 查询图层列表（API-105） */
export function listLayer(query) {
  return request({ url: '/gis/layer/page', method: 'get', params: query })
}

/** 查询图层详情（API-106） */
export function getLayer(layerId) {
  return request({ url: '/gis/layer/' + layerId, method: 'get' })
}

/** 查询图层有效服务地址 */
export function listLayerServices(layerId) {
  return request({ url: '/gis/layer/' + layerId + '/services', method: 'get' })
}

/** 新增图层（API-107） */
export function addLayer(data) {
  return request({ url: '/gis/layer', method: 'post', data })
}

/** 修改图层（API-108） */
export function updateLayer(data) {
  return request({ url: '/gis/layer', method: 'put', data })
}

/** 删除图层（API-109） */
export function delLayer(layerId) {
  return request({ url: '/gis/layer/' + layerId, method: 'delete' })
}

/** 启用/停用图层（API-112） */
export function updateLayerStatus(layerId, status) {
  return request({ url: '/gis/layer/' + layerId + '/status', method: 'put', params: { status } })
}
