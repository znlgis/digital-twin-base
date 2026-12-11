/**
 * 管理端 E2E 公共装配。
 *
 * 两个桩以 auto fixture 形式装配到每个用例：
 *   - apiMock：拦 /prod-api/**，无后端也能跑；
 *   - 登录态：注入 Admin-Token（Cookie + localStorage 双写，与 RuoYi 行为一致）。
 */
import { test as base, expect } from '@playwright/test'
import { installApiMock } from './mocks/api-mock.js'
import { ADMIN_ORIGIN, TOKEN_KEY, TOKEN_VALUE } from './constants.js'

export const test = base.extend({
  apiMock: [
    async ({ page }, use) => {
      await use(await installApiMock(page))
    },
    { auto: true }
  ]
})

export { expect }

/**
 * 写入登录态。
 *
 * <p>为什么不走真实登录表单：用例要验证的是「登录之后页面做什么」，
 * 每次重跑 4 个用例各走一遍表单只会把 UI 时序抖动叠进来。
 * 登录流程本身在门户套件里已被覆盖（同一套 RuoYi 登录实现）。</p>
 *
 * @param {import('@playwright/test').Page} page 页面
 * @param {import('@playwright/test').BrowserContext} context 上下文
 * @returns {Promise<void>}
 */
export async function seedLoginState(page, context) {
  await context.addCookies([{ name: TOKEN_KEY, value: TOKEN_VALUE, url: ADMIN_ORIGIN }])
  await page.addInitScript((value) => {
    try {
      window.localStorage.setItem('Admin-Token', value)
    } catch (e) {
      // 隐私模式下 localStorage 不可用，Cookie 仍能让守卫放行
    }
  }, TOKEN_VALUE)
}
