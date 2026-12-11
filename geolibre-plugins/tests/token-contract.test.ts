import { describe, it, expect, beforeEach } from 'vitest'
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'

/**
 * 插件「读取宿主令牌」行为契约。
 *
 * <h3>为什么需要这个测试</h3>
 * <p>6 个插件各自内联了一份 {@code readToken}：先读 localStorage，读不到再从 Cookie 解析
 * Admin-Token。历史缺陷 {@code 163db53} 就是「管理端只写 Cookie、插件只读 localStorage」，
 * 表现为插件调接口恒 401，而契约测试（只校验 plugin.json 与产物导出）完全看不见。</p>
 *
 * <h3>为什么不抽公共函数</h3>
 * <p>抽包要改 6 个插件的构建与依赖，风险大于收益；而且真正要守的是「行为一致」，
 * 不是「代码只有一份」。这里用源码抽取 + 沙箱求值，直接测生产代码本身 ——
 * 如果只是把 readToken 抄进测试文件，就成了同义反复（改动生产代码测试照样绿）。</p>
 */

const PLUGINS_ROOT = resolve(__dirname, '../packages')

/** 需要校验的插件（layer-catalog / compare 不读令牌，故不列入） */
const TOKEN_PLUGINS = [
  'geolibre-3d-tools',
  'geolibre-feature-panel',
  'geolibre-print-helper',
  'geolibre-quick-add',
  'geolibre-scene-link',
  'geolibre-symbols'
]

/**
 * 从插件源码里抽出 readToken 函数体。
 *
 * <p>返回的是「已抹掉 TS 类型注解的可直接求值 JS」，
 * 否则 new Function 会在 {@code ): string | null &#123;} 处报语法错误。</p>
 *
 * @param {string} plugin 插件目录名
 * @returns {string} 函数源码（JS）
 */
function extractReadToken(plugin) {
  const src = readFileSync(resolve(PLUGINS_ROOT, plugin, 'src/index.ts'), 'utf-8')
  const start = src.indexOf('function readToken(')
  if (start < 0) throw new Error(plugin + ' 里找不到 readToken')
  // 从函数名开始做花括号配平，截到函数结束
  let depth = 0
  let i = src.indexOf('{', start)
  const from = i
  for (; i < src.length; i++) {
    if (src[i] === '{') depth++
    else if (src[i] === '}') {
      depth--
      if (depth === 0) {
        // 源码是 TypeScript，而 new Function 只吃 JS：
        // 去掉返回类型注解（形如 "): string | null {"），参数里目前没有类型注解。
        return src.slice(start, i + 1).replace(/\)\s*:\s*[A-Za-z_$][\w$<>\[\] |]*\s*\{/, ') {')
      }
    }
  }
  throw new Error(plugin + ' 的 readToken 花括号不配平（从 ' + from + ' 开始）')
}

/**
 * 在伪 DOM 沙箱里执行某插件的 readToken。
 *
 * @param {string} plugin 插件名
 * @param {object} env 环境：{ storage, cookie }
 * @returns {string|null} 返回值
 */
function callReadToken(plugin, env) {
  const code = extractReadToken(plugin)
  const fakeWindow = {
    localStorage: { getItem: (k) => (k === 'Admin-Token' ? env.storage : null) }
  }
  const fakeDocument = { cookie: env.cookie }
  // eslint-disable-next-line no-new-func
  const fn = new Function('window', 'document', code + '\nreturn readToken();')
  return fn(fakeWindow, fakeDocument)
}

describe('插件令牌读取行为契约（历史缺陷 163db53）', () => {
  for (const plugin of TOKEN_PLUGINS) {
    describe(plugin, () => {
      it('localStorage 有值：直接返回，不依赖 Cookie', () => {
        expect(callReadToken(plugin, { storage: 'storage-token', cookie: '' })).toBe('storage-token')
      })

      it('localStorage 为空：回退读 Cookie（管理端只写 Cookie 的场景）', () => {
        expect(callReadToken(plugin, { storage: null, cookie: 'Admin-Token=cookie-token' })).toBe('cookie-token')
      })

      it('Cookie 在中间位置也能取出（不依赖它是第一个键）', () => {
        expect(callReadToken(plugin, { storage: null, cookie: 'theme=dark; Admin-Token=mid-token; other=x' })).toBe('mid-token')
      })

      it('Cookie 值被 URI 编码时正确解码', () => {
        expect(callReadToken(plugin, { storage: null, cookie: 'Admin-Token=a%2Bb' })).toBe('a+b')
      })

      it('localStorage 值若是 JSON 字符串（带引号）能解包', () => {
        // 门户用 localStorage.setItem('Admin-Token', token) 写裸串；但有的宿主会写 JSON.stringify 结果，
        // 插件对两种形态都要能读（早期实现就是栽在「只认裸串」上）。
        expect(callReadToken(plugin, { storage: '"quoted-token"', cookie: '' })).toBe('quoted-token')
      })

      it('Cookie 值经 URI 编码（js-cookie 写入会编码）能正确解码', () => {
        // 门户用 js-cookie 写 Cookie，它内部 encodeURIComponent；插件必须先解码再比较。
        expect(callReadToken(plugin, { storage: null, cookie: 'Admin-Token=' + encodeURIComponent('cookie.token-v1') }))
          .toBe('cookie.token-v1')
      })

      it('都取不到时返回 null，且不抛异常', () => {
        expect(callReadToken(plugin, { storage: null, cookie: '' })).toBeNull()
      })
    })
  }
})
