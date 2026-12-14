import request from '@/utils/request'

/**
 * 房间接口（门户只读 + 加入）。
 *
 * <p>门户不做房间管理：建房、改房、关房、删房都在管理端。这里只保留
 * 「我参与的房间」「详情」「加入」「补拉事件」四个功能，权限串也都是
 * emg:room:list / emg:room:query，正好落在门户只读角色白名单里。</p>
 */

/** 我参与的房间分页（E107） */
export function listMyRoom(query) {
  return request({ url: '/emg/room/page', method: 'get', params: query })
}

/** 房间详情（E102） */
export function getRoom(roomNo) {
  return request({ url: '/emg/room/' + roomNo, method: 'get' })
}

/**
 * 加入房间（E105）。
 *
 * <p>clientId 由调用方生成后持久化在 sessionStorage：同一标签页刷新后仍是同一席位，
 * 服务端据此把多标签页视为同一成员的多席位（§5.3 关键规则）。</p>
 */
export function joinRoom(roomNo, data) {
  return request({ url: '/emg/room/' + roomNo + '/join', method: 'post', data })
}

/** 补拉事件（§6.10 末段），单次上限 1000 条 */
export function listRoomEvents(roomNo, afterSeq, limit) {
  return request({
    url: '/emg/room/' + roomNo + '/events',
    method: 'get',
    params: { afterSeq, limit }
  })
}
