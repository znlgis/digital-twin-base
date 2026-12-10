/**
 * 地图工作台（用例 ③ ④）。
 *
 * 地图页不再渲染门户自己的图层树：GeoLibre 左侧面板已提供显隐/透明度/排序，
 * 门户再放一棵树会与它重叠。门户改为「握手完成后自动把可见图层 addData 上图」，
 * 本文件守两件事：
 *   - 自动上图时服务地址必须补成绝对 URL，且 {z}/{x}/{y} 不能被百分号编码；
 *   - 书签照旧从 embed.getViewport 取 viewState 保存（右下角抽屉）。
 */
import { test, expect, seedLoginState } from '../fixtures/portal-fixtures.js'
import { embedCommands } from '../mocks/geolibre-mock.js'
import { LAYERS } from '../mocks/api-mock.js'
import { PORTAL_ORIGIN } from '../constants.js'

/**
 * 等待地图 iframe 完成 embed v2 握手。
 *
 * 以「宿主收到 setView」为界：MapFrame 在 ready 之后才下发 initialView，
 * 出现 setView 说明 ready、ack、命令关联三段链路都通了。
 *
 * @param {import('@playwright/test').Page} page 页面
 * @returns {Promise<void>}
 */
async function waitForMapReady(page) {
  await expect
    .poll(async () => (await embedCommands(page)).filter((c) => c.type === 'setView').length)
    .toBeGreaterThan(0)
}

test.describe('地图工作台', () => {
  test.beforeEach(async ({ page, context }) => {
    await seedLoginState(page, context)
    await page.goto('/portal/map')
  })

  test('就绪后自动把全部可见图层 addData，地址绝对且保留 {z}/{x}/{y}', async ({ page, apiMock }) => {
    await waitForMapReady(page)

    // 不再有门户自己的图层树（否则与 GeoLibre 左侧面板重叠）
    await expect(page.locator('.layer-tree')).toHaveCount(0)
    await expect(page.locator('.el-tree')).toHaveCount(0)

    // 自动上图：每个可见图层都请求一次 /services
    await expect.poll(() => apiMock.countTo('/gis/layer/11/services')).toBe(1)
    await expect.poll(() => apiMock.countTo('/gis/layer/12/services')).toBe(1)

    // addData 次数 = 图层数
    await expect
      .poll(async () => (await embedCommands(page)).filter((c) => c.type === 'addData').length)
      .toBe(LAYERS.length)

    const commands = await embedCommands(page)
    const addData = commands.filter((c) => c.type === 'addData')
    for (const command of addData) {
      const url = command.payload.url
      expect(new URL(url).origin).toBe(PORTAL_ORIGIN)
      expect(url).toContain('/{z}/{x}/{y}.pbf')
      expect(url).not.toMatch(/%7B|%7D/i)
    }

    // 进度提示应报出「已加载 N 个图层」
    await expect(page.locator('.map-page__layer-hint')).toContainText('已加载 2 个图层')
  })

  test('保存书签时 POST 请求体携带来自 embed.getViewport 的 viewState', async ({ page, apiMock }) => {
    await waitForMapReady(page)

    await page.getByRole('button', { name: '书签' }).click()
    await page.getByRole('button', { name: '保存当前视图' }).click()
    await page.getByPlaceholder('如：季华路风险段').fill('E2E 巡检书签')
    await page.locator('.el-dialog__footer').getByRole('button', { name: '保存' }).click()

    await expect.poll(() => apiMock.bookmarkPosts.length).toBe(1)
    const body = apiMock.bookmarkPosts[0]
    expect(body.bookmarkName).toBe('E2E 巡检书签')
    expect(typeof body.viewState).toBe('string')

    const viewState = JSON.parse(body.viewState)
    expect(viewState.center).toEqual([113.12, 23.02])
    expect(viewState.zoom).toBe(10)
    await expect(page.locator('.el-message--success', { hasText: '书签已保存' })).toBeVisible()
  })
})
