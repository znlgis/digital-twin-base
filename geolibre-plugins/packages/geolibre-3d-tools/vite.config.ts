import { defineConfig } from 'vite'
import { resolve } from 'path'

/** P205 构建配置：ESM bundle + 独立 CSS，宿主已提供库一律外置 */
export default defineConfig({
  build: {
    lib: {
      entry: resolve(__dirname, 'src/index.ts'),
      formats: ['es'],
      fileName: () => 'index.js'
    },
    rollupOptions: {
      external: ['maplibre-gl', 'deck.gl', 'cesium', '@geolibre/core', '@geolibre/map', '@geolibre/plugins'],
      output: { entryFileNames: 'index.js', assetFileNames: 'style.css' }
    },
    outDir: 'dist',
    emptyOutDir: true
  }
})
