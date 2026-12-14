import request from '@/utils/request'

/**
 * 模板只读接口（门户用到卡片模板与模板应用预览）。
 *
 * <p>字段口径以 P4 的 VO 为准：卡片模板显示名 tplName、跳转模板串 jumpUrlTpl；
 * 应用预览必须带 roomNo（服务端据此计算「已存在数量」）。</p>
 */

/** 卡片模板分页（E607） */
export function listCardTemplate(query) {
  return request({ url: '/emg/template/card/page', method: 'get', params: query })
}

/** 模板应用预览（E610） */
export function previewTemplateApply(roomNo, templateId) {
  return request({ url: '/emg/template/apply/preview', method: 'get', params: { roomNo, templateId } })
}
