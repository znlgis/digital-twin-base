/**
 * 管理端 GIS 页面 E2E。
 *
 * 守的契约（对应「管理端改顺序 → 门户生效」这条链路的管理端侧）：
 *   1. 登录后能看到 GIS 底图管理菜单，能进图层管理；
 *   2. 点 ↑↓ 真的发出 PUT /gis/layer/sort，且 sortOrders 是从 0 开始的连续下标；
 *   3. 三维图层显示「检查」，点它打 /gis/3d/layers/{code}/check；
 *   4. 底图管理页渲染默认底图。
 *
 * 为什么这些值用 E2E 而不是单测：它们跨越「点击 → Vue 事件 → 组件方法 → API 调用」
 * 整条链，任何一环断了（比如按钮 click 绑定丢、组件没引入 sortUtils）单测都看不见。
 */
import { test, expect, seedLoginState } from '../fixtures.js'

test.describe('管理端 GIS 页面', () => {
  test.beforeEach(async ({ page, context }) => {
    await seedLoginState(page, context)
  })

  test('登录后能进入图层管理，目录树与图层表都渲染', async ({ page }) => {
    await page.goto('/gis/layer')
    // 目录树来自 /gis/catalog/tree（含两级嵌套）
    await expect(page.getByText('测试目录').first()).toBeVisible()
    await expect(page.getByText('专题数据').first()).toBeVisible()
    // 图层表来自 /gis/layer/page
    await expect(page.getByRole('cell', { name: '行政区划' })).toBeVisible()
    await expect(page.getByRole('cell', { name: '倾斜摄影' })).toBeVisible()
  })

  test('点 ↓ 发出图层排序请求，sortOrders 是从 0 开始的连续下标', async ({ page, apiMock }) => {
    await page.goto('/gis/layer')
    await expect(page.getByRole('cell', { name: '行政区划' })).toBeVisible()

    // 第一行（行政区划）点下移：第一行因此变成 POI，行政区划排到第二位
    const firstRow = page.locator('.el-table__body tr').first()
    await firstRow.getByRole('button', { name: '↓' }).click()

    await expect.poll(() => apiMock.countTo('/gis/layer/sort')).toBeGreaterThan(0)
    const { layerIds, sortOrders } = apiMock.state.layerSort
    // 顺序变了：原第一的 11 排到第二位
    expect(layerIds).toEqual([12, 11, 21])
    // 排序值必须连续，否则后端下次换算会错位
    expect(sortOrders).toEqual([0, 1, 2])
  })

  test('三维图层显示「检查」，点击打可用性检查接口', async ({ page, apiMock }) => {
    await page.goto('/gis/layer')
    const osgbRow = page.locator('.el-table__body tr', { hasText: '倾斜摄影' })
    await expect(osgbRow).toBeVisible()

    await osgbRow.getByRole('button', { name: '检查' }).click()
    await expect.poll(() => apiMock.countTo('/gis/3d/layers/demo_osgb/check')).toBeGreaterThan(0)
    // 检查成功后该行显示「可用」而不是继续显示「检查」
    await expect(osgbRow.getByText('可用')).toBeVisible()
  })

  test('底图管理页渲染默认底图', async ({ page }) => {
    await page.goto('/gis/basemap')
    await expect(page.getByText('底图配置', { exact: false })).toBeVisible()
    await expect(page.getByRole('cell', { name: '内网底图' })).toBeVisible()
    await expect(page.getByText('默认', { exact: true }).first()).toBeVisible()
  })
})
