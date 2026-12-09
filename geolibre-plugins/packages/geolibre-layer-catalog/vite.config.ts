import { defineConfig } from 'vite'
import { resolve } from 'path'

/**
 * 插件构建配置。
 *
 * 产物必须是「ESM bundle + 独立 CSS」（解决方案 §4.8.3）：
 *   - format: es，不产出 UMD，宿主只支持 ESM 外部插件
 *   - externals: 宿主已提供的库一律外置，禁止打进插件包
 */
export default defineConfig({
  build: {
    lib: {
      entry: resolve(__dirname, 'src/index.ts'),
      formats: ['es'],
      fileName: () => 'index.js'
    },
    rollupOptions: {
      external: ['maplibre-gl', 'deck.gl', '@geolibre/core', '@geolibre/map', '@geolibre/plugins'],
      output: {
        entryFileNames: 'index.js',
        assetFileNames: 'style.css'
      }
    },
    outDir: 'dist',
    emptyOutDir: true,
    sourcemap: false
  }
})
