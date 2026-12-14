import request from '@/utils/request'

/**
 * 数据上图与三维转换接口（API-301 ~ API-309）。
 *
 * 依据：详细设计 §6.4 接口总表。分两类：
 *   - inspect 系列：同步只读，返回元信息给确认页用；
 *   - import / submit 系列：异步，返回 taskId 由任务中心轮询。
 */

/** 解析 SHP 元信息（API-301） */
export function inspectShp(data) {
  return request({ url: '/gis/shp/inspect', method: 'post', data })
}

/** SHP 上图入库（API-302） */
export function importShp(data) {
  return request({ url: '/gis/shp/import', method: 'post', data })
}

/** 解析 CAD 元信息（API-303） */
export function inspectCad(data) {
  return request({ url: '/gis/cad/inspect', method: 'post', data })
}

/** CAD 配准上图（API-304） */
export function importCad(data) {
  return request({ url: '/gis/cad/import', method: 'post', data })
}

/** 解析影像元信息（API-305） */
export function inspectRaster(data) {
  return request({ url: '/gis/raster/inspect', method: 'post', data })
}

/** 影像处理与发布（API-306） */
export function processRaster(data) {
  return request({ url: '/gis/raster/process', method: 'post', data })
}

/** OSGB 转 3D Tiles（API-307） */
export function convert3dTiles(data) {
  return request({ url: '/gis/3dtiles/convert', method: 'post', data })
}

/** BIM 转换（API-308） */
export function convertBim(data) {
  return request({ url: '/gis/bim/convert', method: 'post', data })
}

/** 地形瓦片生成（API-309） */
export function buildTerrain(data) {
  return request({ url: '/gis/terrain/build', method: 'post', data })
}