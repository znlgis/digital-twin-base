/**
 * 登录与路由守卫（用例 ① ②）。
 *
 * 覆盖两条最容易「前端看着对、部署后失效」的契约：
 *   - 令牌双写：Cookie 给 RuoYi 后端，localStorage 给 iframe 内 GeoLibre 插件；
 *   - 匿名访问地图页必须带 redirect 回登录页，登录后能回到原路径。
 */
import { test, expect } from '../fixtures/portal-fixtures.js'
import { TOKEN_KEY, TOKEN_VALUE } from '../constants.js'

test.describe('登录与路由守卫', () => {
  test('登录成功后进入首页，Cookie 与 localStorage 都写入 Admin-Token', async ({ page, context }) => {
    await page.goto('/portal/login')
    await expect(page.getByRole('heading', { name: '欢迎登录' })).toBeVisible()

    await page.getByPlaceholder('请输入账号').fill('portal')
    await page.getByPlaceholder('请输入密码').fill('Portal@2026')
    await page.getByRole('button', { name: /登\s*录/ }).click()

    await expect(page).toHaveURL(/\/portal\/home$/)
    await expect(page.locator('.home__hero h1')).toContainText('空间数据服务门户')

    // Cookie 是 RuoYi 后端与宿主 axios 的约定位置
    const cookies = await context.cookies()
    expect(cookies.find((c) => c.name === TOKEN_KEY)?.value).toBe(TOKEN_VALUE)
    // localStorage 是 iframe 内 GeoLibre 插件的约定位置（同源部署才读得到）
    await expect
      .poll(() => page.evaluate((key) => window.localStorage.getItem(key), TOKEN_KEY))
      .toBe(TOKEN_VALUE)
  })

  test('匿名访问 /portal/map 被重定向到登录页并携带 redirect', async ({ page }) => {
    await page.goto('/portal/map')

    await expect(page).toHaveURL(/\/portal\/login\?redirect=/)
    expect(new URL(page.url()).searchParams.get('redirect')).toBe('/map')
    await expect(page.getByPlaceholder('请输入账号')).toBeVisible()
  })
})
