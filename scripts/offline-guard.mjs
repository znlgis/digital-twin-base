#!/usr/bin/env node
/**
 * 离线守卫（静态，可进 CI）。
 *
 * 动态出口审计（scripts/egress-live-audit.mjs）需要跑起来的真实 GeoLibre，CI 里没有；
 * 这个静态守卫负责在每次提交时把「离线化」的几处关键约束钉死，防止有人改回去：
 *
 *   1. GeoLibre 默认底图必须是本地路径，不能是外网 URL
 *   2. Cesium 默认影像必须是内置 natural-earth（不依赖 Ion token / 外网服务）
 *   3. deployment 的插件 registry 必须指向本地文件（否则启动即打 plugins.geolibre.app）
 *   4. 门户不能再自建引擎切换按钮 / 下发 setRenderer（那是 GeoLibre 自带菜单的职责）
 *   5. Nginx 必须代理 Cesium 的根路径资源（/cesium/**），否则三维模式资源 404
 *
 * 这些断言全部是可失败的正向检查——改回外网就会红，而不是「看着差不多」。
 */
import { readFileSync, existsSync } from 'node:fs'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..')
const failures = []
const checks = []

function read(rel) {
  const p = join(ROOT, rel)
  if (!existsSync(p)) throw new Error('文件不存在：' + rel)
  return readFileSync(p, 'utf8')
}

function check(name, fn) {
  try {
    const detail = fn()
    checks.push({ name, ok: true, detail })
  } catch (e) {
    checks.push({ name, ok: false, detail: e.message })
    failures.push(name + '：' + e.message)
  }
}

const CORE_CONSTANTS = 'geolibre-image/build-cache/geolibre-src/packages/core/src/types/constants.ts'
const PROJECT_CONSTANTS = 'geolibre-image/build-cache/geolibre-src/packages/core/src/project-constants.json'

// GeoLibre 源码树是 gitignore 的（下载解包产物），CI 里不存在。
// 所以这两项：本地有源码就校验「已打补丁」，没有就校验「补丁脚本仍声明了本地值」——
// 后者比前者弱，但保证 CI 仍然钉住「不许改回外网」这一意图；强校验在本地跑。
const hasSourceTree = () => existsSync(join(ROOT, CORE_CONSTANTS))

check('GeoLibre 默认底图指向本地 /basemap/style.json', () => {
  if (hasSourceTree()) {
    const src = read(CORE_CONSTANTS)
    const m = src.match(/export const DEFAULT_BASEMAP = "([^"]+)"/)
    if (!m) throw new Error('找不到 DEFAULT_BASEMAP 声明')
    if (!m[1].startsWith('/basemap/')) throw new Error('默认底图不是本地路径：' + m[1])
    return m[1] + '（已打补丁）'
  }
  // 无源码树（CI）：校验补丁脚本的目标值仍是本地路径
  const patch = read('scripts/patch-geolibre-offline.mjs')
  if (!patch.includes('DEFAULT_BASEMAP = "/basemap/style.json"')) {
    throw new Error('补丁脚本不再把默认底图改成本地路径')
  }
  return '/basemap/style.json（补丁声明）'
})

check('Cesium 默认影像是内置 natural-earth', () => {
  if (hasSourceTree()) {
    const json = JSON.parse(read(PROJECT_CONSTANTS))
    const value = json.DEFAULT_PROJECT_PREFERENCES?.map?.cesiumBasemap
    if (value !== 'natural-earth') throw new Error('cesiumBasemap = ' + String(value))
    return value + '（已打补丁）'
  }
  const patch = read('scripts/patch-geolibre-offline.mjs')
  if (!/"cesiumBasemap": "natural-earth"/.test(patch)) {
    throw new Error('补丁脚本不再把 Cesium 影像改成 natural-earth')
  }
  return 'natural-earth（补丁声明）'
})

check('插件 registry 指向本地文件', () => {
  for (const f of ['geolibre-image/deployment/dev.json', 'geolibre-image/deployment/prod.json']) {
    const json = JSON.parse(read(f))
    const url = json.plugins?.registryUrl
    if (!url || !url.startsWith('/')) throw new Error(f + ' 的 registryUrl 不是本地路径：' + String(url))
  }
  return '/plugin-registry.json'
})

check('门户不再自建引擎切换 / 不调用 setRenderer', () => {
  const src = read('portal/src/views/map/index.vue')
  if (/map-page__engine/.test(src)) throw new Error('门户仍有自建引擎切换容器')
  if (/setRenderer\s*\(/.test(src)) throw new Error('门户仍在调用 setRenderer')
  return 'portal 交给 GeoLibre 自带菜单'
})

check('Nginx 代理 Cesium 根路径资源', () => {
  const conf = read('deploy/nginx/conf.d/routes.conf')
  for (const prefix of ['cesium', 'basemaps-assets']) {
    if (!new RegExp('\\(' + prefix).test(conf) && !conf.includes(prefix)) {
      throw new Error('routes.conf 缺少 ' + prefix + ' 前缀代理')
    }
  }
  return 'cesium / basemaps-assets 已代理'
})

check('离线镜像构建脚本存在且覆盖前端', () => {
  const df = read('geolibre-image/Dockerfile.offline')
  if (!df.includes('COPY dist-offline/')) throw new Error('Dockerfile.offline 未覆盖前端产物')
  if (!df.includes('rm -rf /usr/share/nginx/html')) throw new Error('Dockerfile.offline 未清理旧前端（会残留旧 chunk）')
  return 'Dockerfile.offline 就绪'
})

check('离线补丁脚本锚点仍有效（上游升级后能立刻发现）', () => {
  // 补丁脚本是「换机器重建也不退回外网」的唯一保证：它必须能识别当前源码状态。
  // 这里只做存在性与锚点检查，真正应用在 geolibre-image/build.sh --offline 里。
  const src = read('scripts/patch-geolibre-offline.mjs')
  if (!src.includes('default-basemap')) throw new Error('补丁脚本缺 default-basemap')
  if (!src.includes('cesium-basemap')) throw new Error('补丁脚本缺 cesium-basemap')
  if (!existsSync(join(ROOT, 'scripts/stage-geolibre-dist.py'))) throw new Error('缺少 dist 组装脚本')
  return '2 条补丁 + 组装脚本'
})

check('三维 tileset 占位数据存在（保证 /3dtiles/ 可加载）', () => {
  for (const code of ['demo_osgb', 'demo_bim']) {
    const rel = 'deploy/3dtiles/' + code + '/tileset.json'
    const json = JSON.parse(read(rel))
    if (!json.root) throw new Error(rel + ' 缺 root')
  }
  return 'demo_osgb / demo_bim'
})

for (const c of checks) {
  console.log((c.ok ? 'PASS' : 'FAIL') + '  ' + c.name + '  [' + c.detail + ']')
}
if (failures.length) {
  console.error('\n' + failures.length + ' 项离线守卫失败（改回外网依赖会在这里红）')
  process.exit(1)
}
console.log('\n全部 ' + checks.length + ' 项离线守卫通过')
