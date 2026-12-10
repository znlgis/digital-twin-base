/**
 * 地图工作台（用例 ③ ④）。
 *
 * 本文件是「管理端/门户分离」里最容易被改坏的两处：
 *   - 图层服务地址由后端给相对路径，必须补全为绝对地址，且 {z}/{x}/{y} 不能被
 *     百分号编码（编码后地图端认不出占位符，请求会真的去取 %7Bz%7D）；
 *   - 书签的 viewState 必须来自 embed.getViewport，而不是前端拼个空对象。
 */
import { test, expect, seedLoginState } from '../fixtures/portal-fixtures.js'
import { embedCommands } from '../mocks/geolibre-mock.js'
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

  test('握手后渲染图层树，勾选图层以绝对地址 addData 且保留 {z}/{x}/{y}', async ({ page, apiMock }) => {
    await waitForMapReady(page)

    // mapReady 之后 LayerTree 才挂载：树出现本身就是「iframe 握手成功」的页面级证据
    await expect(page.locator('.el-tree')).toBeVisible()
    await expect(page.locator('.el-tree-node__content', { hasText: '基础地理' })).toBeVisible()
    const poiNode = page.locator('.el-tree-node__content', { hasText: 'POI 兴趣点' })
    await expect(poiNode).toBeVisible()

    await poiNode.locator('.el-checkbox').click()

    // 勾选 → 取服务地址 → addData
    await expect.poll(() => apiMock.countTo('/gis/layer/12/services')).toBe(1)
    await expect
      .poll(async () => (await embedCommands(page)).filter((c) => c.type === 'addData').length)
      .toBe(1)

    const commands = await embedCommands(page)
    const addData = commands.find((c) => c.type === 'addData')
    const url = addData.payload.url

    // 后端返回的是 /tile/... 相对路径，门户必须按当前源补全
    expect(new URL(url).origin).toBe(PORTAL_ORIGIN)
    // 模板占位符必须原样保留
    expect(url).toContain('/{z}/{x}/{y}.pbf')
    expect(url).not.toMatch(/%7B|%7D/i)

    // 门户按 addData 返回值建立「后端 layerId → 地图图层 id」映射后再显隐
    const visibility = commands.find((c) => c.type === 'setLayerVisibility')
    expect(visibility.payload).toEqual({ layerId: 'mvt-e2e-layer-1', visible: true })
  })

  test('保存书签时 POST 请求体携带来自 embed.getViewport 的 viewState', async ({ page, apiMock }) => {
    await waitForMapReady(page)

    await page.getByRole('tab', { name: '书签' }).click()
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
