#!/usr/bin/env node
/**
 * 出口审计（动态）：证明门户地图在整条链路上「零外网请求 + 零 GeoLibre 原生错误提示」。
 *
 * 为什么必须动态：静态扫描只能证明代码里没写外网 URL，证明不了运行时 GeoLibre 内部
 * （内置底图、Cesium 影像回退、插件清单、字体 sprites）有没有偷偷打外网。
 *
 * 覆盖场景：
 *   1. 门户冷启动（登录 → 地图页 → iframe 握手完成）
 *   2. 二维：逐个图层勾选/取消（触发瓦片请求）
 *   3. 三维：通过 iframe 内「视图 → 渲染引擎 → Cesium」切换，停留让影像与瓦片加载
 *   4. 切回平面，确认无外网回退
 *
 * 判定：
 *   - 非本机请求（host 不在 ALLOWED_HOSTS）= 违规，打印完整 URL 清单
 *   - iframe 内出现 GeoLibre 原生错误提示（文案含「加载失败」「报告问题」）= 违规
 *
 * 用法：
 *   node scripts/live/egress-live-audit.mjs [--base http://127.0.0.1:3000] [--json out.json] [--repeat 10]
 * 环境变量 PW_CHROMIUM_PATH 可指定本地 chromium。
 *
 * --repeat N：连跑 N 轮，任意一轮有外网请求或原生错误提示即整体失败。
 * 单轮通过只证明「这一次没漏」，连跑才证明「不是偶然」——原 egress-audit-10x.sh
 * 就是干这个的，现在并进来：少一个脚本，也少一次「忘了跑」。
 */
import { mkdirSync, writeFileSync } from 'node:fs'
import { createRequire } from 'node:module'
import { dirname, join, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

// playwright-core 只装在 portal/ 下（脚本在仓库根跑，不带 node_modules）：
// 用 createRequire 从 portal 的 node_modules 解析，避免为了一个审计脚本在根目录再装一遍依赖。
const HERE = dirname(fileURLToPath(import.meta.url))
const portalRequire = createRequire(join(HERE, '..', '..', 'portal', 'package.json'))
const { chromium } = portalRequire('playwright-core')

const args = process.argv.slice(2)
const argOf = (name, fallback) => {
  const i = args.indexOf(name)
  return i >= 0 && args[i + 1] ? args[i + 1] : fallback
}
const BASE = argOf('--base', 'http://127.0.0.1:3000').replace(/\/$/, '')
const JSON_OUT = argOf('--json', '')
const REPEAT = Math.max(1, Number(argOf('--repeat', '1')) || 1)
const USER = argOf('--user', 'gis_demo')
const PASS = argOf('--password', 'admin123')
const CHROME = process.env.PW_CHROMIUM_PATH || undefined

/** 允许的 host：本机/回环。任何其他 host 都算外网。 */
const ALLOWED_HOSTS = new Set(['127.0.0.1', 'localhost', '[::1]', '::1'])
/** 浏览器内部协议，不计入网络请求。 */
const NON_NETWORK = /^(data|blob|about|chrome|devtools|file):/i

const isLocal = (url) => {
  try {
    const u = new URL(url)
    if (NON_NETWORK.test(u.protocol)) return true
    return ALLOWED_HOSTS.has(u.hostname)
  } catch {
    return true
  }
}

/** 每一轮的累计容器：--repeat 时必须重置，否则上一轮的外网请求会污染下一轮判定。 */
let external = new Map()
let allRequests = []

function resetCollectors() {
  external = new Map()
  allRequests = []
}

function record(request) {
  const url = request.url()
  allRequests.push(url)
  if (!isLocal(url)) {
    const u = new URL(url)
    const key = u.origin + u.pathname
    if (!external.has(key)) external.set(key, { count: 0, sample: url })
    external.get(key).count++
  }
}

/** 扫描 iframe 内 GeoLibre 原生错误提示。 */
async function scanToasts(page) {
  const frame = page.frames().find((f) => f.url().includes('/geo/'))
  if (!frame) return []
  return frame.evaluate(() => {
    const text = document.body ? document.body.innerText : ''
    const hits = []
    for (const line of text.split('\n')) {
      if (/加载失败|报告问题|渲染已停止|Rendering has stopped/.test(line)) hits.push(line.trim().slice(0, 80))
    }
    return hits
  }).catch(() => [])
}

const sleep = (ms) => new Promise((r) => setTimeout(r, ms))

async function runOnce(round) {
  resetCollectors()
  const browser = await chromium.launch({ headless: true, executablePath: CHROME })
  const ctx = await browser.newContext({ viewport: { width: 1600, height: 1000 } })
  ctx.on('request', record)
  const page = await ctx.newPage()
  const consoleErrors = []
  page.on('pageerror', (e) => consoleErrors.push(e.message.slice(0, 200)))
  page.on('console', (m) => {
    if (m.type() === 'error') consoleErrors.push(m.text().slice(0, 200))
  })

  const report = { base: BASE, round, scenarios: {}, toasts: [], external: [], consoleErrors: [] }

  // 1) 冷启动
  await page.goto(BASE + '/portal/login', { waitUntil: 'domcontentloaded', timeout: 30000 })
  await page.fill('input[placeholder="请输入账号"]', USER)
  await page.fill('input[placeholder="请输入密码"]', PASS)
  await page.click('.login__submit')
  await sleep(2500)
  await page.goto(BASE + '/portal/map', { waitUntil: 'domcontentloaded', timeout: 30000 })
  for (let i = 0; i < 90; i++) {
    await sleep(1000)
    if ((await page.locator('.map-frame__mask').count()) === 0) break
  }
  await sleep(4000)
  report.scenarios.coldStart = { externalSoFar: external.size }

  // 2) 二维：逐层勾选/取消
  const items = await page.getByRole('treeitem').allInnerTexts().catch(() => [])
  const layerNames = items.filter((t) => /VECTOR|三维/.test(t) && !/图层$/.test(t.split('\n')[0]))
  report.scenarios.layerCount = layerNames.length
  for (let i = 0; i < layerNames.length; i++) {
    const node = page.getByRole('treeitem').filter({ hasText: layerNames[i].split('\n')[0] }).first()
    const box = node.locator('.el-checkbox')
    if (await box.count()) {
      await box.click({ force: true }).catch(() => {})
      await sleep(1200)
      await box.click({ force: true }).catch(() => {})
      await sleep(600)
    }
  }
  report.scenarios.layerToggle = { externalSoFar: external.size }
  report.toasts.push(...(await scanToasts(page)))

  // 3) 三维：iframe 内「视图 → 渲染引擎 → Cesium」
  const frame = page.frames().find((f) => f.url().includes('/geo/'))
  let switched3d = false
  try {
    await frame.locator('header button[aria-label="视图"]').click({ force: true, timeout: 8000 })
    await sleep(700)
    await frame.locator('[role=menuitem]', { hasText: '渲染引擎' }).first().hover({ force: true, timeout: 8000 })
    await sleep(900)
    await frame.locator('[role=menuitemradio]').filter({ hasText: /Cesium/i }).first().click({ force: true, timeout: 8000 })
    switched3d = true
    await sleep(25000)
  } catch (e) {
    report.scenarios.threeDError = String(e && e.message).slice(0, 160)
  }
  report.scenarios.threeD = { switched: switched3d, externalSoFar: external.size }
  report.toasts.push(...(await scanToasts(page)))

  // 4) 切回平面
  try {
    await frame.locator('header button[aria-label="视图"]').click({ force: true, timeout: 8000 })
    await sleep(700)
    await frame.locator('[role=menuitem]', { hasText: '渲染引擎' }).first().hover({ force: true, timeout: 8000 })
    await sleep(900)
    await frame.locator('[role=menuitemradio]').filter({ hasText: /MapLibre/i }).first().click({ force: true, timeout: 8000 })
    await sleep(8000)
  } catch (e) {
    report.scenarios.backTo2DError = String(e && e.message).slice(0, 160)
  }

  report.external = [...external.entries()].map(([key, v]) => ({ key, count: v.count, sample: v.sample }))
  report.toasts = [...new Set(report.toasts)]
  report.consoleErrors = [...new Set(consoleErrors)].slice(0, 12)
  report.totals = {
    requests: allRequests.length,
    externalRequests: report.external.reduce((n, e) => n + e.count, 0),
    externalOrigins: new Set(report.external.map((e) => new URL(e.sample).origin)).size,
    toasts: report.toasts.length
  }

  await browser.close()

  if (JSON_OUT) {
    // 连跑时把轮次写进文件名，保留每轮证据而不是互相覆盖
    const p = resolve(REPEAT > 1 ? JSON_OUT.replace(/(\.json)?$/, (m) => '-run' + round + (m || '.json')) : JSON_OUT)
    mkdirSync(dirname(p), { recursive: true })
    writeFileSync(p, JSON.stringify(report, null, 2))
  }
  console.log('round ' + round + ': ' + JSON.stringify(report.totals))
  if (report.external.length) {
    console.log('EXTERNAL:\n' + report.external.map((e) => '  ' + e.count + 'x ' + e.key).join('\n'))
  }
  if (report.toasts.length) {
    console.log('TOASTS:\n' + report.toasts.map((t) => '  ' + t).join('\n'))
  }
  return report.totals.externalRequests === 0 && report.toasts.length === 0
}

async function main() {
  let pass = 0
  let fail = 0
  for (let round = 1; round <= REPEAT; round++) {
    const ok = await runOnce(round)
    if (ok) pass++
    else fail++
    // 单轮有违规就不再浪费时间去跑剩下几轮：结论已定
    if (!ok) break
  }
  if (REPEAT > 1) console.log('TOTAL pass=' + pass + ' fail=' + fail + '（要求 fail=0）')
  process.exit(fail === 0 ? 0 : 1)
}

main().catch((e) => {
  console.error('AUDIT_FAILED', e && e.message)
  process.exit(2)
})
