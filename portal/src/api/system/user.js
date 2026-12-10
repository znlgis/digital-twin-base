import request from '@/utils/request'

/**
 * 门户用到的个人接口（复用 RuoYi 既有路径，未做任何后端改动）。
 *
 * 只保留个人中心需要的两个：查询个人信息、修改密码。
 * 用户/角色/部门的后台管理接口不放进门户，避免包体膨胀与误用。
 */

/** 查询当前用户个人信息 */
export function getUserProfile() {
  return request({ url: '/system/user/profile', method: 'get' })
}

/**
 * 修改个人密码。
 *
 * @param {string} oldPassword 原密码
 * @param {string} newPassword 新密码
 */
export function updateUserPwd(oldPassword, newPassword) {
  return request({
    url: '/system/user/profile/updatePwd',
    method: 'put',
    data: { oldPassword, newPassword }
  })
}
