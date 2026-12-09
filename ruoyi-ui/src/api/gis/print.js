import request from '@/utils/request'

/**
 * 出图与导出归档接口（P311，§6.10）。
 *
 * 出图分两步：前端由地图应用合成图像，后端只负责归档与下载。
 */

/** 分页查询出图模板 */
export function listPrintTemplate(query) {
  return request({ url: '/gis/print/template/page', method: 'get', params: query })
}

/** 新增出图模板 */
export function addPrintTemplate(data) {
  return request({ url: '/gis/print/template', method: 'post', data })
}

/** 修改出图模板 */
export function updatePrintTemplate(data) {
  return request({ url: '/gis/print/template', method: 'put', data })
}

/** 删除出图模板 */
export function delPrintTemplate(templateId) {
  return request({ url: '/gis/print/template/' + templateId, method: 'delete' })
}

/**
 * 归档前端已合成的图像。
 *
 * @param {object} data { fileName, base64Data, paramsJson }
 */
export function archivePrint(data) {
  return request({ url: '/gis/print/archive', method: 'post', data })
}

/** 分页查询导出记录 */
export function listExportRecord(query) {
  return request({ url: '/gis/print/export/page', method: 'get', params: query })
}
