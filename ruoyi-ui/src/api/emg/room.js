import request from '@/utils/request'

/**
 * 协同房间接口（API-E101 ~ E108，详设 §6.3 表 6-3）。
 *
 * <p>为什么房间相关接口单独成模块：建房/关房是本系统权限最重、错误码最多的一组
 * （6002/6003/6004/6006/6104/6111），把路径与入参集中在一处，页面只关心「什么时候调」，
 * 排障时只查这一个文件就能确认前端有没有打错端点。</p>
 *
 * <p>所有路径都不带 /api 前缀：管理端 request.js 的 baseURL 已含 VITE_APP_BASE_API，
 * 后端控制器映射是 /api/emg/room。</p>
 */

/** 我参与的房间分页（E107） */
export function listRoom(query) {
  return request({ url: '/emg/room/page', method: 'get', params: query })
}

/** 房间详情（E102） */
export function getRoom(roomNo) {
  return request({ url: '/emg/room/' + roomNo, method: 'get' })
}

/** 创建房间（E101） */
export function addRoom(data) {
  return request({ url: '/emg/room', method: 'post', data })
}

/** 修改房间（E103） */
export function updateRoom(roomNo, data) {
  return request({ url: '/emg/room/' + roomNo, method: 'put', data })
}

/**
 * 关闭房间（E104）。
 *
 * <p>后端当前只接收路径参数、不读请求体（EmgRoomController#close），
 * 因此关闭原因只在页面二次确认里收集并写进审计备注，不塞进这里——多传字段
 * 会被服务端忽略，反而让后来者误以为后端已落库。</p>
 */
export function closeRoom(roomNo) {
  return request({ url: '/emg/room/' + roomNo + '/close', method: 'post' })
}

/** 加入房间（E105） */
export function joinRoom(roomNo, data) {
  return request({ url: '/emg/room/' + roomNo + '/join', method: 'post', data })
}

/** 邀请成员（E106） */
export function inviteMembers(roomNo, data) {
  return request({ url: '/emg/room/' + roomNo + '/invite', method: 'post', data })
}

/** 删除房间（E108，逻辑删除） */
export function delRoom(roomNo) {
  return request({ url: '/emg/room/' + roomNo, method: 'delete' })
}

/**
 * 补拉房间事件（§6.10 末段）。
 *
 * <p>补拉结果与实时流共用同一信封，单次上限 1000 条；超出时响应里带 nextAfterSeq。
 * 页面断线重连后靠它把 lastSeq 之后的事件补齐，因此必须走同一个信封结构，
 * 不能另开一个「只返回图形」的接口，否则补拉与实时的应用逻辑会分叉。</p>
 */
export function listRoomEvents(roomNo, afterSeq, limit) {
  return request({
    url: '/emg/room/' + roomNo + '/events',
    method: 'get',
    params: { afterSeq, limit }
  })
}
