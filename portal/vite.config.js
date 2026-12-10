import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import path from 'path'

/**
 * 用户门户构建配置。
 *
 * 与管理端 ruoyi-ui 的差异：
 *   1. 部署在 /portal/ 子路径（管理端继续占用根路径），base 固定为 '/portal/'，
 *      路由 history 也用它，见 src/router/index.js；
 *   2. 不读 .env 文件：接口前缀与地图地址集中在 src/config.js 里按环境分支，
 *      少一层「环境变量没配导致白屏」的故障面；
 *   3. 拆 vendor chunk：门户首屏只需壳 + 登录，Element Plus 与 Vue 运行时单独成块，
 *      后续改页面不会让用户重下 1MB 的框架代码。
 */
export default defineConfig({
  base: '/portal/',
  plugins: [vue()],
  resolve: {
    // 用 process.cwd() 而不是 __dirname：本配置按 ESM 加载，__dirname 不存在
    alias: { '@': path.resolve(process.cwd(), 'src') },
    extensions: ['.mjs', '.js', '.ts', '.jsx', '.tsx', '.json', '.vue']
  },
  server: {
    port: 3000,
    host: true,
    // 允许经 Nginx 容器反代访问（host_gateway），用于本地同源联调；
    // 生产不经过 Vite，配置不影响构建产物。
    allowedHosts: ['host_gateway', '127.0.0.1', 'localhost'],
    proxy: {
      '/dev-api': {
        target: 'http://localhost:8080',
        changeOrigin: true,
        rewrite: (p) => p.replace(/^\/dev-api/, '')
      },
      // 开发期地图也走代理，动机不是"顺手"，而是 iframe 必须与门户同源：
      // GeoLibre 的 embed 协议在跨源时 postMessage 的 targetOrigin 会算成自己的源，
      // 浏览器直接拒发（实测报 "target origin ... does not match the recipient window's origin"），
      // 握手永远等不到 ready。生产由 Nginx 的 /geo/ 反代，本身就是同源。
      // 注意：该代理要放在 /dev-api 之后，避免匹配顺序影响既有规则。
      '/geo': {
        target: 'http://127.0.0.1:8081',
        changeOrigin: true,
        ws: true,
        rewrite: (p) => p.replace(/^\/geo/, '')
      }
    }
  },
  build: {
    outDir: 'dist',
    assetsDir: 'assets',
    sourcemap: false,
    chunkSizeWarningLimit: 1200,
    rollupOptions: {
      output: {
        chunkFileNames: 'static/js/[name]-[hash].js',
        entryFileNames: 'static/js/[name]-[hash].js',
        assetFileNames: 'static/[ext]/[name]-[hash].[ext]',
        manualChunks: {
          vendor: ['vue', 'vue-router', 'pinia'],
          ui: ['element-plus', '@element-plus/icons-vue']
        }
      }
    }
  }
})
