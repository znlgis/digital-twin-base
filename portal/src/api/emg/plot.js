import request from '@/utils/request'

/**
 * 标绘接口（门户写操作的核心）。
 *
 * <p>门户只提供「会话内」的标绘写操作：新增、修改、删除、显隐、锁定、层级、卡片。
 * 导入导出与批量授权是管理/大屏动作，门户不暴露入口，因此这里也不提供函数——
 * 少一个函数就少一条被误用的路径。</p>
 */

/** 图形分页（E301） */
export function listPlot(roomNo, query) {
  return request({ url: '/emg/plot/' + roomNo + '/page', method: 'get', params: query })
}

/** 新增图形（E302） */
export function addPlot(roomNo, data) {
  return request({ url: '/emg/plot/' + roomNo, method: 'post', data })
}

/** 修改图形（E303，需 versionNo） */
export function updatePlot(roomNo, plotId, data) {
  return request({ url: '/emg/plot/' + roomNo + '/' + plotId, method: 'put', data })
}

/** 删除图形（E304） */
export function delPlot(roomNo, plotId) {
  return request({ url: '/emg/plot/' + roomNo + '/' + plotId, method: 'delete' })
}

/** 视图级显隐（E305） */
export function setPlotVisible(roomNo, plotId, visible) {
  return request({
    url: '/emg/plot/' + roomNo + '/' + plotId + '/visible',
    method: 'put',
    data: { visible }
  })
}

/** 锁定/解锁（E306） */
export function setPlotLock(roomNo, plotId, locked) {
  return request({
    url: '/emg/plot/' + roomNo + '/' + plotId + '/lock',
    method: 'put',
    data: { locked }
  })
}

/** 批量层级（E307） */
export function setPlotZindex(roomNo, items) {
  return request({ url: '/emg/plot/' + roomNo + '/zindex', method: 'put', data: { items } })
}

/** 卡片数据（E310） */
export function getPlotCard(roomNo, plotId) {
  return request({ url: '/emg/plot/' + roomNo + '/' + plotId + '/card', method: 'get' })
}
