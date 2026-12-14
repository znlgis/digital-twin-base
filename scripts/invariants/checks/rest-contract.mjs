#!/usr/bin/env node
/**
 * REST 契约指纹守卫（静态，秒级，不跑 mvn）。
 *
 * 为什么要它：端点授权矩阵测试已经冻结了 com.ruoyi.gis.controller 的清单，
 * 但那是「跑测试时」才生效，而且不覆盖 ruoyi-emg。本守卫把两个模块的
 * 路径 / HTTP 动词 / 权限串 / 归属模块 全部静态抽取出来冻结成基线文件，
 * 任何一处契约变化（新增、删除、改名、改动词、改或删 @PreAuthorize）都会红。
 *
 * 有意变更契约时：node scripts/invariants/checks/rest-contract.mjs --update，
 * 然后人工审阅 diff —— 基线文件进版本库，改它就是改契约。
 */
import { readFileSync, writeFileSync, existsSync, readdirSync, mkdirSync } from 'node:fs'
import { join, dirname, resolve, relative } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = resolve(join(dirname(fileURLToPath(import.meta.url)), '..', '..', '..'))
const BASELINE = join(ROOT, 'scripts', 'invariants', 'baselines', 'rest-contract.json')
const MODULES = [
  { module: 'gis', dir: 'ruoyi/ruoyi-gis/src/main/java/com/ruoyi/gis/controller', permPrefix: 'gis:' },
  { module: 'emg', dir: 'ruoyi/ruoyi-emg/src/main/java/com/ruoyi/emg/controller', permPrefix: 'emg:' },
]
const VERB_RE = /@(Get|Post|Put|Delete|Patch)Mapping\b/g
const MAPPING_RE = /@RequestMapping\s*\(([^)]*)\)/g
const PREAUTH_RE = /@PreAuthorize\s*\(\s*"([^"]*)"\s*\)/g
const PATH_LITERAL_RE = /(?:value\s*=\s*|path\s*=\s*)?\{?\s*"([^"]*)"/

function listJava(dir) {
  if (!existsSync(dir)) return []
  const out = []
  for (const entry of readdirSync(dir, { withFileTypes: true })) {
    const p = join(dir, entry.name)
    if (entry.isDirectory()) out.push(...listJava(p))
    else if (entry.name.endsWith('.java')) out.push(p)
  }
  return out.sort()
}

/** 取注解括号内第一个字符串字面量作为路径（Spring 的 value/path 都落在第一个位置） */
function firstPath(raw) {
  const m = PATH_LITERAL_RE.exec(raw)
  return m ? m[1] : ''
}

function joinPath(a, b) {
  let p = '/' + a + '/' + b
  p = p.replace(/\/{2,}/g, '/')
  if (p.length > 1 && p.endsWith('/')) p = p.slice(0, -1)
  return p
}

function extract(file, moduleName) {
  const src = readFileSync(file, 'utf8')
  const cls = /class\s+(\w+)/.exec(src)?.[1] || relative(ROOT, file)
  const clsMapping = MAPPING_RE.exec(src)
  MAPPING_RE.lastIndex = 0
  const classPath = clsMapping ? firstPath(clsMapping[1]) : ''
  const endpoints = []
  // 逐行扫：只在方法级注解附近找 @PreAuthorize（类级 @PreAuthorize 也要算）
  const classPreAuth = null
  const lines = src.split(/\r?\n/)
  let pendingPreAuth = null
  let pendingPerm = null
  for (let i = 0; i < lines.length; i++) {
    const line = lines[i]
    const pre = PREAUTH_RE.exec(line)
    if (pre) {
      pendingPreAuth = pre[1]
      const perm = /@ss\.hasPermi\('([^']+)'\)/.exec(pre[1])
      pendingPerm = perm ? perm[1] : null
    }
    PREAUTH_RE.lastIndex = 0
    const verbMatch = /@(Get|Post|Put|Delete|Patch)Mapping\b(?:\s*\(([^)]*)\))?/.exec(line)
    if (verbMatch) {
      const verb = verbMatch[1].toUpperCase()
      const path = verbMatch[2] ? firstPath(verbMatch[2]) : ''
      endpoints.push({
        module: moduleName,
        handler: cls + '#' + guessMethodName(lines, i),
        httpMethod: verb,
        path: joinPath(classPath, path),
        preAuthorize: pendingPreAuth,
        permission: pendingPerm,
      })
      pendingPreAuth = null
      pendingPerm = null
    }
  }
  return endpoints
}

/** 从注解行往后找第一个方法签名，取方法名 */
function guessMethodName(lines, fromIndex) {
  for (let i = fromIndex; i < Math.min(fromIndex + 12, lines.length); i++) {
    const m = /(?:public|protected|private)\s+[\w<>,\[\]\s?.]+\s+(\w+)\s*\(/.exec(lines[i])
    if (m) return m[1]
  }
  return 'line' + (fromIndex + 1)
}

function collect() {
  const all = []
  for (const spec of MODULES) {
    for (const file of listJava(join(ROOT, spec.dir))) all.push(...extract(file, spec.module))
  }
  all.sort((a, b) => (a.handler + a.httpMethod + a.path).localeCompare(b.handler + b.httpMethod + b.path))
  return all
}

function summarize(endpoints) {
  const byModule = {}
  const byVerb = {}
  const noAuth = []
  for (const e of endpoints) {
    byModule[e.module] = (byModule[e.module] || 0) + 1
    byVerb[e.httpMethod] = (byVerb[e.httpMethod] || 0) + 1
    if (!e.preAuthorize) noAuth.push(e.module + ' ' + e.httpMethod + ' ' + e.path + ' (' + e.handler + ')')
  }
  return { total: endpoints.length, byModule, byVerb, withoutPreAuthorize: noAuth }
}

const update = process.argv.includes('--update')
const current = collect()

if (update) {
  mkdirSync(dirname(BASELINE), { recursive: true })
  writeFileSync(BASELINE, JSON.stringify({ endpoints: current }, null, 2) + '\n', 'utf8')
  const s = summarize(current)
  console.log('已更新基线：' + relative(ROOT, BASELINE) + '（' + s.total + ' 个端点）')
  console.log(JSON.stringify(s.byModule))
  process.exit(0)
}

if (!existsSync(BASELINE)) {
  console.error('缺少基线文件：' + relative(ROOT, BASELINE) + '，先跑 --update 并提交')
  process.exit(1)
}

const baseline = JSON.parse(readFileSync(BASELINE, 'utf8')).endpoints || []
const key = (e) => [e.module, e.httpMethod, e.path, e.handler, e.preAuthorize || ''].join('|')
const baseSet = new Map(baseline.map((e) => [key(e), e]))
const curSet = new Map(current.map((e) => [key(e), e]))

const added = [...curSet.keys()].filter((k) => !baseSet.has(k))
const removed = [...baseSet.keys()].filter((k) => !curSet.has(k))
const changed = []
for (const [k, e] of curSet) {
  const before = baseSet.get(k)
  if (!before) continue
  // 同一 handler+path 下权限串变化也会让 key 变化，这里再兜一层路径级比对
  if (before.permission !== e.permission) changed.push(e)
}

const s = summarize(current)
console.log('REST 契约：' + s.total + ' 个端点（' + JSON.stringify(s.byModule) + '），无 @PreAuthorize ' + s.withoutPreAuthorize.length + ' 个')

let failed = false
if (added.length) {
  failed = true
  console.error('新增端点未进基线（' + added.length + '）：')
  added.slice(0, 30).forEach((k) => console.error('  + ' + k))
}
if (removed.length) {
  failed = true
  console.error('端点被删除或改名（' + removed.length + '）：')
  removed.slice(0, 30).forEach((k) => console.error('  - ' + k))
}
if (changed.length) {
  failed = true
  console.error('权限串变化（' + changed.length + '）：')
  changed.slice(0, 30).forEach((e) => console.error('  ~ ' + e.handler + ' ' + e.path + ' → ' + e.permission))
}

if (failed) {
  console.error('')
  console.error('契约变化属于有意变更时：node scripts/invariants/checks/rest-contract.mjs --update，并人工审阅基线 diff。')
  process.exit(1)
}
console.log('REST 契约未漂移。')
