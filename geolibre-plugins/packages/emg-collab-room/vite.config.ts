import { defineConfig } from 'vite'
import { resolve } from 'path'

/**
 * 业务插件构建配置：ESM bundle + 独立 CSS。
 *
 * 宿主已提供的地图与框架库全部外置：插件体积检查会拦 maplibre-gl / cesium，
 * 且重复打包会让页面上出现两份地图运行时，表现为「插件加载后地图白屏」。
 */
export default defineConfig({
  build: {
    lib: {
      entry: resolve(__dirname, 'src/index.ts'),
      formats: ['es'],
      fileName: () => 'index.js'
    },
    rollupOptions: {
      external: ['maplibre-gl', 'cesium', 'deck.gl', '@geolibre/core', '@geolibre/map', '@geolibre/plugins'],
      output: { entryFileNames: 'index.js', assetFileNames: 'style.css' }
    },
    outDir: 'dist',
    emptyOutDir: true
  }
})
