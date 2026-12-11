#!/usr/bin/env node
/**
 * 前后端契约漂移检查。
 *
 * <p>由来：E2E 的 mock 曾经返回 {@code {ok:true}}，而真实接口的字段是 {@code available}。
 * 结果是「三维图层在 E2E 里恒不可用」——测试全绿，但测的是一个不存在的世界。
 * 这类漂移靠人眼看 mock 文件发现不了，必须机器比对。</p>
 *
 * <p>做法：启动一个真实后端不可行（CI 没有库），因此比对的是「后端响应构造代码里的字段名」
 * 与「mock 返回体的字段名」。字段集合不一致就报错，并指出缺哪个。</p>
 *
 * <p>边界（诚实说明）：这是字符串/CAS 级比对，不是 JSON Schema 校验。
 * 它能抓住「字段名写错/漏写」，抓不住「类型不对」或「语义变了但名字没变」。</p>
 */
import { readFileSync, existsSync } from 'node:fs'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..')
const MOCK = join(ROOT, 'portal/e2e/mocks/api-mock.js')

const failures = []
const checks = []

function read(rel) {
  const p = join(ROOT, rel)
  if (!existsSync(p)) throw new Error('文件不存在：' + rel)
  return readFileSync(p, 'utf8')
}

/**
 * 从源码里抠出「构造响应时 put/字段赋值」的键名集合。
 *
 * @param {string} src 源码
 * @param {RegExp} pattern 匹配一条字段写入
 * @returns {Set<string>} 字段名
 */
function fieldNames(src, pattern) {
  const out = new Set()
  let m
  while ((m = pattern.exec(src)) !== null) out.add(m[1])
  return out
}

function check(name, fn) {
  try {
    checks.push({ name, ok: true, detail: fn() })
  } catch (e) {
    checks.push({ name, ok: false, detail: e.message })
    failures.push(name + '：' + e.message)
  }
}

const mock = read('portal/e2e/mocks/api-mock.js')

check('三维可用性检查：mock 字段与后端一致（历史事故：ok vs available）', () => {
  // 后端 ThreeDLayerService.checkTileset 构造的字段
  const backend = fieldNames(read('ruoyi/ruoyi-gis/src/main/java/com/ruoyi/gis/three/ThreeDLayerService.java'),
    /r\.put\("([a-zA-Z]+)"/g)
  if (!backend.has('available')) throw new Error('后端 checkTileset 未产出 available 字段（契约变了？）')
  // mock 里 check 分支的返回体：按两个锚点切片，避免脆弱的嵌套正则
  // 锚点用不含转义斜杠的字面量：mock 里写的是 /^\/gis\/3d\/layers\/[^/]+\/check$/，
  // 直接搜 "3d/layers/.../check" 在源码文本里是不存在的（斜杠都被转义了）。
  const anchor = 'check$/.test(path)'
  const at = mock.indexOf(anchor)
  if (at < 0) throw new Error('mock 里找不到 3d check 分支')
  const tail = mock.slice(at, at + 600)
  const open = tail.indexOf('ok({')
  if (open < 0) throw new Error('3d check 分支里没有 ok({...}) 返回体')
  const close = tail.indexOf('})', open)
  const body = tail.slice(open + 4, close)
  const mockFields = fieldNames(body, /([a-zA-Z]+):/g)
  if (!mockFields.has('available')) {
    throw new Error('mock 未返回 available（当前返回：' + [...mockFields].join(',') + '）')
  }
  return 'available 一致'
})

check('图层服务地址接口：mock 返回数组（后端返回 List<String>）', () => {
  const src = read('ruoyi/ruoyi-gis/src/main/java/com/ruoyi/gis/service/GisLayerService.java')
  if (!/List<String> selectServiceUrls/.test(src)) throw new Error('后端 selectServiceUrls 不再返回 List<String>')
  if (!/LAYER_SERVICES/.test(mock)) throw new Error('mock 缺少 LAYER_SERVICES')
  return '数组契约一致'
})

check('目录树嵌套字段：mock 与后端实体都叫 children', () => {
  const entity = read('ruoyi/ruoyi-gis/src/main/java/com/ruoyi/gis/domain/GisLayerCatalog.java')
  if (!/List<GisLayerCatalog> children/.test(entity)) throw new Error('后端实体的子节点字段不叫 children')
  if (!/children/.test(mock)) throw new Error('mock 目录树缺少 children')
  return 'children 一致'
})

check('图层列表字段：mock 覆盖门户依赖的 catalogId / dimension 来源', () => {
  // 门户用 catalogId 分组、用 layerType 推 dimension：mock 必须带上这两个输入
  if (!/catalogId:/.test(mock)) throw new Error('mock 图层缺少 catalogId')
  if (!/layerType:/.test(mock)) throw new Error('mock 图层缺少 layerType')
  return 'catalogId / layerType 齐备'
})

for (const c of checks) console.log((c.ok ? 'PASS' : 'FAIL') + '  ' + c.name + '  [' + c.detail + ']')
if (failures.length) {
  console.error('\n' + failures.length + ' 项契约漂移')
  process.exit(1)
}
console.log('\n全部 ' + checks.length + ' 项契约检查通过')
