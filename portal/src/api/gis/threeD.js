import request from '@/utils/request'

/**
 * 三维图层接口（门户只读：列表与可用性检查）。
 */

/** 三维图层列表（P206） */
export function list3DLayers() {
  return request({ url: '/gis/3d/layers', method: 'get' })
}

/**
 * 检查 3D Tiles 可加载性（P212）。
 *
 * 3D Tiles 最典型的故障是"白屏无提示"，加载前先查一次能把原因直接告诉用户。
 *
 * @param {string} layerCode 图层编码
 */
export function checkTileset(layerCode) {
  return request({ url: '/gis/3d/layers/' + encodeURIComponent(layerCode) + '/check', method: 'get' })
}
