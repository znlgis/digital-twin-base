/**
 * 三维浏览与个人中心（用例 ⑥）。
 *
 * 三维页要证明列表渲染与地图 iframe 接入同时成立（列表是数据面，握手是集成面）；
 * 个人中心的角色文案由 /getInfo 的 roles 决定，gis_viewer 必须显示成「地图用户」。
 */
import { test, expect, seedLoginState } from '../fixtures/portal-fixtures.js'
import { embedCommands } from '../mocks/geolibre-mock.js'

test.describe('三维浏览与个人中心', () => {
  test('三维页渲染图层列表并完成地图 iframe 握手', async ({ page, context }) => {
    await seedLoginState(page, context)
    await page.goto('/portal/threeD')

    await expect(page.locator('.threed__item')).toHaveCount(2)
    await expect(page.locator('.threed__item', { hasText: '佛山市倾斜摄影' })).toBeVisible()
    await expect(page.locator('.threed__item', { hasText: '轨道交通 BIM' })).toContainText('BIM')

    await expect
      .poll(async () => (await embedCommands(page)).filter((c) => c.type === 'setView').length)
      .toBeGreaterThan(0)
  })

  test('个人中心按 /getInfo 的 gis_viewer 角色显示「地图用户」', async ({ page, context }) => {
    await seedLoginState(page, context)
    await page.goto('/portal/profile')

    const desc = page.locator('.profile__desc')
    await expect(desc).toBeVisible()
    await expect(desc).toContainText('地图用户')
    await expect(desc).toContainText('门户用户')
  })
})
