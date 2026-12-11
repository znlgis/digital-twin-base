/**
 * 二三维一体化地图（用例 ③④⑤）。
 *
 * 守的门户契约（对应方案 §7 验收标准）：
 *   1. 首屏只有底图可见，其余图层默认未勾选、未显示；
 *   2. 勾选节点 = 唯一显隐开关（setLayerVisibility）；
 *   3. 多选后能批量显示/隐藏；
 *   4. 右上角引擎切换调用 setRenderer；
 *   5. GeoLibre 自带图层面板被隐藏（iframe URL 带 layerPanel=false），不出现两棵树。
 */
import { test, expect, seedLoginState } from '../fixtures/portal-fixtures.js'
import { embedCommands } from '../mocks/geolibre-mock.js'

/**
 * 等地图握手完成（收到 setView 说明 ready/ack/命令关联都通了）。
 *
 * @param {import('@playwright/test').Page} page 页面
 * @returns {Promise<void>}
 */
async function waitForMapReady(page) {
  await expect
    .poll(async () => (await embedCommands(page)).filter((c) => c.type === 'setView').length)
    .toBeGreaterThan(0)
}

/** 取某一类命令的调用次数 */
async function countCommands(page, type) {
  return (await embedCommands(page)).filter((c) => c.type === type).length
}

test.describe('二三维一体化地图', () => {
  test.beforeEach(async ({ page, context }) => {
    await seedLoginState(page, context)
    await page.goto('/portal/map')
    await waitForMapReady(page)
  })

  test('左侧是门户图层树，iframe 隐藏 GeoLibre 自带图层面板', async ({ page }) => {
    const tree = page.locator('.layer-tree')
    await expect(tree).toBeVisible()
    // 分组来自管理端目录树（不再写死「二维/三维」两组），维度靠 3D 徽标表达
    await expect(tree).toContainText('基础地理')
    await expect(tree).toContainText('公共设施')
    await expect(tree).toContainText('3D')
    await expect(tree).toContainText('底图')
    // 多级嵌套：管理端的目录可以嵌套，门户必须逐级渲染（两级时递归会退化成循环，测不出来）
    await expect(tree).toContainText('专题数据')
    await expect(tree).toContainText('地下管线')
    await expect(tree).toContainText('给水管线')

    const src = await page.locator('iframe.map-frame__iframe').getAttribute('src')
    expect(src).toContain('layerPanel=false')
  })

  test('默认只有底图显示：所有业务图层初次 addLayer 时 visible=false', async ({ page }) => {
    // 二维 2 个 + 三维 2 个图层都应以上图，但都是 visible:false
    await expect.poll(() => countCommands(page, 'addLayer')).toBeGreaterThan(0)
    const addLayers = (await embedCommands(page)).filter((c) => c.type === 'addLayer')
    expect(addLayers.length).toBeGreaterThanOrEqual(2)
    for (const cmd of addLayers) {
      expect(cmd.payload.spec.visible).toBe(false)
    }
    // 尚未勾选任何业务图层，因此没有 setLayerVisibility(true)
    const shown = (await embedCommands(page))
      .filter((c) => c.type === 'setLayerVisibility' && c.payload.visible === true)
    expect(shown).toHaveLength(0)
  })

  test('勾选图层节点后对应图层显示，取消勾选后隐藏', async ({ page }) => {
    // 先等图层 attach 完成：setVisible 对未上图（loaded=false）的图层是空操作，
    // 勾选早于 addLayer 就不会产生 setLayerVisibility，CI 慢机器上偶发失败。
    await expect.poll(() => countCommands(page, 'addLayer')).toBeGreaterThan(0)
    // 用 treeitem 角色精确命中最内层节点：el-tree 的祖先节点也包含子节点文本，
    // 按 hasText 过滤会同时命中分组节点，严格模式直接报歧义
    const firstLayer = page.getByRole('treeitem', { name: /^行政区划/ })
    await expect(firstLayer).toBeVisible()

    // Element Plus 的原生 input 是不可见的，只能点 label；force 跳过可见性等待
    const checkbox = firstLayer.locator('.el-checkbox')
    const checkboxInput = checkbox.locator('.el-checkbox__input')
    await checkbox.click({ force: true })
    await expect(checkboxInput).toHaveClass(/is-checked/)
    await expect
      .poll(async () => (await embedCommands(page))
        .filter((c) => c.type === 'setLayerVisibility' && c.payload.visible === true).length)
      .toBeGreaterThan(0)
    const layerId = (await embedCommands(page))
      .filter((c) => c.type === 'setLayerVisibility' && c.payload.visible === true)
      .pop().payload.layerId
    expect(layerId).toBe('2d:11')

    await checkbox.click({ force: true })
    await expect(checkboxInput).not.toHaveClass(/is-checked/)
    await expect
      .poll(async () => (await embedCommands(page))
        .filter((c) => c.type === 'setLayerVisibility' && c.payload.layerId === layerId && c.payload.visible === false).length)
      .toBeGreaterThan(0)
  })

  test('多选后批量显示所选', async ({ page }) => {
    // 精确勾选两个业务图层（二维分组下的两个）
    const a = page.getByRole('treeitem', { name: /^行政区划/ })
    const b = page.getByRole('treeitem', { name: /^POI 兴趣点/ })
    await a.locator('.el-checkbox').click({ force: true })
    await b.locator('.el-checkbox').click({ force: true })
    await page.getByRole('button', { name: '显示所选' }).click()
    await expect
      .poll(async () => (await embedCommands(page))
        .filter((c) => c.type === 'setLayerVisibility' && c.payload.visible === true).length)
      .toBeGreaterThanOrEqual(2)
  })

  test('勾选目录节点 = 整组上图，且显示半选态', async ({ page }) => {
    // 先等图层 attach 完成：setVisible 对未上图的图层是空操作（loaded=false 直接 return），
    // 不等就会测到「还没上图所以没命令」这个假失败。
    await expect.poll(() => countCommands(page, 'addLayer')).toBeGreaterThan(0)
    // 目录「基础地理」下只有一个图层（行政区划）；勾目录应等同于勾它下面的图层
    const group = page.getByRole('treeitem', { name: /^基础地理/ })
    await group.locator('.el-checkbox').first().click({ force: true })
    await expect
      .poll(async () => (await embedCommands(page))
        .filter((c) => c.type === 'setLayerVisibility' && c.payload.visible === true).length)
      .toBeGreaterThan(0)
    // 整组都选中后，目录勾选框应是「全选」而不是半选
    await expect(group.locator('.el-checkbox__input').first()).toHaveClass(/is-checked/)
    // 取消勾选目录 = 整组隐藏
    await group.locator('.el-checkbox').first().click({ force: true })
    await expect
      .poll(async () => (await embedCommands(page))
        .filter((c) => c.type === 'setLayerVisibility' && c.payload.visible === false).length)
      .toBeGreaterThan(0)
  })

  test('全选 / 清空：一次切换所有可选图层', async ({ page }) => {
    // 同上：先确保图层已上图，否则批量显隐是空操作
    await expect.poll(() => countCommands(page, 'addLayer')).toBeGreaterThan(0)
    await page.getByRole('button', { name: '全选', exact: true }).click()
    await expect
      .poll(async () => (await embedCommands(page))
        .filter((c) => c.type === 'setLayerVisibility' && c.payload.visible === true).length)
      .toBeGreaterThanOrEqual(3)
    await expect(page.locator('.layer-tree .el-checkbox__input.is-checked').first()).toBeVisible()

    await page.getByRole('button', { name: '清空', exact: true }).click()
    await expect
      .poll(async () => await page.locator('.layer-tree .el-checkbox__input.is-checked').count())
      .toBe(0)
  })

  test('门户不再自建引擎切换（改用 GeoLibre 自带的「视图 → 渲染引擎」）', async ({ page }) => {
    // 二三维切换是 GeoLibre 的权威能力：门户若再放一个悬浮按钮，会盖住右上角地图控件。
    // 这里断言门户没有该按钮，且 iframe 内 GeoLibre 的顶栏「视图」菜单可用（渲染引擎入口）。
    await expect(page.locator('.map-page__engine')).toHaveCount(0)
    // 门户不再主动下发 setRenderer（切引擎由用户在 iframe 内操作）
    expect(await countCommands(page, 'setRenderer')).toBe(0)
  })

  test('旧的 /portal/threeD 重定向到一体化地图', async ({ page, context }) => {
    await seedLoginState(page, context)
    await page.goto('/portal/threeD')
    await expect(page).toHaveURL(/\/portal\/map$/)
    await expect(page.locator('.layer-tree')).toBeVisible()
  })
})
