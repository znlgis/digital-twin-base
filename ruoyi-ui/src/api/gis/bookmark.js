import request from '@/utils/request'

/**
 * 地图书签接口（API-601 ~ API-605，§6.10）。
 *
 * 书签保存视图状态 JSON，与地图工程文件结构兼容。
 */

/** 分页查询书签（API-601） */
export function listBookmark(query) {
  return request({ url: '/gis/bookmark/page', method: 'get', params: query })
}

/** 查询书签详情（API-602） */
export function getBookmark(bookmarkId) {
  return request({ url: '/gis/bookmark/' + bookmarkId, method: 'get' })
}

/** 新增书签（API-603） */
export function addBookmark(data) {
  return request({ url: '/gis/bookmark', method: 'post', data })
}

/** 修改书签（API-604） */
export function updateBookmark(data) {
  return request({ url: '/gis/bookmark', method: 'put', data })
}

/** 删除书签（API-605） */
export function delBookmark(bookmarkId) {
  return request({ url: '/gis/bookmark/' + bookmarkId, method: 'delete' })
}
