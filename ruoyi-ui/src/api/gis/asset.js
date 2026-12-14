import request from '@/utils/request'

/**
 * 数据资产接口（API-205 ~ API-207）。
 *
 * 依据：详细设计 §6.6。资产是上传后的原始文件记录（SHP 包、DXF、影像、IFC、OSGB），
 * 与图层是「一文件多图层」的关系——同一个 SHP 包可以按图层分别导入成多条 gis_layer。
 */

/**
 * 分页查询资产（API-205）。
 *
 * @param {object} query assetName / assetType / pageNum / pageSize
 * @returns {Promise} 分页结果
 */
export function listAssetPage(query) {
  return request({ url: '/gis/asset/page', method: 'get', params: query })
}

/**
 * 资产详情（API-206）。
 *
 * @param {number} assetId 资产 ID
 * @returns {Promise} 资产
 */
export function getAsset(assetId) {
  return request({ url: '/gis/asset/' + assetId, method: 'get' })
}

/**
 * 删除资产（API-207）。
 *
 * 后端是逻辑删除：物理文件由清理任务按引用计数回收，
 * 所以删除后仍可能被既有图层引用，前端要提示这一点。
 *
 * @param {number} assetId 资产 ID
 * @returns {Promise} 结果
 */
export function delAsset(assetId) {
  return request({ url: '/gis/asset/' + assetId, method: 'delete' })
}

/**
 * 下载导出产物（API-610）。
 *
 * 导出文件在 gis.data.root/exports 下，不在 /profile 静态目录，
 * 必须由接口以流返回，所以这里用 blob 响应。
 *
 * @param {number} exportId 导出记录 ID
 * @returns {Promise} blob
 */
export function downloadExport(exportId) {
  return request({
    url: '/gis/print/export/' + exportId,
    method: 'get',
    responseType: 'blob'
  })
}
