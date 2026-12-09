import request from '@/utils/request'

/** 查询图层目录树（API-101） */
export function listCatalogTree(query) {
  return request({ url: '/gis/catalog/tree', method: 'get', params: query })
}

/** 新增图层目录（API-102） */
export function addCatalog(data) {
  return request({ url: '/gis/catalog', method: 'post', data })
}

/** 修改图层目录（API-103） */
export function updateCatalog(data) {
  return request({ url: '/gis/catalog', method: 'put', data })
}

/** 删除图层目录（API-104） */
export function delCatalog(id) {
  return request({ url: '/gis/catalog/' + id, method: 'delete' })
}
