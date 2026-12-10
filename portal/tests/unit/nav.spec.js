import { describe, expect, it } from 'vitest'
import { decideNavigation, isWhiteListed } from '@/utils/nav'

describe('nav: decideNavigation', () => {
  it('无令牌 + 非白名单 → 跳到登录页并带 redirect', () => {
    const d = decideNavigation({ path: '/map', hasToken: false, hasLoadedUserInfo: false, fullPath: '/map?x=1' })
    expect(d).toEqual({ action: 'login', query: { redirect: '/map?x=1' } })
  })

  it('无令牌 + 白名单 → 放行', () => {
    const d = decideNavigation({ path: '/login', hasToken: false, hasLoadedUserInfo: false, fullPath: '/login' })
    expect(d).toEqual({ action: 'allow' })
  })

  it('有令牌访问登录页 → 回首页', () => {
    const d = decideNavigation({ path: '/login', hasToken: true, hasLoadedUserInfo: true, fullPath: '/login' })
    expect(d).toEqual({ action: 'home' })
  })

  it('有令牌但用户信息未加载 → 拉取用户信息', () => {
    const d = decideNavigation({ path: '/map', hasToken: true, hasLoadedUserInfo: false, fullPath: '/map' })
    expect(d).toEqual({ action: 'fetchInfo' })
  })

  it('有令牌且用户信息已加载 → 放行', () => {
    const d = decideNavigation({ path: '/search', hasToken: true, hasLoadedUserInfo: true, fullPath: '/search' })
    expect(d).toEqual({ action: 'allow' })
  })

  it('redirectToHome=false 时允许停留在登录页', () => {
    const d = decideNavigation({ path: '/login', hasToken: true, hasLoadedUserInfo: true, fullPath: '/login', redirectToHome: false })
    expect(d.action).toBe('allow')
  })

  it('无 fullPath 时用 path 作 redirect', () => {
    const d = decideNavigation({ path: '/threeD', hasToken: false, hasLoadedUserInfo: false })
    expect(d.query.redirect).toBe('/threeD')
  })

  it('白名单判断是精确匹配，不做前缀放行', () => {
    expect(isWhiteListed('/login')).toBe(true)
    expect(isWhiteListed('/login/extra')).toBe(false)
    expect(isWhiteListed('/map')).toBe(false)
  })
})
