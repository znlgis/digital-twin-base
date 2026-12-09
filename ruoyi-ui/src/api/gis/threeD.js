import request from '@/utils/request'

/**
 * 三维图层接口（WBS-P202 / P206 / P212）。
 *
 * 依据：详细设计 §8.6（元数据登记）、§8.7 表 8-11（BIM 楼层）、
 * §12（三维加载失败的降级处置）。
 */

/** 三维图层列表（P206） */
export function list3DLayers() {
  return request({ url: '/gis/3d/layers', method: 'get' })
}

/**
 * 检查 3D Tiles 可加载性（P212）。
 *
 * 前端在加载前必须调用：3D Tiles 失败最典型的故障形态是"白屏无提示"，
 * 提前检查可以把原因直接告诉用户。
 *
 * @param {string} layerCode 图层编码
 */
export function checkTileset(layerCode) {
  return request({ url: '/gis/3d/layers/' + encodeURIComponent(layerCode) + '/check', method: 'get' })
}

/** 登记三维图层元数据（P202） */
export function register3DMetadata(layerId, data) {
  return request({ url: '/gis/3d/layers/' + layerId + '/metadata', method: 'put', data })
}

/** BIM 楼层列表（§8.7 表 8-11） */
export function listFloors(layerId) {
  return request({ url: '/gis/3d/layers/' + layerId + '/floors', method: 'get' })
}
