/**
 * 书签视图状态处理（纯函数）。
 *
 * 书签的 viewState 在数据库里是 JSON 字符串；历史数据可能为空、可能是旧结构，
 * 恢复时要能降级而不是整页报错。抽成纯函数便于覆盖这些分支。
 */

/**
 * 解析书签的 viewState。
 *
 * @param {string|object|null} raw 数据库字段
 * @returns {object} 视图对象；无法解析时返回空对象
 */
export function parseViewState(raw) {
  if (!raw) {
    return {}
  }
  if (typeof raw === 'object') {
    return raw
  }
  if (typeof raw !== 'string') {
    return {}
  }
  try {
    const parsed = JSON.parse(raw)
    return parsed && typeof parsed === 'object' ? parsed : {}
  } catch (e) {
    return {}
  }
}

/**
 * 判断视图对象是否可用于 setView。
 *
 * @param {object} view 视图对象
 * @returns {boolean} 是否可恢复
 */
export function hasUsableView(view) {
  if (!view || typeof view !== 'object') {
    return false
  }
  if (Array.isArray(view.center) && view.center.length >= 2) {
    return true
  }
  return Array.isArray(view.bbox) && view.bbox.length === 4
}

/**
 * 生成保存用的视图载荷。
 *
 * embed 的 getViewport() 返回 { center, zoom, bearing, pitch, bbox }；
 * 这里统一成工程文件结构，多余字段不落库。
 *
 * @param {object} viewport getViewport 返回值
 * @returns {object} 可序列化的视图
 */
export function toViewStatePayload(viewport) {
  const v = viewport && typeof viewport === 'object' ? viewport : {}
  const state = {}
  if (Array.isArray(v.center)) state.center = v.center
  if (typeof v.zoom === 'number') state.zoom = v.zoom
  if (typeof v.bearing === 'number') state.bearing = v.bearing
  if (typeof v.pitch === 'number') state.pitch = v.pitch
  if (Array.isArray(v.bbox)) state.bbox = v.bbox
  return state
}

/**
 * 可见性文案。
 *
 * @param {string} scope 0 私有 / 1 部门 / 2 公开
 * @returns {string} 文案
 */
export function scopeText(scope) {
  return { '0': '私有', '1': '部门可见', '2': '公开' }[scope] || '私有'
}

/**
 * 可见性标签类型。
 *
 * @param {string} scope 可见性
 * @returns {string} el-tag type
 */
export function scopeTagType(scope) {
  return { '0': 'info', '1': 'warning', '2': 'success' }[scope] || 'info'
}
