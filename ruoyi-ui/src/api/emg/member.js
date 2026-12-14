import request from '@/utils/request'

/**
 * 房间成员接口（API-E201 ~ E206，详设 §6.4 表 6-6）。
 *
 * <p>成员管理与在线状态是两件事：E201 返回成员台账（含离线成员），E206 只返回在线人数
 * 与游标。页面把两者分开请求，避免「有人掉线就整张成员表重绘」造成的闪烁。</p>
 */

/** 成员列表（E201） */
export function listMember(roomNo) {
  return request({ url: '/emg/room/' + roomNo + '/member', method: 'get' })
}

/** 批量添加成员（E202） */
export function addMember(roomNo, data) {
  return request({ url: '/emg/room/' + roomNo + '/member', method: 'post', data })
}

/** 调整成员权限（E203） */
export function changeMemberPerm(roomNo, userId, data) {
  return request({ url: '/emg/room/' + roomNo + '/member/' + userId + '/perm', method: 'put', data })
}

/** 移除成员（E204） */
export function removeMember(roomNo, userId) {
  return request({ url: '/emg/room/' + roomNo + '/member/' + userId, method: 'delete' })
}

/** 踢出在线席位（E205） */
export function kickMember(roomNo, userId, data) {
  return request({ url: '/emg/room/' + roomNo + '/member/' + userId + '/kick', method: 'post', data })
}

/** 在线状态与游标（E206） */
export function getPresence(roomNo) {
  return request({ url: '/emg/room/' + roomNo + '/presence', method: 'get' })
}
