#!/usr/bin/env node
/**
 * 插件清单守卫：14 个 GeoLibre 插件（8 平台 + 6 业务）的声明必须自洽。
 *
 * 为什么需要：插件清单此前只写死了一个「8 项」的字符串包含检查，
 * 业务插件（emg-* 6 个）后来加进来后没有任何断言说「一共应该是 14 个」，
 * 于是文档写 8、磁盘有 14，漂移了也没人发现。
 *
 * 断言：
 *   1. packages/ 下每个目录要么是 host-types（非插件），要么必须有 plugin.json；
 *   2. plugin.json 的 id 必须等于目录名（否则 registry 与产物对不上）；
 *   3. 平台插件 geolibre-* 恰好 8 个、业务插件 emg-* 恰好 6 个；
 *   4. entry / style 必须指向 dist/ 下（构建产物路径，防止写成 src/）；
 *   5. plugin.json 的必填字段齐全（id/name/version/entry/engines）。
 */
import { readFileSync, existsSync, readdirSync } from 'node:fs'
import { join, dirname, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = resolve(join(dirname(fileURLToPath(import.meta.url)), '..', '..', '..'))
const PACKAGES = join(ROOT, 'geolibre-plugins', 'packages')
const NOT_A_PLUGIN = new Set(['host-types'])
const EXPECTED = { platform: 8, business: 6 }
const REQUIRED_FIELDS = ['id', 'name', 'version', 'entry', 'engines']

const failures = []
const platform = []
const business = []
const details = []

if (!existsSync(PACKAGES)) {
  console.error('插件目录不存在：' + PACKAGES)
  process.exit(1)
}

for (const entry of readdirSync(PACKAGES, { withFileTypes: true }).sort((a, b) => a.name.localeCompare(b.name))) {
  if (!entry.isDirectory()) continue
  const name = entry.name
  if (NOT_A_PLUGIN.has(name)) continue
  const manifestPath = join(PACKAGES, name, 'plugin.json')
  if (!existsSync(manifestPath)) {
    failures.push(name + '：目录存在但不是插件（缺 plugin.json），也不是已知的非插件包')
    continue
  }
  let manifest
  try {
    manifest = JSON.parse(readFileSync(manifestPath, 'utf8'))
  } catch (e) {
    failures.push(name + '：plugin.json 解析失败 ' + e.message)
    continue
  }
  for (const field of REQUIRED_FIELDS) {
    if (!manifest[field]) failures.push(name + '：plugin.json 缺字段 ' + field)
  }
  if (manifest.id !== name) failures.push(name + '：plugin.json 的 id=' + manifest.id + ' 与目录名不一致')
  for (const key of ['entry', 'style']) {
    if (manifest[key] && !String(manifest[key]).startsWith('dist/')) {
      failures.push(name + '：' + key + '=' + manifest[key] + ' 不在 dist/ 下（应指向构建产物）')
    }
  }
  if (name.startsWith('geolibre-')) platform.push(name)
  else if (name.startsWith('emg-')) business.push(name)
  else failures.push(name + '：前缀既不是 geolibre- 也不是 emg-，无法归类')
  details.push({ name, id: manifest.id, version: manifest.version })
}

if (platform.length !== EXPECTED.platform) {
  failures.push('平台插件应为 ' + EXPECTED.platform + ' 个，实际 ' + platform.length + '：' + platform.join(', '))
}
if (business.length !== EXPECTED.business) {
  failures.push('业务插件应为 ' + EXPECTED.business + ' 个，实际 ' + business.length + '：' + business.join(', '))
}

console.log('平台插件 ' + platform.length + ' 个：' + platform.join(', '))
console.log('业务插件 ' + business.length + ' 个：' + business.join(', '))

if (failures.length) {
  console.error('')
  failures.forEach((f) => console.error('  FAIL ' + f))
  console.error('')
  console.error('插件清单不自洽（' + failures.length + ' 项）。总数是 ' + (platform.length + business.length) + ' 个，文档若写别的数字，请以本守卫为准。')
  process.exit(1)
}
console.log('插件清单自洽：共 ' + details.length + ' 个。')
