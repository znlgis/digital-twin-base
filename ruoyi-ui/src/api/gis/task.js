import request from '@/utils/request'

/**
 * GIS 任务接口（API-401 ~ API-405）。
 *
 * 依据：详细设计 §6.8。所有异步操作（上图、转换、发布）统一通过任务机制，
 * 前端用 useTaskPoller 轮询进度。
 */

/** 查询任务详情（API-401） */
export function getTask(taskId) {
  return request({ url: '/gis/task/' + taskId, method: 'get' })
}

/** 新增任务（内部/调试用，正常由解析接口创建） */
export function addTask(data) {
  return request({ url: '/gis/task', method: 'post', data })
}

/** 取消任务（API-404） */
export function cancelTask(taskId) {
  return request({ url: '/gis/task/' + taskId + '/cancel', method: 'post' })
}

/** 重试任务（API-405） */
export function retryTask(taskId) {
  return request({ url: '/gis/task/' + taskId + '/retry', method: 'post' })
}
