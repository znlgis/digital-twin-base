import { defineConfig } from '@playwright/test'
import { PORTAL_BASE, PORTAL_ORIGIN, PORTAL_PORT } from './e2e/constants.js'

/**
 * 门户 E2E 配置。
 *
 * 三条硬约束：
 *   1. 不依赖真实后端与真实 GeoLibre：/api/** 与 /geo/ 全部由 e2e/mocks 拦截，
 *      没有 8080/8081 的机器也能跑；
 *   2. webServer 自己 build + preview：只有生产构建（import.meta.env.DEV=false）
 *      才走 /api 与 /geo/ 的同源部署路径，dev 模式下地图是跨源的、与生产行为不同；
 *   3. retries: 0 —— 10 连跑必须零重试通过，用重试盖住不稳定等于没证明。
 *
 * 浏览器：本地缓存 chromium 的路径由 PW_CHROMIUM_PATH 注入（离线环境不重复下载），
 * CI 执行 npx playwright install chromium 后不设该变量，走 Playwright 默认解析。
 */
export default defineConfig({
  testDir: './e2e',
  testMatch: '**/*.spec.js',
  // 失败截图/trace 统一落在 e2e/.artifacts（已被 e2e/.gitignore 忽略），不污染仓库根目录
  outputDir: './e2e/.artifacts',
  fullyParallel: true,
  forbidOnly: !!process.env.CI,
  retries: 0,
  // 固定 4 个 worker：repeat-each=10 一次要调度 70 个用例，按核数全并发放大后
  // preview 会同时承受十几份首屏加载，属无收益的抖动来源
  workers: 4,
  timeout: 45_000,
  expect: { timeout: 8_000 },
  reporter: [['list']],
  use: {
    baseURL: PORTAL_ORIGIN,
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
    launchOptions: {
      executablePath: process.env.PW_CHROMIUM_PATH || undefined
    }
  },
  projects: [
    { name: 'chromium', use: { browserName: 'chromium', viewport: { width: 1440, height: 900 } } }
  ],
  webServer: {
    command: `npm run build:prod && npm run preview -- --port ${PORTAL_PORT} --strictPort --host 127.0.0.1`,
    url: `${PORTAL_ORIGIN}${PORTAL_BASE}`,
    // 本地反复调试时复用已起好的 preview；CI 每次从构建开始，保证测的是当前源码
    reuseExistingServer: !process.env.CI,
    timeout: 180_000,
    stdout: 'ignore',
    stderr: 'pipe'
  }
})
