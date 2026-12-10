/**
 * 用例公共装配。
 *
 * 两个桩以 auto fixture 形式装配到每个用例上：
 *   - apiMock：拦 /api/**，后端不存在也能跑；
 *   - mapMock：拦 /geo/，返回 embed v2 协议的地图桩。
 * 必须同时就位：地图/三维页一挂载就连接 iframe，少任一个都会走真实网络，
 * 表现成 30 秒连接超时而不是用例失败原因。
 */
import { test as base, expect } from '@playwright/test'
import { installApiMock } from '../mocks/api-mock.js'
import { installGeolibreMock } from '../mocks/geolibre-mock.js'
import { PORTAL_ORIGIN, TOKEN_KEY, TOKEN_VALUE } from '../constants.js'

export const test = base.extend({
  apiMock: [
    async ({ page }, use) => {
      // 返回的 state / calls 供用例改响应、查请求流水
      await use(await installApiMock(page))
    },
    { auto: true }
  ],
  mapMock: [
    async ({ page }, use) => {
      await installGeolibreMock(page)
      await use(void 0)
    },
    { auto: true }
  ]
})

export { expect }

/**
 * 写入登录态（Cookie + localStorage 双写，与 src/utils/auth.js 的行为一致）。
 *
 * 除登录用例外都从这里起步：不重复走登录表单，单个用例只验证自己的那一条契约，
 * 也避免 10 连跑时把 70 次 UI 登录的时序抖动叠进来。
 *
 * @param {import('@playwright/test').Page} page 页面
 * @param {import('@playwright/test').BrowserContext} context 浏览器上下文
 * @returns {Promise<void>}
 */
export async function seedLoginState(page, context) {
  await context.addCookies([{ name: TOKEN_KEY, value: TOKEN_VALUE, url: PORTAL_ORIGIN }])
  await page.addInitScript((value) => {
    try {
      window.localStorage.setItem('Admin-Token', value)
    } catch (e) {
      // 隐私模式下 localStorage 不可用，路由守卫仍能用 Cookie 判定登录态
    }
  }, TOKEN_VALUE)
}
