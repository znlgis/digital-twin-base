import request from '@/utils/request'

/**
 * 动作库与绑定（门户只用到「读动作库 + 给图形绑定/解绑」）。
 *
 * <p>动作库的增删改在管理端；门户绑定动作用 emg:action:add / remove 权限串，
 * 与成员权限档无关，接口层会按房间成员权限再判一次。</p>
 */

/** 动作库分页（E401） */
export function listAction(query) {
  return request({ url: '/emg/action/page', method: 'get', params: query })
}

/** 为图形绑定动作（E405） */
export function bindPlotAction(roomNo, plotId, data) {
  return request({ url: '/emg/plot/' + roomNo + '/' + plotId + '/action', method: 'post', data })
}

/** 解绑动作（E406） */
export function unbindPlotAction(roomNo, plotId, bindId) {
  return request({
    url: '/emg/plot/' + roomNo + '/' + plotId + '/action',
    method: 'delete',
    params: { bindId }
  })
}
