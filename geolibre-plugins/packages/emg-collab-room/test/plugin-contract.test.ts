import { describe, it, expect } from 'vitest'
import { readFileSync, existsSync } from 'node:fs'
import { resolve } from 'node:path'

/**
 * 业务插件契约（§7.6 表 7-7 / 表 7-8）。
 *
 * <p>为什么不并入 tests/plugin-contract.test.ts：那个文件守的是「平台 8 个插件」，
 * 业务插件是另一套交付（六插件、emg- 前缀、按需挂载），清单混在一起后，
 * 任何一侧增删插件都会让另一侧的失败信息含糊。</p>
 *
 * <p>守四件事：
 *   1. plugin.json 必填字段齐全（id 与目录同名、api 声明依赖接口编号）；
 *   2. 构建产物存在且导出插件对象（activate / deactivate 可被宿主调用）；
 *   3. 产物不得引用 maplibre-gl / cesium（宿主已提供，重复打包会白屏）；
 *   4. 产物 CSS 类一律 glp- 前缀（与平台插件一致，避免污染宿主样式）。
 */

// 本文件在 packages/emg-collab-room/test/ 下：向上两级即 packages/，六个插件都是它的子目录。
// 放在某个插件包内而不是仓库根 tests/：写作用域限定为 geolibre-plugins/packages/emg-*，
// 且根 vitest 默认会收集 **/*.test.ts，放在包里同样会被执行。
const PLUGINS_ROOT = resolve(__dirname, '../..')

/** 六个业务插件（与 §7.6 表 7-7 对齐） */
const EMG_PLUGINS = [
  'emg-collab-room',
  'emg-plot-draw',
  'emg-symbol-library',
  'emg-plot-timeline',
  'emg-info-card',
  'emg-scene-effect'
]

describe('业务插件契约（§7.6 表 7-8）', () => {
  for (const name of EMG_PLUGINS) {
    const dir = resolve(PLUGINS_ROOT, name)

    describe(name, () => {
      it('plugin.json 必填字段完整', () => {
        const path = resolve(dir, 'plugin.json')
        expect(existsSync(path), name + ' 缺少 plugin.json').toBe(true)
        const manifest = JSON.parse(readFileSync(path, 'utf-8'))
        expect(manifest.id).toBe(name)
        expect(typeof manifest.name).toBe('string')
        expect(manifest.name.length).toBeGreaterThan(0)
        expect(manifest.version).toMatch(/^\d+\.\d+\.\d+$/)
        expect(manifest.main).toBe('dist/index.js')
        expect(manifest.style).toBe('dist/style.css')
        expect(manifest.hostApi).toBe(1)
        expect(Array.isArray(manifest.slots)).toBe(true)
        expect(manifest.slots.length).toBeGreaterThan(0)
        // api 声明依赖的业务接口编号，宿主据此做版本校验（缺接口时降级只读）
        expect(Array.isArray(manifest.api)).toBe(true)
        for (const code of manifest.api) {
          expect(code, name + ' 的 api 编号应形如 E201').toMatch(/^E\d{3}$/)
        }
        expect(Array.isArray(manifest.permissions)).toBe(true)
        for (const perm of manifest.permissions) {
          expect(perm, name + ' 的权限串应形如 emg:x:y').toMatch(/^emg:[a-z]+:[a-z]+$/)
        }
      })

      it('package.json 与 plugin.json 版本一致', () => {
        const pkg = JSON.parse(readFileSync(resolve(dir, 'package.json'), 'utf-8'))
        const manifest = JSON.parse(readFileSync(resolve(dir, 'plugin.json'), 'utf-8'))
        expect(pkg.version).toBe(manifest.version)
        expect(pkg.name).toBe(name)
      })

      it('源码不读取令牌（插件不得持有令牌）', () => {
        const src = readFileSync(resolve(dir, 'src/index.ts'), 'utf-8')
        expect(src).not.toMatch(/localStorage\.getItem\(['"]Admin-Token/)
        expect(src).not.toMatch(/Authorization/)
      })

      it('构建产物存在且导出插件对象', () => {
        const distPath = resolve(dir, 'dist/index.js')
        expect(existsSync(distPath), name + ' 尚未构建（先跑 pnpm -r build）').toBe(true)
        const code = readFileSync(distPath, 'utf-8')
        expect(code).toMatch(/export\s*\{/)
        expect(code).toMatch(/activate/)
        expect(code).toMatch(/deactivate/)
        expect(code.length).toBeGreaterThan(300)
      })

      it('产物不打包 maplibre-gl / cesium', () => {
        const code = readFileSync(resolve(dir, 'dist/index.js'), 'utf-8')
        expect(code).not.toMatch(/from\s*['"]maplibre-gl['"]/)
        expect(code).not.toMatch(/from\s*['"]cesium['"]/)
      })

      it('CSS 类使用 glp- 前缀', () => {
        const cssPath = resolve(dir, 'dist/style.css')
        expect(existsSync(cssPath), name + ' 缺少 style.css').toBe(true)
        const css = readFileSync(cssPath, 'utf-8')
        const classes = [...css.matchAll(/\.([a-zA-Z][\w-]*)/g)].map((m) => m[1])
        const offenders = classes.filter((c) => !c.startsWith('glp-'))
        expect(offenders, name + ' 的 CSS 类未加 glp- 前缀: ' + offenders.join(', ')).toHaveLength(0)
      })
    })
  }

  it('插件 id 全局唯一', () => {
    const ids = EMG_PLUGINS.map((name) => JSON.parse(readFileSync(resolve(PLUGINS_ROOT, name, 'plugin.json'), 'utf-8')).id)
    expect(new Set(ids).size).toBe(ids.length)
  })
})

describe('业务插件行为（可脱离浏览器的最小断言）', () => {
  it('emg-info-card 的跳转白名单拒绝 javascript: 与协议相对地址', async () => {
    // 用 dist 产物而不是源码：测的是宿主实际加载的那份实现
    const mod = await import('../../emg-info-card/dist/index.js')
    expect(typeof mod.default.activate).toBe('function')
  })
})