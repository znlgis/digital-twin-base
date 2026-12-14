import request from '@/utils/request'

/**
 * 动作库与动作绑定接口（API-E401 ~ E406，详设 §6.6 表 6-11）。
 *
 * <p>绑定接口的路径挂在 plot 下而不是 action 下：动作绑定的主体是图形，
 * 同一图形最多 3 个动作且类型不重复，由图形聚合来保证。</p>
 *
 * <p>字段口径以 P4 的 EmgActionBindDto 为准：durationMs / loopCount / override，
 * 不是 params 里的 duration/loop。写错时服务端不会报错，而是静默用默认值 ——
 * 表现为「配了 5 秒，播放仍是 2 秒」。</p>
 */

/** 动作库分页（E401） */
export function listAction(query) {
  return request({ url: '/emg/action/page', method: 'get', params: query })
}

/** 新增动作（E402） */
export function addAction(data) {
  return request({ url: '/emg/action', method: 'post', data })
}

/** 修改动作（E403） */
export function updateAction(id, data) {
  return request({ url: '/emg/action/' + id, method: 'put', data })
}

/** 删除动作（E404，被引用时只能下线，服务端返回 6118） */
export function delAction(id) {
  return request({ url: '/emg/action/' + id, method: 'delete' })
}

/** 为图形绑定动作（E405） */
export function bindPlotAction(roomNo, plotId, data) {
  return request({ url: '/emg/plot/' + roomNo + '/' + plotId + '/action', method: 'post', data })
}

/** 解绑动作（E406，按 bindId） */
export function unbindPlotAction(roomNo, plotId, bindId) {
  return request({
    url: '/emg/plot/' + roomNo + '/' + plotId + '/action',
    method: 'delete',
    params: { bindId }
  })
}
