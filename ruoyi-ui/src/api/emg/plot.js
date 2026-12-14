import request from '@/utils/request'

/**
 * 标绘图形接口（API-E301 ~ E312，详设 §6.5 表 6-8）。
 *
 * <p>写接口全部按 roomNo + plotId 双键定位：plotId 由前端生成 UUID，重试不会重复落图
 * （重复由服务端 6104 挡），因此新增接口天然可重放，页面的「失败重试」不需要先查再建。</p>
 *
 * <p>update 必须带 versionNo：服务端用乐观锁，返回 6013 时响应体会带最新内容，
 * 页面据此直接渲染服务端版本，不用再发一次查询（详设 §8.4 表 8-4）。</p>
 */

/** 图形键集分页（E301） */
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

/** 批量调整层级（E307） */
export function setPlotZindex(roomNo, items) {
  return request({ url: '/emg/plot/' + roomNo + '/zindex', method: 'put', data: { items } })
}

/** 单图形授权（E308） */
export function setPlotPerm(roomNo, plotId, perms) {
  return request({ url: '/emg/plot/' + roomNo + '/' + plotId + '/perm', method: 'put', data: { perms } })
}

/** 批量授权（E309） */
export function setPlotBatchPerm(roomNo, data) {
  return request({ url: '/emg/plot/' + roomNo + '/batch/perm', method: 'post', data })
}

/** 卡片数据（E310） */
export function getPlotCard(roomNo, plotId) {
  return request({ url: '/emg/plot/' + roomNo + '/' + plotId + '/card', method: 'get' })
}

/**
 * 导入图形（E311，multipart）。
 *
 * <p>文件字段名固定为 file（后端 @RequestParam("file")）；用 FormData 时不能手写
 * Content-Type，浏览器要自己补 boundary，手写会让后端解析不到文件。</p>
 */
export function importPlots(roomNo, file) {
  const form = new FormData()
  form.append('file', file)
  return request({
    url: '/emg/plot/' + roomNo + '/import',
    method: 'post',
    data: form,
    headers: { 'Content-Type': 'multipart/form-data' }
  })
}

/** 导出图形（E312，返回任务号，异步下载） */
export function exportPlots(roomNo) {
  return request({ url: '/emg/plot/' + roomNo + '/export', method: 'get' })
}
