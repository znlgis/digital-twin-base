#!/usr/bin/env node
/**
 * 迁移脚本不可变守卫。
 *
 * 规则（对应交付要求「20 个 SQL 迁移内容不可改，只能新增」）：
 *   已入库的迁移脚本一律只读 —— 线上库已经执行过它们，改内容等于让
 *   新环境与旧环境跑出不同 schema，而且 Flyway 的 checksum 会直接报错。
 *   要改结构就加新迁移。
 *
 * 做法：基线文件记录每个迁移的相对路径 + SHA-256 + 字节数。
 *   - 已登记文件内容变化 → 失败；
 *   - 已登记文件被删除 → 失败；
 *   - 新增文件不在基线里 → 失败（提示跑 --update 并在同一个 PR 里登记）；
 *   - 基线文件缺失 → 失败。
 *
 * 有意新增迁移时：node scripts/invariants/checks/sql-immutable.mjs --update
 */
import { readFileSync, writeFileSync, existsSync, readdirSync, mkdirSync } from 'node:fs'
import { createHash } from 'node:crypto'
import { join, dirname, resolve, relative } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = resolve(join(dirname(fileURLToPath(import.meta.url)), '..', '..', '..'))
const SQL_DIR = join(ROOT, 'sql')
const BASELINE = join(ROOT, 'scripts', 'invariants', 'baselines', 'sql-migrations.json')

function listMigrations(dir) {
  const out = []
  if (!existsSync(dir)) return out
  for (const entry of readdirSync(dir, { withFileTypes: true })) {
    const p = join(dir, entry.name)
    if (entry.isDirectory()) out.push(...listMigrations(p))
    else if (entry.name.endsWith('.sql')) out.push(p)
  }
  return out.sort()
}

/**
 * 计算指纹：先归一化换行再做哈希。
 *
 * 为什么必须归一化：这个守卫问的是「文件内容有没有变」，不是「本地 checkout 的
 * 行尾是什么」。Windows 上 core.autocrlf=true 会把 LF 检出成 CRLF，
 * 直接对磁盘字节做哈希会让同一份内容在 Windows 与 Linux 上得到不同指纹 ——
 * CI（Linux, LF）绿、本地（Windows, CRLF）红，或者反过来。
 * 这正是干净检出模拟里暴露的问题：18 个迁移里 17 个被判「被修改」。
 *
 * 归一化只影响判定口径，不改变「内容变了就要红」这一语义：
 * 真改了 SQL 仍然会得到不同哈希。
 *
 * @param {string} file 迁移脚本绝对路径
 * @returns {{path: string, sha256: string, bytes: number}} 归一化后的指纹
 */
function fingerprint(file) {
  const normalized = readFileSync(file, 'utf8').replace(/\r\n/g, '\n')
  return {
    path: relative(ROOT, file).replace(/\\/g, '/'),
    sha256: createHash('sha256').update(normalized, 'utf8').digest('hex'),
    bytes: Buffer.byteLength(normalized, 'utf8'),
  }
}

const update = process.argv.includes('--update')
const current = listMigrations(SQL_DIR).map(fingerprint)

if (update) {
  mkdirSync(dirname(BASELINE), { recursive: true })
  writeFileSync(BASELINE, JSON.stringify({ migrations: current }, null, 2) + '\n', 'utf8')
  console.log('已更新迁移基线：' + relative(ROOT, BASELINE) + '（' + current.length + ' 个）')
  process.exit(0)
}

if (!existsSync(BASELINE)) {
  console.error('缺少迁移基线：' + relative(ROOT, BASELINE) + '，先跑 --update 并提交')
  process.exit(1)
}

const baseline = JSON.parse(readFileSync(BASELINE, 'utf8')).migrations || []
const baseByPath = new Map(baseline.map((m) => [m.path, m]))
const curByPath = new Map(current.map((m) => [m.path, m]))

const modified = []
const removed = []
const added = []
for (const [path, cur] of curByPath) {
  const before = baseByPath.get(path)
  if (!before) added.push(cur)
  else if (before.sha256 !== cur.sha256) modified.push({ path, before, after: cur })
}
for (const path of baseByPath.keys()) {
  if (!curByPath.has(path)) removed.push(path)
}

console.log('SQL 迁移：基线 ' + baseline.length + ' 个，磁盘 ' + current.length + ' 个')

let failed = false
if (modified.length) {
  failed = true
  console.error('已入库迁移被修改（' + modified.length + '）—— 线上执行过的脚本不许改，请新增迁移：')
  modified.forEach((m) => console.error('  ~ ' + m.path))
}
if (removed.length) {
  failed = true
  console.error('已入库迁移被删除（' + removed.length + '）：')
  removed.forEach((p) => console.error('  - ' + p))
}
if (added.length) {
  failed = true
  console.error('新增迁移未登记（' + added.length + '）：')
  added.forEach((m) => console.error('  + ' + m.path))
}

if (failed) {
  console.error('')
  console.error('确认无误后：node scripts/invariants/checks/sql-immutable.mjs --update，并在同一个 PR 里提交基线 diff。')
  process.exit(1)
}
console.log('迁移脚本内容未漂移（' + current.length + ' 个全部只读）。')
