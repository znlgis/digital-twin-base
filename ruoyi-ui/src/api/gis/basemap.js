import request from '@/utils/request'

/**
 * 底图配置接口（管理端）。
 *
 * <p>底图此前完全是部署侧硬编码（deploy/basemap/style.json），现场换瓦片服务要改代码重新发版。
 * 这组接口把底图变成可管理数据；门户只读 default/list。</p>
 */

/** 查询底图列表（管理端看全部） */
export function listBasemaps(query) {
  return request({ url: '/gis/basemap/list', method: 'get', params: query })
}

/** 查询默认底图 */
export function getDefaultBasemap() {
  return request({ url: '/gis/basemap/default', method: 'get' })
}

/** 新增底图 */
export function addBasemap(data) {
  return request({ url: '/gis/basemap', method: 'post', data })
}

/** 修改底图 */
export function updateBasemap(data) {
  return request({ url: '/gis/basemap', method: 'put', data })
}

/** 删除底图 */
export function delBasemap(basemapId) {
  return request({ url: '/gis/basemap/' + basemapId, method: 'delete' })
}
