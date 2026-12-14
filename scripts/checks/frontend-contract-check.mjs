#!/usr/bin/env node
/**
 * 前端 / 构建链契约检查（静态）。
 *
 * <p>补充 `offline-guard.mjs`：那个脚本守的是「离线化」，这里守的是
 * 「几处曾经靠人工发现、否则会静默失效」的接线点。每一条都对应一次真实缺陷：</p>
 *
 * <ul>
 *   <li>三维检查用 layerId 而不是 layerCode → 后端恒返回「tileset 不存在」</li>
 *   <li>插件不调 setBasemap → 内网底图不生效，地图退回外网样式</li>
 *   <li>镜像里不覆盖 sw.js → PWA 旧缓存把改过的页面供给用户</li>
 *   <li>平台插件清单不是 8 项 → 部分插件不加载；业务插件混入 → 平台与业务版本被绑死</li>
 *   <li>镜像 tag 与 VERSION 不一致 → 现场拉到不存在的镜像</li>
 * </ul>
 *
 * <p>这些是「字符串级」断言：能抓住接线断开，抓不住语义正确。真正的行为验证在
 * 单测（useLayerStack / GisLayerService）与 E2E 里。</p>
 */
import { readFileSync, existsSync } from 'node:fs'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..', '..')
const failures = []
const checks = []

function read(rel) {
  const p = join(ROOT, rel)
  if (!existsSync(p)) throw new Error('文件不存在：' + rel)
  return readFileSync(p, 'utf8')
}

function check(name, fn) {
  try {
    checks.push({ name, ok: true, detail: fn() })
  } catch (e) {
    checks.push({ name, ok: false, detail: e.message })
    failures.push(name + '：' + e.message)
  }
}

check('地图页三维可用性检查传 layerCode（传 layerId 会恒判不可用）', () => {
  const src = read('portal/src/views/map/index.vue')
  if (!/checkTileset\(item\.layerCode\)/.test(src)) {
    // 允许的另一种写法：checkTileset(item.layerCode || ...)，但必须以 layerCode 为主
    if (/checkTileset\(/.test(src) && !/checkTileset\([^)]*layerCode/.test(src)) {
      throw new Error('checkTileset 未使用 layerCode')
    }
    throw new Error('找不到 checkTileset(item.layerCode) 调用')
  }
  return 'layerCode'
})

check('三维服务地址按 layerCode 拼 /3dtiles/', () => {
  const src = read('portal/src/views/map/index.vue')
  if (!/\/3dtiles\/' \+ encodeURIComponent\(item\.layerCode/.test(src)) {
    throw new Error('/3dtiles/ 路径未按 layerCode 拼')
  }
  return 'layerCode'
})

check('图层目录插件在激活时调用 setBasemap（内网底图生效的前提）', () => {
  const src = read('geolibre-plugins/packages/geolibre-layer-catalog/src/index.ts')
  if (!/app\.setBasemap\(/.test(src)) {
    throw new Error('插件未调用 app.setBasemap，底图不会被切到内网样式')
  }
  if (!/LOCAL_BASEMAP_STYLE/.test(src)) {
    throw new Error('缺少本地底图样式常量（LOCAL_BASEMAP_STYLE）')
  }
  return 'setBasemap + 本地样式'
})

check('离线镜像用 kill-sw 覆盖 sw.js（否则旧 PWA 缓存供旧页面）', () => {
  const df = read('geolibre-image/Dockerfile.offline')
  if (!/COPY kill-sw\.js \/usr\/share\/nginx\/html\/sw\.js/.test(df)) {
    throw new Error('Dockerfile.offline 未用 kill-sw.js 覆盖 sw.js')
  }
  if (!existsSync(join(ROOT, 'geolibre-image/kill-sw.js'))) {
    throw new Error('缺少 geolibre-image/kill-sw.js')
  }
  return 'kill-sw 覆盖 sw.js'
})

check('平台镜像只内置 8 个 geolibre-* 插件（业务插件不得混入）', () => {
  const src = read('scripts/stage-geolibre-dist.py')
  const m = src.match(/NAMES = \[([^\]]+)\]/)
  if (!m) throw new Error('stage-geolibre-dist.py 里找不到 NAMES 列表')
  const names = m[1].split(',').map((s) => s.trim().replace(/'/g, '')).filter(Boolean)
  if (names.length !== 8) throw new Error('平台插件清单应为 8 项，实际 ' + names.length)
  // 8 个目录必须真实存在，否则镜像构建时会缺插件
  for (const n of names) {
    const dir = 'geolibre-plugins/packages/' + n
    if (!existsSync(join(ROOT, dir))) throw new Error('插件目录不存在：' + dir)
  }
  // 业务插件（emg-*）不得进入平台派生镜像。
  // 依据 V1.3 §4.9.6：平台单独升级只替换平台镜像、业务容器不重建；
  // 一旦业务插件被打进平台镜像，两者版本就绑死了，回滚口径同时失效。
  const leaked = names.filter((n) => n.startsWith('emg-'))
  if (leaked.length > 0) {
    throw new Error('业务插件混入平台镜像清单：' + leaked.join(', ') + '（应改由 deploy/business 分发）')
  }
  return names.length + ' 项'
})

check('六个业务插件（emg-*）目录与 plugin.json 齐备', () => {
  const expected = [
    'emg-collab-room', 'emg-plot-draw', 'emg-symbol-library',
    'emg-plot-timeline', 'emg-info-card', 'emg-scene-effect'
  ]
  for (const n of expected) {
    const dir = join(ROOT, 'geolibre-plugins/packages', n)
    if (!existsSync(dir)) throw new Error('业务插件目录缺失：' + n)
    const manifest = join(dir, 'plugin.json')
    if (!existsSync(manifest)) throw new Error('业务插件缺少 plugin.json：' + n)
    const json = JSON.parse(readFileSync(manifest, 'utf8'))
    // id 必须与目录同名，否则宿主按 id 加载会找不到
    if (json.id !== n) throw new Error(`${n} 的 plugin.json id 为 ${json.id}，应与目录同名`)
  }
  return expected.length + ' 项'
})

check('GEOLIBRE_EMBED_ORIGINS 与门户/管理端实际端口一致', () => {
  const deploy = JSON.parse(read('geolibre-image/deployment/dev.json'))
  const origins = deploy.sharing?.embedOrigins ?? []
  if (!origins.length) throw new Error('deployment/dev.json 缺少 embedOrigins')
  // 必须精确包含演示入口 http://127.0.0.1:3000：
  // 只要求「某个 :3000」太松（localhost:3000 也算），而 iframe 握手校验的是来源字符串，
  // 少了 127.0.0.1 这一条，浏览器从 127.0.0.1 打开门户时握手就会被拒。
  const required = 'http://127.0.0.1:3000'
  if (!origins.includes(required)) {
    throw new Error('embedOrigins 未包含 ' + required + '（iframe 握手会失败）')
  }
  return origins.length + ' 个来源'
})

check('镜像 tag：VERSION 里的 IMAGE_TAG 与基础镜像命名规则一致', () => {
  const version = read('geolibre-image/VERSION')
  const imageTag = /^IMAGE_TAG=(.+)$/m.exec(version)
  const baseTag = /^BASE_IMAGE_TAG=(.+)$/m.exec(version)
  if (!imageTag || !baseTag) throw new Error('VERSION 缺少 IMAGE_TAG / BASE_IMAGE_TAG')
  if (!/^geolibre:3\.13\.0-cn\.\d+$/.test(imageTag[1].trim())) {
    throw new Error('IMAGE_TAG 命名不符合 geolibre:3.13.0-cn.N：' + imageTag[1])
  }
  if (imageTag[1].trim() === baseTag[1].trim()) {
    throw new Error('派生镜像 tag 不能等于基础镜像 tag')
  }
  return imageTag[1].trim() + ' ← ' + baseTag[1].trim()
})

for (const c of checks) console.log((c.ok ? 'PASS' : 'FAIL') + '  ' + c.name + '  [' + c.detail + ']')
if (failures.length) {
  console.error('\n' + failures.length + ' 项前端/构建契约失败')
  process.exit(1)
}
console.log('\n全部 ' + checks.length + ' 项前端契约检查通过')
