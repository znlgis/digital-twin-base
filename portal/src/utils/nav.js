/**
 * 路由守卫的纯逻辑。
 *
 * 从 permission.js 抽出来：守卫本身只做副作用（跳转、拉用户信息），
 * 决策部分做成纯函数才能覆盖「无令牌 / 已登录 / 登录页 / 缺用户信息」四种分支。
 */

/** 免登录白名单 */
export const WHITE_LIST = ['/login']

/**
 * 判断路径是否在免登录白名单。
 *
 * @param {string} path 路径
 * @param {Array<string>} [whiteList] 白名单
 * @returns {boolean} 是否放行
 */
export function isWhiteListed(path, whiteList = WHITE_LIST) {
  return (whiteList || []).includes(path)
}

/**
 * 导航决策。
 *
 * @param {object} params 参数
 * @param {string} params.path 目标路径
 * @param {boolean} params.hasToken 是否有令牌
 * @param {boolean} params.hasLoadedUserInfo 是否已拉到用户信息
 * @param {string} [params.fullPath] 完整路径（用于 redirect）
 * @param {boolean} [params.redirectToHome] 已登录访问登录页时是否回首页
 * @returns {{action: 'allow'|'login'|'home'|'fetchInfo', query?: object}} 决策
 */
export function decideNavigation({ path, hasToken, hasLoadedUserInfo, fullPath, redirectToHome = true }) {
  if (!hasToken) {
    if (isWhiteListed(path)) {
      return { action: 'allow' }
    }
    return { action: 'login', query: { redirect: fullPath || path } }
  }
  if (redirectToHome && path === '/login') {
    return { action: 'home' }
  }
  if (!hasLoadedUserInfo) {
    return { action: 'fetchInfo' }
  }
  return { action: 'allow' }
}
