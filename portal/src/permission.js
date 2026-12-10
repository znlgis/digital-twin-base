import router from './router'
import { ElMessage } from 'element-plus'
import { getToken } from '@/utils/auth'
import { isRelogin } from '@/utils/request'
import useUserStore from '@/store/modules/user'
import { decideNavigation } from '@/utils/nav'

/**
 * 门户路由守卫。
 *
 * 决策逻辑抽到 utils/nav.js（纯函数，可单测）；这里只做副作用：
 * 拉用户信息、跳登录页、回首页。
 */
router.beforeEach(async (to) => {
  if (to.meta && to.meta.title) {
    document.title = to.meta.title + ' · 数字孪生底座'
  }
  const userStore = useUserStore()
  const decision = decideNavigation({
    path: to.path,
    hasToken: !!getToken(),
    hasLoadedUserInfo: userStore.roles.length > 0,
    fullPath: to.fullPath
  })

  if (decision.action === 'allow') {
    return true
  }
  if (decision.action === 'login') {
    return { path: '/login', query: decision.query }
  }
  if (decision.action === 'home') {
    return { path: '/home' }
  }
  // fetchInfo：令牌存在但角色未加载（刷新页面后的冷启动）
  isRelogin.show = true
  try {
    await userStore.getInfo()
    isRelogin.show = false
    return { ...to, replace: true }
  } catch (err) {
    isRelogin.show = false
    await userStore.logOut()
    ElMessage.error(String(err || '获取用户信息失败，请重新登录'))
    return { path: '/login' }
  }
})
