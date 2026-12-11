/**
 * 个人中心与二三维一体化地图（原「三维浏览」已并入地图页）。
 *
 * 一体化地图的界面契约：左侧是门户图层树、右上角有引擎切换；
 * 旧的 /portal/threeD 必须重定向到 /portal/map，不能残留独立三维页。
 */
import { test, expect, seedLoginState } from '../fixtures/portal-fixtures.js'
import { embedCommands } from '../mocks/geolibre-mock.js'

test.describe('一体化地图与个人中心', () => {
  test('地图页渲染二三维图层树、隐藏 GeoLibre 自带图层树，并完成握手', async ({ page, context }) => {
    await seedLoginState(page, context)
    await page.goto('/portal/map')

    // 门户自己的图层树存在，且同时包含二维与三维图层
    const tree = page.locator('.layer-tree')
    await expect(tree).toBeVisible()
    // 门户树按管理端目录分组，二维与三维同目录共存（维度用 3D 徽标）
    await expect(tree).toContainText('基础地理')
    await expect(tree).toContainText('公共设施')
    await expect(tree).toContainText('底图')

    // GeoLibre iframe 带 ?layerPanel=false（隐藏其自带图层树）
    const src = await page.locator('iframe.map-frame__iframe').getAttribute('src')
    expect(src).toContain('layerPanel=false')

    await expect
      .poll(async () => (await embedCommands(page)).filter((c) => c.type === 'setView').length)
      .toBeGreaterThan(0)
  })

  test('旧的 /portal/threeD 重定向到一体化地图', async ({ page, context }) => {
    await seedLoginState(page, context)
    await page.goto('/portal/threeD')
    await expect(page).toHaveURL(/\/portal\/map$/)
    await expect(page.locator('.layer-tree')).toBeVisible()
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
