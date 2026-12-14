#!/usr/bin/env node
/**
 * 测试棘轮：已编写的行为测试数量只许涨不许跌。
 *
 * 为什么需要它：本轮所有目标（变异全红、跳过归零、文档数字对齐）都能被
 * 一种作弊方式伪造 —— 删测试。`mvn test` 少 100 个用例仍然全绿，
 * 文档数字改小也能「对齐」，so 必须有一条独立断言盯着「写出来的测试还在」。
 *
 * 计数口径：**已编写的测试方法数**，不是执行结果。
 * 因为把集成测试打上 @Tag 并从默认档排除，会让 surefire 的 tests 数字变小，
 * 但测试一个都没少。用执行结果当棘轮，会把「正确的排除」误判成「删测试」。
 * 「排除是否合法」由 skip-ledger 守卫单独负责。
 *
 * 用法：node scripts/invariants/checks/test-ratchet.mjs [--update]
 */
import { readFileSync, writeFileSync, existsSync, readdirSync, mkdirSync } from 'node:fs'
import { join, dirname, resolve, relative } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = resolve(join(dirname(fileURLToPath(import.meta.url)), '..', '..', '..'))
const BASELINE = join(ROOT, 'scripts', 'invariants', 'baselines', 'test-counts.json')
const SKIP_DIRS = new Set(['node_modules', 'target', 'dist', 'build-cache', 'coverage', '.git'])

/** 收集目录下的文件，跳过构建产物目录 */
function walk(dir, filter) {
  const out = []
  if (!existsSync(dir)) return out
  for (const entry of readdirSync(dir, { withFileTypes: true })) {
    if (SKIP_DIRS.has(entry.name)) continue
    const p = join(dir, entry.name)
    if (entry.isDirectory()) out.push(...walk(p, filter))
    else if (filter(entry.name)) out.push(p)
  }
  return out
}

/** 统计文件中匹配的行数 */
function countMatches(files, regex) {
  let n = 0
  for (const f of files) {
    const text = readFileSync(f, 'utf8')
    const matched = text.match(regex)
    if (matched) n += matched.length
  }
  return n
}

const AREAS = [
  {
    id: 'backend',
    desc: '后端 JUnit（ruoyi/**/*.java 里的 @Test）',
    files: () => walk(join(ROOT, 'ruoyi'), (n) => n.endsWith('.java')),
    regex: /^\s*@Test\b/gm,
  },
  {
    id: 'portal',
    desc: '门户 vitest',
    files: () => walk(join(ROOT, 'portal', 'tests'), (n) => /\.[jt]s$/.test(n)),
    regex: /^\s*(?:it|test)(?:\.\w+)?\(/gm,
  },
  {
    id: 'ruoyi-ui',
    desc: '管理端 vitest',
    files: () => walk(join(ROOT, 'ruoyi-ui', 'tests'), (n) => /\.[jt]s$/.test(n)),
    regex: /^\s*(?:it|test)(?:\.\w+)?\(/gm,
  },
  {
    id: 'plugins',
    desc: '插件契约测试（it()/test() 调用数；参数化展开后实际用例更多）',
    files: () => [
      ...walk(join(ROOT, 'geolibre-plugins', 'tests'), (n) => /\.[jt]s$/.test(n)),
      ...walk(join(ROOT, 'geolibre-plugins', 'packages'), (n) => /\.[jt]s$/.test(n) && n.includes('test')),
    ],
    regex: /^\s*(?:it|test)(?:\.\w+)?\(/gm,
  },
  {
    id: 'mutation',
    desc: '变异登记表条目（scripts/invariants/mutation/*.json）',
    count: () => {
      const dir = join(ROOT, 'scripts', 'invariants', 'mutation')
      if (!existsSync(dir)) return 0
      let n = 0
      for (const f of readdirSync(dir).filter((x) => x.endsWith('.json'))) {
        const parsed = JSON.parse(readFileSync(join(dir, f), 'utf8'))
        const list = Array.isArray(parsed) ? parsed : parsed.cases
        if (Array.isArray(list)) n += list.length
      }
      return n
    },
  },
]

function measure() {
  const result = {}
  for (const area of AREAS) {
    if (area.count) {
      result[area.id] = area.count()
      continue
    }
    const files = area.files()
    result[area.id] = countMatches(files, area.regex)
  }
  return result
}

const update = process.argv.includes('--update')
const current = measure()

if (update) {
  mkdirSync(dirname(BASELINE), { recursive: true })
  writeFileSync(BASELINE, JSON.stringify({ counts: current }, null, 2) + '\n', 'utf8')
  console.log('已更新测试棘轮基线：' + relative(ROOT, BASELINE))
  for (const [k, v] of Object.entries(current)) console.log('  ' + k.padEnd(10) + v)
  process.exit(0)
}

if (!existsSync(BASELINE)) {
  console.error('缺少棘轮基线：' + relative(ROOT, BASELINE) + '，先跑 --update 并提交')
  process.exit(1)
}

const baseline = JSON.parse(readFileSync(BASELINE, 'utf8')).counts
const failures = []
console.log('已编写测试数（棘轮：只许涨；计数是源码里的测试声明，不是运行时展开数）：')
for (const area of AREAS) {
  const was = baseline[area.id]
  const now = current[area.id]
  const mark = now < was ? '跌' : now > was ? '涨' : '平'
  console.log('  ' + area.id.padEnd(10) + String(now).padStart(5) + '（基线 ' + String(was).padStart(5) + '，' + mark + '）  ' + area.desc)
  if (now < was) failures.push(area.id + ' 从 ' + was + ' 跌到 ' + now + '（删测试不被允许）')
}

if (failures.length) {
  console.error('')
  failures.forEach((f) => console.error('  FAIL ' + f))
  process.exit(1)
}
console.log('测试棘轮成立：没有任何区域被删减。')
