import request from '@/utils/request'

/**
 * 地图书签接口（API-601 ~ API-605）。
 *
 * 书签是用户的个人视图记录，不属于图层数据，因此门户可以增删改；
 * 后端按 scopeType 与当前用户过滤可见范围，前端不做二次裁剪。
 */

/** 分页查询书签（API-601） */
export function listBookmark(query) {
  return request({ url: '/gis/bookmark/page', method: 'get', params: query })
}

/** 新增书签（API-603） */
export function addBookmark(data) {
  return request({ url: '/gis/bookmark', method: 'post', data })
}

/** 删除书签（API-605） */
export function delBookmark(bookmarkId) {
  return request({ url: '/gis/bookmark/' + bookmarkId, method: 'delete' })
}
