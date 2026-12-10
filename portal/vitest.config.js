import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import path from 'path'

/**
 * 门户单元测试配置（Vitest）。
 *
 * 与管理端无关：门户是独立工程，测试也独立跑。用 happy-dom 提供 DOM，
 * 这样 Cookie / localStorage / router 都能在 Node 里真实工作。
 */
export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: { '@': path.resolve(process.cwd(), 'src') }
  },
  test: {
    environment: 'happy-dom',
    include: ['tests/unit/**/*.spec.js'],
    globals: false,
    restoreMocks: true,
    clearMocks: true,
    css: false
  }
})
