import request from '@/utils/request'

/**
 * 图标库只读接口（门户标绘面板用）。
 *
 * <p>门户不提供图标维护入口，只浏览与检索；上传/删除属符号管理员职责，
 * 对应权限串也不在门户角色白名单内。</p>
 */

/** 分类树（E501） */
export function listIconCatalogTree() {
  return request({ url: '/emg/icon/catalog/tree', method: 'get' })
}

/** 图标分页（E502） */
export function listIcon(query) {
  return request({ url: '/emg/icon/page', method: 'get', params: query })
}

/** 关键词检索（E506） */
export function searchIcon(params) {
  return request({ url: '/emg/icon/search', method: 'get', params })
}

/** 图标文件地址（E508） */
export function iconFileUrl(id) {
  const base = import.meta.env.DEV ? '/dev-api' : '/api'
  return base + '/emg/icon/' + id + '/file'
}
