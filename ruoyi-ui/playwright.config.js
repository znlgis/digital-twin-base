import { defineConfig } from '@playwright/test'
import { ADMIN_ORIGIN, ADMIN_PORT } from './e2e/constants.js'

/**
 * 管理端 E2E 配置。
 *
 * 与门户 E2E 同构：不起真实后端（/prod-api/** 全部拦截），也不走真实登录流程
 * （注入 token + 拦截 /getInfo、/getRouters）。测的是管理端页面本身的行为：
 * 排序按钮是否真的提交了正确的 sortOrders、目录拖拽是否命中排序接口、底图页是否渲染。
 *
 * retries: 0 —— 用重试盖住不稳定等于没证明。
 */
export default defineConfig({
  testDir: './e2e',
  testMatch: '**/*.spec.js',
  outputDir: './e2e/.artifacts',
  fullyParallel: true,
  forbidOnly: !!process.env.CI,
  retries: 0,
  workers: 4,
  timeout: 45_000,
  expect: { timeout: 8_000 },
  reporter: [['list']],
  use: {
    baseURL: ADMIN_ORIGIN,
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
    // 必须用生产构建：dev 模式的 API 前缀是 /dev-api，与生产 /prod-api 不同
    command: 'npm run build:prod && npm run preview -- --port ' + ADMIN_PORT + ' --strictPort --host 127.0.0.1',
    url: ADMIN_ORIGIN,
    reuseExistingServer: !process.env.CI,
    timeout: 180_000,
    stdout: 'ignore',
    stderr: 'pipe'
  }
})
