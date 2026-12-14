import request from '@/utils/request'

/**
 * 模板库接口（API-E601 ~ E610，详设 §6.7 表 6-13）。
 *
 * <p>字段口径以 P4 的 VO 为准（联调时核对过）：
 *   - 文本模板与卡片模板的显示名是 tplName（不是 templateName）；
 *   - 卡片模板的跳转地址字段是 jumpUrlTpl（模板串，渲染时再替换占位符）；
 *   - 事件模板的图标分类是单值 iconCategoryId（详设写「勾选常用分类」，实际数据模型为单分类）。
 * 这三处按详设字面写会导致列表整列为空且保存后不生效。</p>
 */

/** 事件模板分页（E601） */
export function listRoomTemplate(query) {
  return request({ url: '/emg/template/room/page', method: 'get', params: query })
}

/** 新建事件模板（E602） */
export function addRoomTemplate(data) {
  return request({ url: '/emg/template/room', method: 'post', data })
}

/** 更新事件模板（E603） */
export function updateRoomTemplate(id, data) {
  return request({ url: '/emg/template/room/' + id, method: 'put', data })
}

/** 删除事件模板（E604，系统预置不可删，只能停用） */
export function delRoomTemplate(id) {
  return request({ url: '/emg/template/room/' + id, method: 'delete' })
}

/** 文本模板分页（E605） */
export function listTextTemplate(query) {
  return request({ url: '/emg/template/text/page', method: 'get', params: query })
}

/** 新增或更新文本模板（E606，按 textTplId 有无决定语义） */
export function saveTextTemplate(data) {
  return request({ url: '/emg/template/text', method: 'post', data })
}

/** 卡片模板分页（E607） */
export function listCardTemplate(query) {
  return request({ url: '/emg/template/card/page', method: 'get', params: query })
}

/** 新增或更新卡片模板（E608，按 cardTplId 有无决定语义） */
export function saveCardTemplate(data) {
  return request({ url: '/emg/template/card', method: 'post', data })
}

/**
 * 模板应用到房间（E609）。
 *
 * <p>幂等：重复应用同一模板时已存在的同名图元与图层不重复创建，
 * 响应带 skippedCount，因此页面可以放心提供「重新应用」。</p>
 */
export function applyTemplate(data) {
  return request({ url: '/emg/template/apply', method: 'post', data })
}

/** 应用预览（E610）。roomNo 必填：预览要按房间现有图元算「已存在数量」 */
export function previewTemplateApply(roomNo, templateId) {
  return request({ url: '/emg/template/apply/preview', method: 'get', params: { roomNo, templateId } })
}
