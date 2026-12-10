import { afterEach, describe, expect, it } from 'vitest'
import Cookies from 'js-cookie'
import { getToken, removeToken, setToken } from '@/utils/auth'

const TOKEN = 'eyJhbGciOiJIUzI1NiJ9.portal-test'

afterEach(() => {
  removeToken()
  Cookies.remove('Admin-Token')
})

describe('auth: 令牌双写', () => {
  it('写令牌时同时写 Cookie 与 localStorage', () => {
    setToken(TOKEN)
    expect(Cookies.get('Admin-Token')).toBe(TOKEN)
    expect(window.localStorage.getItem('Admin-Token')).toBe(TOKEN)
  })

  it('读令牌优先 Cookie', () => {
    Cookies.set('Admin-Token', TOKEN)
    expect(getToken()).toBe(TOKEN)
  })

  it('Cookie 缺失时回退 localStorage（iframe 插件依赖这份镜像）', () => {
    Cookies.remove('Admin-Token')
    window.localStorage.setItem('Admin-Token', TOKEN)
    expect(getToken()).toBe(TOKEN)
  })

  it('两处都没有时返回 undefined', () => {
    expect(getToken()).toBeUndefined()
  })

  it('清除令牌时两处都清', () => {
    setToken(TOKEN)
    removeToken()
    expect(Cookies.get('Admin-Token')).toBeUndefined()
    expect(window.localStorage.getItem('Admin-Token')).toBeNull()
  })
})
