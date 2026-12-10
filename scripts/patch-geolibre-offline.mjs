#!/usr/bin/env node
/**
 * 离线改造补丁（幂等）。
 *
 * 为什么要有这个脚本：离线化必须改 GeoLibre 源码里的 4 处默认值（默认底图、
 * Cesium 影像、插件 registry、以及构建产物里的插件清单），但源码目录
 * geolibre-image/build-cache/geolibre-src 是 gitignore 的（下载解包产物），
 * 补丁不能只活在构建机上 —— 否则换台机器重建就退回外网依赖。
 *
 * 用法：node scripts/patch-geolibre-offline.mjs [--check]
 *   --check  只检查不改（CI 守卫用），有未应用的补丁时退出码 1
 */
import { readFileSync, writeFileSync, existsSync } from 'node:fs'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = dirname(dirname(fileURLToPath(import.meta.url)))
const SRC = join(ROOT, 'geolibre-image/build-cache/geolibre-src')
const CHECK_ONLY = process.argv.includes('--check')

/** 每条补丁：文件、原文、替换、说明。原文必须是上游原文（解包后即如此）。 */
const PATCHES = [
  {
    id: 'default-basemap',
    file: 'packages/core/src/types/constants.ts',
    // 语义判定：只要默认值已经是本地 /basemap/ 路径就算已应用，
    // 不比对注释文本（注释可随维护调整，不应让幂等检查误报）。
    appliedWhen: (src) => /export const DEFAULT_BASEMAP = "\/basemap\//.test(src),
    from: 'export const DEFAULT_BASEMAP = "https://tiles.openfreemap.org/styles/liberty";',
    to: `/**
 * 默认底图：改为部署侧提供的本地 MapLibre 样式（/basemap/style.json）。
 *
 * 【本项目定制】上游默认值 https://tiles.openfreemap.org/styles/liberty 在内网不可达，
 * 且会在插件 setBasemap 生效前先发出 50+ 个外网请求（style/字体/sprite/瓦片），
 * 离线验收「外网请求 = 0」时全部计违规。底图数据由 pg_tileserv 提供，换数据不用改这里。
 */
export const DEFAULT_BASEMAP = "/basemap/style.json";`,
  },
  {
    id: 'cesium-basemap',
    file: 'packages/core/src/project-constants.json',
    appliedWhen: (src) => /"cesiumBasemap":\s*"natural-earth"/.test(src),
    from: '"cesiumBasemap": "bing-aerial"',
    to: '"cesiumBasemap": "natural-earth"',
    note: 'natural-earth 是 Cesium 内置离线纹理；bing/Esri 都需要外网',
  },
]

const results = []
for (const p of PATCHES) {
  const abs = join(SRC, p.file)
  if (!existsSync(abs)) {
    results.push({ id: p.id, status: 'missing-file', file: p.file })
    continue
  }
  const src = readFileSync(abs, 'utf8')
  const applied = p.appliedWhen ? p.appliedWhen(src) : src.includes(p.to)
  if (applied) {
    results.push({ id: p.id, status: 'already-applied' })
    continue
  }
  if (!src.includes(p.from)) {
    results.push({ id: p.id, status: 'anchor-not-found', file: p.file })
    continue
  }
  if (CHECK_ONLY) {
    results.push({ id: p.id, status: 'not-applied' })
    continue
  }
  writeFileSync(abs, src.replace(p.from, p.to))
  results.push({ id: p.id, status: 'applied' })
}

for (const r of results) {
  console.log((r.status === 'applied' || r.status === 'already-applied' ? 'OK  ' : 'FAIL') + '  ' + r.id + '  (' + r.status + ')')
}

const bad = results.filter((r) => r.status === 'anchor-not-found' || r.status === 'missing-file' || (CHECK_ONLY && r.status === 'not-applied'))
if (bad.length) {
  console.error('\n' + bad.length + ' 条补丁未就位。上游源码变动时需更新 scripts/patch-geolibre-offline.mjs 的锚点。')
  process.exit(1)
}
console.log('\n离线补丁就位（' + results.length + ' 条）')
