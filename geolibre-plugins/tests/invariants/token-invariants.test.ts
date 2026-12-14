import { describe, it, expect } from 'vitest'
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'

/**
 * 插件令牌读取的补充不变量（新增于变异登记表扩充）。
 *
 * <p>既有的 token-contract.test.ts 覆盖了「localStorage → Cookie」回退链，但没有覆盖
 * Cookie 值是 JSON 引号串的形态：门户/宿主用 JSON.stringify 写 Cookie 时，插件若不
 * 解包就会把引号带进 Authorization 头，接口恒 401，而契约测试完全看不出来。</p>
 *
 * <p>做法与既有契约测试一致：从生产源码里抽出 readToken，在伪 DOM 里求值，
 * 测的是生产代码本身，不是抄进测试里的一份副本。</p>
 */

const PLUGINS_ROOT = resolve(__dirname, '../..')

/** 读取令牌的 6 个插件（layer-catalog / compare 不读令牌） */
const TOKEN_PLUGINS = [
  'geolibre-3d-tools',
  'geolibre-feature-panel',
  'geolibre-print-helper',
  'geolibre-quick-add',
  'geolibre-scene-link',
  'geolibre-symbols'
]

/**
 * 从插件源码抽出 readToken 函数体并抹掉 TS 返回类型注解。
 *
 * @param {string} plugin 插件目录名
 * @returns {string} 可直接求值的 JS
 */
function extractReadToken(plugin) {
  const src = readFileSync(resolve(PLUGINS_ROOT, 'packages', plugin, 'src/index.ts'), 'utf-8')
  const start = src.indexOf('function readToken(')
  if (start < 0) throw new Error(plugin + ' 里找不到 readToken')
  let depth = 0
  let i = src.indexOf('{', start)
  for (; i < src.length; i++) {
    if (src[i] === '{') depth++
    else if (src[i] === '}') {
      depth--
      if (depth === 0) {
        return src.slice(start, i + 1).replace(/\)\s*:\s*[A-Za-z_$][\w$<>\[\] |]*\s*\{/, ') {')
      }
    }
  }
  throw new Error(plugin + ' 的 readToken 花括号不配平')
}

/**
 * 在伪 DOM 里执行 readToken。
 *
 * @param {string} plugin 插件名
 * @param {{storage: string|null, cookie: string}} env 环境
 * @returns {string|null} 令牌
 */
function callReadToken(plugin, env) {
  const fakeWindow = { localStorage: { getItem: (k) => (k === 'Admin-Token' ? env.storage : null) } }
  const fakeDocument = { cookie: env.cookie }
  // eslint-disable-next-line no-new-func
  const fn = new Function('window', 'document', extractReadToken(plugin) + '\nreturn readToken();')
  return fn(fakeWindow, fakeDocument)
}

describe('插件令牌读取：Cookie 的 JSON 引号串形态', () => {
  for (const plugin of TOKEN_PLUGINS) {
    it(plugin + ' 解包 Cookie 里的 JSON 引号串', () => {
      // 宿主若用 JSON.stringify 写 Cookie，浏览器里存的是 %22quoted%22
      const cookie = 'Admin-Token=' + encodeURIComponent('"quoted-cookie-token"')
      expect(callReadToken(plugin, { storage: null, cookie })).toBe('quoted-cookie-token')
    })
  }

  it('Cookie 中间位置 + 前后有其它键时仍能取出并解码', () => {
    const cookie = 'a=1; Admin-Token=' + encodeURIComponent('mid.token-v2') + '; z=9'
    expect(callReadToken('geolibre-symbols', { storage: null, cookie })).toBe('mid.token-v2')
  })
})
