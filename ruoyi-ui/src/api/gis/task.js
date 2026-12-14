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

/** 分页查询任务（API-402） */
export function listTaskPage(query) {
  return request({ url: '/gis/task/page', method: 'get', params: query })
}

/**
 * 任务日志尾部（API-403）。
 *
 * 按 taskId 返回最后 N 行（时间正序）。失败排查先看这个，
 * 再去容器 stdout 找全量——任务日志只落「关键节点」，不落逐要素流水。
 *
 * @param {number} taskId 任务 ID
 * @param {number} [limit] 尾部行数，默认 200，上限 2000
 * @returns {Promise} 日志行数组
 */
export function getTaskLog(taskId, limit) {
  return request({ url: '/gis/task/' + taskId + '/log', method: 'get', params: { limit } })
}

/** 取消任务（API-404） */
export function cancelTask(taskId) {
  return request({ url: '/gis/task/' + taskId + '/cancel', method: 'post' })
}

/** 重试任务（API-405） */
export function retryTask(taskId) {
  return request({ url: '/gis/task/' + taskId + '/retry', method: 'post' })
}