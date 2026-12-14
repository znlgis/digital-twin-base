import request from '@/utils/request'

/**
 * 成员接口（门户只读部分：成员台账 + 在线状态）。
 *
 * <p>成员增删改属于房主/管理动作，门户成员面板只展示。
 * 在线状态（E206）单独请求而随 WS 消息增量更新：首次进入房间时 WS 可能尚未就绪，
 * 先用接口取一份快照，避免面板空白。</p>
 */

/** 成员列表（E201） */
export function listMember(roomNo) {
  return request({ url: '/emg/room/' + roomNo + '/member', method: 'get' })
}

/** 在线状态与游标（E206） */
export function getPresence(roomNo) {
  return request({ url: '/emg/room/' + roomNo + '/presence', method: 'get' })
}
