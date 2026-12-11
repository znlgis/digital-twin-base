import { defineConfig } from 'vite'
import path from 'path'

/**
 * 管理端单元测试配置。
 *
 * <p>为什么单独一个文件而不是塞进 vite.config.js：构建配置里挂了
 * unplugin-auto-import / svg-icons 等只服务打包的插件，测试用不到，
 * 混在一起会让测试启动慢、也容易互相干扰。</p>
 *
 * <p>alias 与 vite.config.js 保持一致（`@` → src），否则被测代码里的
 * `import request from '@/utils/request'` 解析不到。</p>
 */
export default defineConfig({
  resolve: {
    alias: {
      '~': path.resolve(__dirname, './'),
      '@': path.resolve(__dirname, './src')
    },
    extensions: ['.mjs', '.js', '.ts', '.jsx', '.tsx', '.json', '.vue']
  },
  test: {
    environment: 'jsdom',
    include: ['tests/**/*.spec.js'],
    // 管理端组件普遍依赖 element-plus 的全局样式与图标，按需引入，
    // 不在配置里挂全局 setup —— 需要渲染的用例自己 import。
    globals: false
  }
})
