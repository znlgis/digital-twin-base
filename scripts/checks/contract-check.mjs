#!/usr/bin/env node
/**
 * 前后端契约漂移检查。
 *
 * <p>由来：E2E 的 mock 曾经返回 {@code {ok:true}}，而真实接口的字段是 {@code available}。
 * 结果是「三维图层在 E2E 里恒不可用」——测试全绿，但测的是一个不存在的世界。
 * 这类漂移靠人眼看 mock 文件发现不了，必须机器比对。</p>
 *
 * <p>做法：启动一个真实后端不可行（CI 没有库）。后端侧从响应构造代码里提取字段名；
 * mock 侧不再对源码做子串匹配（注释里的 children:、别的分支里的 layerType: 都会放绿），
 * 而是 import 真实 mock 模块、装上假 page 捕获路由处理器，按门户真实会请求的路径
 * 调用它，对**真实返回体**做字段/类型/嵌套结构断言。</p>
 *
 * <p>边界（诚实说明）：后端侧仍是源码字段名提取；既验证不了 Java 运行期取值，
 * 也不校验字段类型是否与后端 Java 类型严格一致（只校验 mock 返回体本身的结构）。</p>
 */
import { readFileSync, existsSync } from 'node:fs'
import { join, dirname } from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..', '..')
const MOCK = join(ROOT, 'portal/e2e/mocks/api-mock.js')

const failures = []
const checks = []

function read(rel) {
  const p = join(ROOT, rel)
  if (!existsSync(p)) throw new Error('文件不存在：' + rel)
  return readFileSync(p, 'utf8')
}

/**
 * 从源码里抠出「构造响应时 put/字段赋值」的键名集合（用于后端 Java 源码）。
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

async function check(name, fn) {
  try {
    checks.push({ name, ok: true, detail: await fn() })
  } catch (e) {
    checks.push({ name, ok: false, detail: e.message })
    failures.push(name + '：' + e.message)
  }
}

/**
 * 给真实 mock 模块装一个假 page，拿到 installApiMock 注册的 /api/** 路由处理器。
 *
 * @param {object} mod api-mock.js 的模块命名空间
 * @returns {Promise<{call:(path:string, method?:string)=>Promise<{status:number, body:object}>}>} 调用器
 */
async function createMockClient(mod) {
  if (typeof mod.installApiMock !== 'function') throw new Error('api-mock.js 未导出 installApiMock')
  const handlers = []
  const page = {
    route: async (pattern, handler) => { handlers.push({ pattern, handler }) }
  }
  await mod.installApiMock(page)
  const apiHandler = handlers.find((h) => String(h.pattern).includes('/api/'))
  if (!apiHandler) throw new Error('installApiMock 没有注册 /api/** 路由处理器')
  return {
    async call(path, method = 'GET') {
      const request = {
        url: () => 'http://mock.local/api' + path,
        method: () => method,
        postData: () => null,
        postDataJSON: () => null
      }
      let captured = null
      const route = {
        request: () => request,
        fulfill: async (resp) => { captured = resp }
      }
      await apiHandler.handler(route)
      if (!captured) throw new Error('mock 没有响应 ' + method + ' ' + path)
      let body
      try { body = JSON.parse(captured.body) } catch (e) { throw new Error('mock 响应不是合法 JSON：' + method + ' ' + path) }
      return { status: captured.status, body }
    }
  }
}

let mockApi = null
let mockLoadError = null
try {
  const mockModule = await import(pathToFileURL(MOCK).href)
  mockApi = await createMockClient(mockModule)
} catch (e) {
  mockLoadError = e
}

/** 取已加载的 mock 调用器；加载失败时让每条检查都给出同一根因。 */
function requireMock() {
  if (mockLoadError) throw new Error('无法加载 E2E mock（' + MOCK + '）：' + mockLoadError.message)
  return mockApi
}

await check('三维可用性检查：mock 字段与后端一致（历史事故：ok vs available）', async () => {
  // 后端 ThreeDLayerService.checkTileset 构造的字段
  const backend = fieldNames(read('ruoyi/ruoyi-gis/src/main/java/com/ruoyi/gis/three/ThreeDLayerService.java'),
    /r\.put\("([a-zA-Z]+)"/g
  )
  if (!backend.has('available')) throw new Error('后端 checkTileset 未产出 available 字段（契约变了？）')
  // 走 mock 的真实路由处理器，拿门户实际会收到的 JSON
  const { body } = await requireMock().call('/gis/3d/layers/fs_osgb/check')
  const data = body && body.data
  if (!data || typeof data !== 'object' || Array.isArray(data)) {
    throw new Error('mock 三维检查未返回对象：' + JSON.stringify(data))
  }
  const mockFields = new Set(Object.keys(data))
  if (!mockFields.has('available')) {
    throw new Error('mock 未返回 available（当前返回：' + [...mockFields].join(',') + '）')
  }
  if (typeof data.available !== 'boolean') {
    throw new Error('mock 的 available 不是布尔值：' + JSON.stringify(data.available))
  }
  // mock 造的字段必须是后端真的会产出的字段，不能凭空多出 ok 之类的别名
  const invented = [...mockFields].filter((k) => !backend.has(k))
  if (invented.length) throw new Error('mock 返回了后端未产出的字段：' + invented.join(', '))
  return 'available 一致'
})

await check('图层服务地址接口：mock 返回数组（后端返回 List<String>）', async () => {
  const src = read('ruoyi/ruoyi-gis/src/main/java/com/ruoyi/gis/service/GisLayerService.java')
  if (!/List<String> selectServiceUrls/.test(src)) throw new Error('后端 selectServiceUrls 不再返回 List<String>')
  const api = requireMock()
  const layersRes = await api.call('/gis/layer/page')
  const layers = layersRes.body && layersRes.body.data
  if (!Array.isArray(layers) || layers.length === 0) throw new Error('mock 图层列表不是非空数组，无法校验服务地址契约')
  let nonEmpty = 0
  for (const layer of layers) {
    const { body, status } = await api.call('/gis/layer/' + layer.layerId + '/services')
    if (status !== 200 || !body || body.code !== 200) {
      throw new Error('mock /gis/layer/' + layer.layerId + '/services 响应异常：' + JSON.stringify(body))
    }
    const data = body.data
    if (!Array.isArray(data)) {
      throw new Error('mock /gis/layer/' + layer.layerId + '/services 返回的不是数组：' + JSON.stringify(data))
    }
    if (!data.every((u) => typeof u === 'string')) {
      throw new Error('mock /gis/layer/' + layer.layerId + '/services 的数组含非字符串元素（后端为 List<String>）')
    }
    if (data.length) nonEmpty++
  }
  if (nonEmpty === 0) throw new Error('mock 没有任何图层返回非空服务地址，数组契约检查在空数据上空转')
  return '数组契约一致（' + layers.length + ' 个图层，' + nonEmpty + ' 个有地址）'
})

await check('目录树嵌套字段：mock 与后端实体都叫 children', async () => {
  const entity = read('ruoyi/ruoyi-gis/src/main/java/com/ruoyi/gis/domain/GisLayerCatalog.java')
  if (!/List<GisLayerCatalog> children/.test(entity)) throw new Error('后端实体的子节点字段不叫 children')
  const { body } = await requireMock().call('/gis/catalog/tree')
  const tree = body && body.data
  if (!Array.isArray(tree) || tree.length === 0) throw new Error('mock 目录树不是非空数组：' + JSON.stringify(tree))
  let nodes = 0
  let leaves = 0
  const walk = (list, trail) => {
    if (!Array.isArray(list)) throw new Error('mock 目录树的 children 不是数组（' + trail + '）')
    for (const n of list) {
      nodes++
      if (!Object.prototype.hasOwnProperty.call(n, 'children') || !Array.isArray(n.children)) {
        throw new Error('mock 目录节点 ' + JSON.stringify(n.catalogId) + ' 缺少 children 数组（字段名漂移？）')
      }
      if (n.children.length === 0) leaves++
      else walk(n.children, trail + ' > ' + n.catalogName)
    }
  }
  walk(tree, 'root')
  if (nodes === 0) throw new Error('mock 目录树为空')
  // 至少要有一个真正的子节点（挂在 root 以下的节点），否则 children 嵌套契约没被真实覆盖
  if (nodes <= tree.length) throw new Error('mock 目录树没有嵌套子目录，children 契约未被真实覆盖')
  return 'children 一致（' + nodes + ' 节点，' + (nodes - tree.length) + ' 个嵌套节点，' + leaves + ' 个叶子）'
})

await check('图层列表字段：mock 覆盖门户依赖的 catalogId / dimension 来源', async () => {
  const api = requireMock()
  const layersRes = await api.call('/gis/layer/page')
  const layers = layersRes.body && layersRes.body.data
  if (!Array.isArray(layers) || layers.length === 0) throw new Error('mock 图层列表不是非空数组：' + JSON.stringify(layers))
  for (const layer of layers) {
    if (!Object.prototype.hasOwnProperty.call(layer, 'catalogId') || layer.catalogId == null) {
      throw new Error('mock 图层 ' + JSON.stringify(layer.layerId) + ' 缺少 catalogId（门户按它分组）')
    }
    if (typeof layer.layerType !== 'string' || !layer.layerType) {
      throw new Error('mock 图层 ' + JSON.stringify(layer.layerId) + ' 缺少 layerType（门户据此推 dimension）')
    }
  }
  // catalogId 必须能落到目录树的真实节点上，否则门户会把它们全归「未分类」
  const treeRes = await api.call('/gis/catalog/tree')
  const known = new Set()
  const collect = (list) => {
    if (!Array.isArray(list)) return
    for (const n of list) { known.add(n.catalogId); collect(n.children) }
  }
  collect(treeRes.body && treeRes.body.data)
  const orphans = layers.filter((l) => !known.has(l.catalogId))
  if (orphans.length) {
    throw new Error('mock 图层的 catalogId 不在目录树里：' + orphans.map((l) => l.layerId + '→' + l.catalogId).join(', '))
  }
  return 'catalogId / layerType 齐备（' + layers.length + ' 个图层，catalogId 均可解析）'
})

for (const c of checks) console.log((c.ok ? 'PASS' : 'FAIL') + '  ' + c.name + '  [' + c.detail + ']')
if (failures.length) {
  console.error('\n' + failures.length + ' 项契约漂移')
  process.exit(1)
}
console.log('\n全部 ' + checks.length + ' 项契约检查通过')
