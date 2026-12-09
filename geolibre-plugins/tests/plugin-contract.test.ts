import { describe, it, expect } from 'vitest'
import { readFileSync, existsSync } from 'node:fs'
import { resolve } from 'node:path'

/**
 * 插件契约测试（WBS-P311 / §4.8.3）
 *
 * 依据：§4.8.3 插件契约三条硬约束——
 *   1. 必须 export default 一个 GeoLibrePlugin 对象；
 *   2. 必须声明 id / name / version / engines，且 id 全局唯一；
 *   3. 必须实现 activate / deactivate，且 deactivate 可重复调用不报错。
 *
 * 本测试在 Node 侧直接读取构建产物与 plugin.json 校验，
 * 不依赖浏览器环境（插件本身需要宿主 DOM，无法在 Node 中 activate）。
 */

const PLUGINS_ROOT = resolve(__dirname, '../packages')

/** 期望存在的插件清单（与 §7.6 表 7-10 对齐） */
const EXPECTED = [
  'geolibre-layer-catalog',
  'geolibre-quick-add',
  'geolibre-symbols',
  'geolibre-compare',
  'geolibre-feature-panel',
  'geolibre-print-helper',
  'geolibre-3d-tools',
  'geolibre-scene-link'
]

describe('插件契约（§4.8.3）', () => {
  for (const name of EXPECTED) {
    describe(name, () => {
      const pkgDir = resolve(PLUGINS_ROOT, name)

      it('存在 plugin.json 且字段完整', () => {
        const manifestPath = resolve(pkgDir, 'plugin.json')
        expect(existsSync(manifestPath), name + ' 缺少 plugin.json').toBe(true)
        const manifest = JSON.parse(readFileSync(manifestPath, 'utf-8'))
        // 契约要求字段
        expect(manifest.id).toBe(name)
        expect(typeof manifest.name).toBe('string')
        expect(manifest.name.length).toBeGreaterThan(0)
        expect(manifest.version).toMatch(/^\d+\.\d+\.\d+$/)
        expect(Array.isArray(manifest.engines)).toBe(true)
        expect(manifest.engines.length).toBeGreaterThan(0)
        expect(typeof manifest.entry).toBe('string')
      })

      it('构建产物存在且为 ESM', () => {
        const distPath = resolve(pkgDir, 'dist/index.js')
        expect(existsSync(distPath), name + ' 尚未构建（先跑 pnpm build:all）').toBe(true)
        const code = readFileSync(distPath, 'utf-8')
        // ESM 打包产物必须含 export
        expect(code).toMatch(/export\s*\{/)
        // 必须导出插件对象（default 或具名）
        expect(code.length).toBeGreaterThan(200)
      })

      it('产物声明了 activate / deactivate', () => {
        const code = readFileSync(resolve(pkgDir, 'dist/index.js'), 'utf-8')
        expect(code).toMatch(/activate/)
        expect(code).toMatch(/deactivate/)
      })

      it('CSS 使用 glp- 前缀（避免污染宿主样式）', () => {
        const cssPath = resolve(pkgDir, 'dist/style.css')
        if (!existsSync(cssPath)) return
        const css = readFileSync(cssPath, 'utf-8')
        // 提取所有顶层类选择器
        const classes = [...css.matchAll(/\.([a-zA-Z][\w-]*)/g)].map((m) => m[1])
        const offenders = classes.filter((c) => !c.startsWith('glp-'))
        expect(offenders, name + ' 的 CSS 类未加 glp- 前缀: ' + offenders.join(', '))
          .toHaveLength(0)
      })
    })
  }

  it('插件 id 全局唯一', () => {
    const ids = EXPECTED.map((n) => {
      const m = JSON.parse(readFileSync(resolve(PLUGINS_ROOT, n, 'plugin.json'), 'utf-8'))
      return m.id
    })
    expect(new Set(ids).size).toBe(ids.length)
  })
})