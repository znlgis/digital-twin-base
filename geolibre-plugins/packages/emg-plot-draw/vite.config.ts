import { defineConfig } from 'vite'
import { resolve } from 'path'

/** 业务插件构建：ESM + 独立 CSS；宿主已提供的库一律外置（不得打包 maplibre-gl / cesium） */
export default defineConfig({
  build: {
    lib: { entry: resolve(__dirname, 'src/index.ts'), formats: ['es'], fileName: () => 'index.js' },
    rollupOptions: {
      external: ['maplibre-gl', 'cesium', 'deck.gl', '@geolibre/core', '@geolibre/map', '@geolibre/plugins'],
      output: { entryFileNames: 'index.js', assetFileNames: 'style.css' }
    },
    outDir: 'dist',
    emptyOutDir: true
  }
})
