import request from '@/utils/request'

/**
 * 图层与目录接口（门户只用只读部分）。
 *
 * 管理端的增删改接口一律不进门户：目录/图层的写操作属于管理动作，
 * 权限串也不在「地图用户」白名单里，前端即使写了也只会拿到 403。
 */

/**
 * 查询目录树（API-101）。
 *
 * <p>门户图层的分组完全来自管理端维护的目录树，不再由前端写死「二维/三维」两组。
 * 管理端拖拽排序目录与图层后，这里拿到的顺序即为门户树的顺序。</p>
 */
export function listCatalogTree() {
  return request({ url: '/gis/catalog/tree', method: 'get' })
}

/** 查询图层列表（API-105，服务端按当前用户过滤） */
export function listLayer(query) {
  return request({ url: '/gis/layer/page', method: 'get', params: query })
}

/** 查询图层详情（API-106） */
export function getLayer(layerId) {
  return request({ url: '/gis/layer/' + layerId, method: 'get' })
}

/** 查询图层有效服务地址（前端加数据用） */
export function listLayerServices(layerId) {
  return request({ url: '/gis/layer/' + layerId + '/services', method: 'get' })
}
