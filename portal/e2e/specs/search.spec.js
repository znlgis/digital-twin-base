/**
 * 空间检索超限提示（用例 ⑤）。
 *
 * 2017 的语义是「命中超过上限，且后端不返回部分结果」（设计 §9.5）。
 * 门户必须把这条错误如实展示：呈现警告 alert，而不是一个看起来「就这么多」的空列表。
 * 桩按 GisExceptionHandler 的真实行为返回 HTTP 422 + {code:2017}，门户据此走
 * request.js 的错误分支，doSearch 再按 e.response.data.code 渲染 .el-alert。
 */
import { test, expect, seedLoginState } from '../fixtures/portal-fixtures.js'

test.describe('空间检索', () => {
  test('2017 超限码显示警告 alert 而不是空列表', async ({ page, context, apiMock }) => {
    await seedLoginState(page, context)
    apiMock.state.searchPlace = {
      status: 422,
      body: { code: 2017, msg: '结果过多，请缩小范围', data: null }
    }

    await page.goto('/portal/search')
    await expect(page.locator('.search__form')).toBeVisible()
    await page.getByPlaceholder('如：季华路').fill('季华路')
    await page.locator('.search__fields').getByRole('button', { name: '检索' }).click()

    await expect.poll(() => apiMock.countTo('/gis/search/place')).toBe(1)

    const alert = page.locator('.el-alert--warning')
    await expect(alert).toBeVisible()
    await expect(alert).toContainText('结果过多，请缩小范围')

    // 后端不给部分结果，所以表格没有行；但用户看到的是警告，不是「就这么多」
    await expect(page.locator('.el-table__row')).toHaveCount(0)
  })
})
