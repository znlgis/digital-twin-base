import request from '@/utils/request'

/**
 * 留痕接口（门户时间轴与回放用）。
 *
 * <p>门户只读：E801 分页、E802 时间轴、E804 回放。导出与统计不在门户暴露，
 * 避免普通席位把整房间证据链批量拉走。</p>
 */

/** 留痕分页（E801） */
export function listPlotLog(roomNo, query) {
  return request({ url: '/emg/log/' + roomNo + '/page', method: 'get', params: query })
}

/** 时间轴（E802，afterSeq 增量） */
export function listTimeline(roomNo, params) {
  return request({ url: '/emg/log/' + roomNo + '/timeline', method: 'get', params })
}

/** 回放到指定序号（E804） */
export function replayLog(roomNo, params) {
  return request({ url: '/emg/log/' + roomNo + '/replay', method: 'get', params })
}
