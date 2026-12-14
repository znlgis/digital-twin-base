import request from '@/utils/request'

/**
 * 留痕与回放接口（API-E801 ~ E806，详设 §6.9 表 6-17）。
 *
 * <p>留痕只增不改：页面永远只读，没有任何 update/delete 函数——
 * 这不是遗漏，而是接口契约本身不提供写入口，审计可信就靠这一点。</p>
 */

/** 留痕分页（E801） */
export function listPlotLog(roomNo, query) {
  return request({ url: '/emg/log/' + roomNo + '/page', method: 'get', params: query })
}

/** 时间轴（E802，afterSeq 增量拉取） */
export function listTimeline(roomNo, params) {
  return request({ url: '/emg/log/' + roomNo + '/timeline', method: 'get', params })
}

/** 单条详情（E803） */
export function getPlotLog(roomNo, logId) {
  return request({ url: '/emg/log/' + roomNo + '/' + logId, method: 'get' })
}

/** 回放到指定序号（E804，单次 ≤500 条） */
export function replayLog(roomNo, params) {
  return request({ url: '/emg/log/' + roomNo + '/replay', method: 'get', params })
}

/** 导出（E805，任务式；这里直接取流，后端按导出记录返回） */
export function exportLog(roomNo, params) {
  return request({ url: '/emg/log/' + roomNo + '/export', method: 'get', params, responseType: 'blob' })
}

/** 统计（E806） */
export function getLogStat(roomNo, params) {
  return request({ url: '/emg/log/' + roomNo + '/stat', method: 'get', params })
}
