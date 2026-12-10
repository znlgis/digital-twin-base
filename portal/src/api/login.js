import request from '@/utils/request'

/**
 * 登录与当前用户（复用 RuoYi 既有端点，门户不另开后端接口）。
 */

/**
 * 账号密码登录。
 *
 * @param {string} username 账号
 * @param {string} password 密码
 * @param {string} [code] 验证码
 * @param {string} [uuid] 验证码 uuid
 * @returns {Promise<object>} 含 token 的响应
 */
export function login(username, password, code, uuid) {
  return request({
    url: '/login',
    headers: { isToken: false, repeatSubmit: false },
    method: 'post',
    data: { username, password, code, uuid }
  })
}

/** 退出登录 */
export function logout() {
  return request({ url: '/logout', method: 'post' })
}

/** 查询当前用户信息与权限 */
export function getInfo() {
  return request({ url: '/getInfo', method: 'get' })
}

/** 获取图形验证码（后端关闭验证码时返回 captchaEnabled=false） */
export function getCodeImg() {
  return request({
    url: '/captchaImage',
    headers: { isToken: false },
    method: 'get',
    timeout: 20000
  })
}
