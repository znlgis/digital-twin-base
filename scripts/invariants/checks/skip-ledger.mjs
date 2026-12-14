#!/usr/bin/env node
/**
 * 跳过台账守卫（scripts/invariants/README.md 第二节）。
 *
 * 断言：
 *   1. ruoyi/pom.xml 默认 surefire excludedGroups 恰为 {integration, environment}；-Pit 只排除
 *      environment（集成测试真跑），-Penv 只排除 integration；
 *   2. 测试源码里所有 @Tag("integration"/"environment") 覆盖到的测试方法（类级标签展开到类内
 *      全部 @Test/@ParameterizedTest 方法，方法级标签只覆盖该方法）== env-ledger.json 登记的
 *      测试集合（多一条少一条都红，标签不一致也红）；
 *   3. 跳过手段只能用 @Tag + profile：@EnabledIfSystemProperty 一律红；@Disabled/@DisabledIf 与
 *      Assumptions.abort/assumeTrue/assumeFalse 只允许出现在台账登记过的测试方法体内；
 *   4. 默认运行 surefire 汇总 skipped == 0（读取 ruoyi/<module>/target/surefire-reports/TEST-*.xml；
 *      未找到报告时红，--static-only 可跳过该运行期断言）。
 *
 * 用法：
 *   node scripts/invariants/checks/skip-ledger.mjs                 # 静态 + 运行期断言
 *   node scripts/invariants/checks/skip-ledger.mjs --static-only   # 只做静态断言（无 mvn 工具链时可跑）
 *   node scripts/invariants/checks/skip-ledger.mjs --it            # 额外要求 -Pit 实跑报告：20 条集成测试全绿
 */
import { readFileSync, existsSync, readdirSync, statSync } from 'node:fs'
import { join, dirname, resolve, relative } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = resolve(join(dirname(fileURLToPath(import.meta.url)), '..', '..', '..'))
const LEDGER_PATH = join(ROOT, 'scripts', 'invariants', 'env-ledger.json')
const POM_PATH = join(ROOT, 'ruoyi', 'pom.xml')
const ARGS = new Set(process.argv.slice(2))
const STATIC_ONLY = ARGS.has('--static-only')
const EXPECT_IT = ARGS.has('--it')
if (STATIC_ONLY && EXPECT_IT) {
  console.error('[RED] --static-only 与 --it 互斥：--it 需要读取 -Pit 实跑生成的 surefire 报告')
  process.exit(1)
}
const errors = []
const notes = []
let runtimeNote = null
const fail = (msg) => errors.push(msg)

/* ------------------------------------------------------------------ 台账 */

function loadLedger() {
  if (!existsSync(LEDGER_PATH)) {
    throw new Error('缺少台账文件：' + relative(ROOT, LEDGER_PATH))
  }
  const parsed = JSON.parse(readFileSync(LEDGER_PATH, 'utf8'))
  const list = Array.isArray(parsed) ? parsed : parsed.entries
  if (!Array.isArray(list)) throw new Error('env-ledger.json 缺少 entries 数组')
  const seen = new Set()
  for (const e of list) {
    for (const key of ['test', 'tag', 'reason', 'repro', 'substitute']) {
      if (e[key] === undefined || e[key] === null || String(e[key]).trim() === '') {
        fail('台账条目 ' + (e.test || '?') + ' 缺少字段 ' + key)
      }
    }
    if (e.tag !== 'integration' && e.tag !== 'environment') fail('台账条目 ' + e.test + ' 的 tag 非法：' + e.tag)
    if (!/^[\w.$]+(#\w+)?$/.test(String(e.test || ''))) fail('台账 test 格式应为 Class 或 Class#method：' + e.test)
    if (seen.has(e.test)) fail('台账 test 重复：' + e.test)
    seen.add(e.test)
  }
  return list
}

/* ------------------------------------------------------------------ pom */

function parseGroups(text) {
  return String(text || '').split(',').map((s) => s.trim()).filter(Boolean).sort()
}
function sameSet(a, b) {
  return a.length === b.length && a.every((v, i) => v === b[i])
}
function readPom() {
  let xml = readFileSync(POM_PATH, 'utf8')
  xml = xml.replace(/<!--[\s\S]*?-->/g, '')
  const props = (xml.match(/<properties>([\s\S]*?)<\/properties>/) || [])[1] || ''
  const def = (props.match(/<surefire\.excludedGroups>([^<]*)<\/surefire\.excludedGroups>/) || [])[1]
  const pluginRef = /<excludedGroups>\s*\$\{surefire\.excludedGroups\}\s*<\/excludedGroups>/.test(xml)
  const profiles = {}
  for (const m of xml.matchAll(/<profile>([\s\S]*?)<\/profile>/g)) {
    const block = m[1]
    const id = (block.match(/<id>([^<]+)<\/id>/) || [])[1] || ''
    const val = (block.match(/<surefire\.excludedGroups>([^<]*)<\/surefire\.excludedGroups>/) || [])[1]
    if (id) profiles[id] = val
  }
  return { def: def === undefined ? undefined : parseGroups(def), pluginRef, profiles }
}

/* ------------------------------------------------------------------ Java 源码扫描 */

/** 把注释替换为空格（保留字符串字面量与换行），避免把注释里的 @Tag 当真。 */
function blankComments(src) {
  let out = ''
  let i = 0
  let state = 'code'
  while (i < src.length) {
    const c = src[i]
    const d = src[i + 1]
    if (state === 'code') {
      if (c === '/' && d === '/') { state = 'line'; out += '  '; i += 2; continue }
      if (c === '/' && d === '*') { state = 'block'; out += '  '; i += 2; continue }
      if (c === '"') { state = 'string'; out += c; i++; continue }
      if (c === "'") { state = 'char'; out += c; i++; continue }
      out += c; i++; continue
    }
    if (state === 'line') {
      if (c === '\n') { state = 'code'; out += c } else out += ' '
      i++; continue
    }
    if (state === 'block') {
      if (c === '*' && d === '/') { state = 'code'; out += '  '; i += 2 } else { out += c === '\n' ? '\n' : ' '; i++ }
      continue
    }
    if (state === 'string' || state === 'char') {
      const quote = state === 'string' ? '"' : "'"
      if (c === '\\') { out += c + (d === undefined ? '' : d); i += 2; continue }
      out += c; if (c === quote) state = 'code'; i++; continue
    }
  }
  return out
}

function javaFiles(dir, acc = []) {
  if (!existsSync(dir)) return acc
  for (const name of readdirSync(dir)) {
    const p = join(dir, name)
    const st = statSync(p)
    if (st.isDirectory()) javaFiles(p, acc)
    else if (name.endsWith('.java')) acc.push(p)
  }
  return acc
}

const TEST_ANNOTATIONS = ['Test', 'ParameterizedTest', 'RepeatedTest', 'TestFactory', 'TestTemplate']

function scanJavaSource(absPath) {
  const rel = relative(ROOT, absPath).replace(/\\/g, '/')
  const raw = readFileSync(absPath, 'utf8').replace(/\r\n/g, '\n')
  const src = blankComments(raw)
  const linesArr = src.split('\n')
  const pkg = (src.match(/^\s*package\s+([\w.]+)\s*;/m) || [])[1] || ''
  const out = { rel, fqcn: null, classTags: [], methods: [], occurrences: [] }
  let pendingTags = []
  let pendingTest = false
  let pendingDisabled = null
  let currentClass = null
  let methodStart = -1
  for (let i = 0; i < linesArr.length; i++) {
    const line = linesArr[i]
    const t = line.trim()
    if (!t) continue
    for (const m of t.matchAll(/@(?:[\w.]+\.)?Tag\s*\(\s*(?:value\s*=\s*)?"([^"]+)"\s*\)/g)) pendingTags.push(m[1])
    if (new RegExp('@(?:[\\w.]+\\.)?(?:' + TEST_ANNOTATIONS.join('|') + ')\\b').test(t)) pendingTest = true
    if (/@(?:[\w.]+\.)?(?:Disabled|DisabledIf)\b|@[\w.]+\.condition\.DisabledIf\b/.test(t)) pendingDisabled = t
    if (/@(?:[\w.]+\.)?(?:EnabledIf|EnabledIfSystemProperty)\b/.test(t)) out.occurrences.push({ kind: 'EnabledIf*', line: i + 1, method: null })
    if (t.startsWith('@')) continue
    const classM = t.match(/\b(?:class|interface|enum|record)\s+(\w+)/)
    if (classM && currentClass === null) {
      currentClass = classM[1]
      out.fqcn = pkg ? pkg + '.' + currentClass : currentClass
      out.classTags = [...pendingTags]
      pendingTags = []
      pendingTest = false
      if (pendingDisabled) { out.occurrences.push({ kind: 'Disabled*', line: i + 1, method: null }); pendingDisabled = null }
      continue
    }
    const methodM = t.match(/^(?:(?:public|private|protected|static|final|synchronized|abstract|native|default)\s+)*(?:<[^>]+>\s*)?[\w.$<>\[\], ?]+\s+(\w+)\s*\(/)
    if (methodM && (pendingTest || pendingTags.length > 0 || pendingDisabled)) {
      const m = {
        name: methodM[1],
        line: i + 1,
        tags: [...pendingTags],
        isTest: pendingTest,
        fqcn: out.fqcn,
      }
      out.methods.push(m)
      if (pendingDisabled) out.occurrences.push({ kind: 'Disabled*', line: i + 1, method: m.name })
      methodStart = i + 1
      pendingTags = []
      pendingTest = false
      pendingDisabled = null
      continue
    }
    // 跳过手段（Assumptions.abort / assumeTrue / assumeFalse）：记录所在方法
    if (/\bAssumptions\s*\.\s*(?:abort|assumeTrue|assumeFalse)\b|\bassumeTrue\s*\(|\bassumeFalse\s*\(/.test(t)) {
      out.occurrences.push({ kind: 'Assumptions.*', line: i + 1, method: null, raw: t.slice(0, 160) })
    }
  }
  // 把 Assumptions 出现归到其前面最近的已记录方法
  for (const occ of out.occurrences) {
    if (occ.kind !== 'Assumptions.*' || !out.fqcn) continue
    let owner = null
    for (const m of out.methods) if (m.line <= occ.line) owner = m
    occ.method = owner ? owner.name : null
    occ.fqcn = out.fqcn
  }
  for (const m of out.methods) m.fqcn = out.fqcn
  return out
}

function scanAllTests() {
  const mods = readdirSync(join(ROOT, 'ruoyi'), { withFileTypes: true }).filter((d) => d.isDirectory()).map((d) => d.name)
  const files = []
  for (const mod of mods) files.push(...javaFiles(join(ROOT, 'ruoyi', mod, 'src', 'test', 'java')))
  return files.sort().map(scanJavaSource)
}

function expectedExcluded(scans, excludedGroups) {
  const set = new Set()
  const tagOf = new Map()
  for (const f of scans) {
    if (!f.fqcn) continue
    for (const m of f.methods) {
      if (!m.isTest) continue
      const effective = [...new Set([...f.classTags, ...m.tags])]
      const hit = effective.filter((t) => excludedGroups.includes(t))
      if (hit.length > 0) {
        const key = f.fqcn + '#' + m.name
        set.add(key)
        tagOf.set(key, hit)
      }
    }
  }
  return { set, tagOf }
}

/* ------------------------------------------------------------------ surefire 报告 */

function collectReports() {
  const mods = readdirSync(join(ROOT, 'ruoyi'), { withFileTypes: true }).filter((d) => d.isDirectory()).map((d) => d.name)
  const reports = []
  for (const mod of mods) {
    const dir = join(ROOT, 'ruoyi', mod, 'target', 'surefire-reports')
    if (!existsSync(dir)) continue
    for (const name of readdirSync(dir).filter((n) => /^TEST-.*\.xml$/.test(n))) {
      const xml = readFileSync(join(dir, name), 'utf8')
      const tag = xml.match(/<testsuite\b[^>]*>/)
      if (!tag) continue
      const attrs = {}
      for (const am of tag[0].matchAll(/(\w+)="([^"]*)"/g)) attrs[am[1]] = am[2]
      reports.push({
        module: mod,
        file: name,
        name: attrs.name,
        tests: Number(attrs.tests || 0),
        skipped: Number(attrs.skipped || 0),
        failures: Number(attrs.failures || 0),
        errors: Number(attrs.errors || 0),
      })
    }
  }
  return reports
}

/* ------------------------------------------------------------------ main */

let ledger = []
try {
  ledger = loadLedger()
} catch (e) {
  console.error('[RED] ' + e.message)
  process.exit(1)
}

const pom = readPom()
const EXPECT_DEFAULT = ['environment', 'integration']
if (!pom.pluginRef) fail('ruoyi/pom.xml 的 maven-surefire-plugin 未引用 ${surefire.excludedGroups}')
if (!pom.def || !sameSet(pom.def, EXPECT_DEFAULT)) {
  fail('ruoyi/pom.xml 默认 surefire.excludedGroups 应为 integration,environment，实际：' + (pom.def || '(未定义)').join(','))
}
if (!pom.profiles.it || !sameSet(parseGroups(pom.profiles.it), ['environment'])) {
  fail('profile it 的 surefire.excludedGroups 应为 environment（让集成测试真跑），实际：' + (pom.profiles.it === undefined ? '(未定义)' : pom.profiles.it))
}
if (!pom.profiles.env || !sameSet(parseGroups(pom.profiles.env), ['integration'])) {
  fail('profile env 的 surefire.excludedGroups 应为 integration，实际：' + (pom.profiles.env === undefined ? '(未定义)' : pom.profiles.env))
}

const defaultGroups = pom.def || EXPECT_DEFAULT
const scans = scanAllTests()
const { set: excludedSet, tagOf } = expectedExcluded(scans, defaultGroups)
const ledgerSet = new Set(ledger.map((e) => e.test))

// 集合双向相减
for (const t of excludedSet) if (!ledgerSet.has(t)) fail('被排除但未登记进台账：' + t + '（标签 ' + (tagOf.get(t) || []).join(',') + '）')
for (const t of ledgerSet) if (!excludedSet.has(t)) fail('台账登记了但源码里没有对应被排除测试（标签缺失/测试被删/分组未生效）：' + t)
for (const e of ledger) {
  const tags = tagOf.get(e.test)
  if (tags && !tags.includes(e.tag)) fail('台账 ' + e.test + ' 登记 tag=' + e.tag + '，但源码有效标签为 ' + tags.join(','))
}

// 跳过手段只能长在台账登记过的测试里（@EnabledIfSystemProperty 一律禁止）
for (const f of scans) {
  for (const occ of f.occurrences) {
    if (occ.kind === 'EnabledIf*') {
      fail(f.rel + ':' + occ.line + ' 仍在使用 @EnabledIf*/@EnabledIfSystemProperty（应改为 @Tag + surefire profile）')
      continue
    }
    const key = occ.method ? (f.fqcn + '#' + occ.method) : null
    if (!key || !ledgerSet.has(key)) {
      fail(f.rel + ':' + occ.line + ' 出现 ' + occ.kind + ' 跳过手段，但所在方法 ' + (key || '(类级/未识别)') + ' 未登记台账')
    } else {
      const entry = ledger.find((e) => e.test === key)
      if (entry && entry.tag !== 'environment') fail(f.rel + ':' + occ.line + ' ' + key + ' 的标签为 ' + entry.tag + '，只有 environment 组允许条件跳过诊断')
    }
  }
}

// 运行期：默认运行 surefire 汇总 skipped == 0
let agg = null
if (!STATIC_ONLY) {
  const reports = collectReports()
  if (reports.length === 0) {
    fail('未找到 surefire 报告（ruoyi/*/target/surefire-reports/TEST-*.xml）：请先运行默认 mvn -B -o -f ruoyi/pom.xml test，或加 --static-only 只做静态检查')
  } else {
    agg = reports.reduce((a, r) => ({ tests: a.tests + r.tests, skipped: a.skipped + r.skipped, failures: a.failures + r.failures, errors: a.errors + r.errors }), { tests: 0, skipped: 0, failures: 0, errors: 0 })
    if (agg.failures > 0 || agg.errors > 0) {
      runtimeNote = '附注：本次 surefire 汇总含 failures=' + agg.failures + ' errors=' + agg.errors + '（可能正处于变异运行中，或测试未全绿）；本守卫只校验「排除集合 == 台账集合」「默认运行 skipped == 0」以及 --it 集成报告，不代表全量测试通过。'
    }
    if (agg.skipped !== 0) {
      const bad = reports.filter((r) => r.skipped > 0).map((r) => r.name + '(skipped=' + r.skipped + ')')
      fail('默认运行 surefire 汇总 skipped=' + agg.skipped + '，必须为 0；含跳过的报告：' + bad.join(', '))
    }
    if (EXPECT_IT) {
      const itLedger = ledger.filter((e) => e.tag === 'integration')
      const classes = [...new Set(itLedger.map((e) => e.test.split('#')[0]))]
      for (const cls of classes) {
        const want = itLedger.filter((e) => e.test.startsWith(cls + '#')).length
        const rep = reports.find((r) => r.name === cls)
        if (!rep) fail('-Pit 实跑报告未找到：' + cls + '（期望 ' + want + ' 条集成测试已真跑）')
        else {
          if (rep.tests !== want) fail('-Pit 报告 ' + cls + ' tests=' + rep.tests + '，期望 ' + want)
          if (rep.skipped !== 0 || rep.failures !== 0 || rep.errors !== 0) fail('-Pit 报告 ' + cls + ' 非全绿：' + JSON.stringify(rep))
        }
      }
    }
  }
}

const tagCounts = ledger.reduce((a, e) => { a[e.tag] = (a[e.tag] || 0) + 1; return a }, {})
if (errors.length > 0) {
  for (const e of notes) console.log('[NOTE] ' + e)
  for (const e of errors) console.error('[RED] ' + e)
  console.error('skip-ledger: 失败 ' + errors.length + ' 项（被排除 ' + excludedSet.size + ' 条，台账 ' + ledgerSet.size + ' 条：' + JSON.stringify(tagCounts) + '）')
  process.exit(1)
}
console.log('skip-ledger: OK')
console.log('  被排除测试集合 = 台账集合 = ' + excludedSet.size + ' 条 (' + JSON.stringify(tagCounts) + ')')
console.log('  pom 默认 excludedGroups = ' + defaultGroups.join(',') + '; -Pit -> ' + parseGroups(pom.profiles.it).join(',') + '; -Penv -> ' + parseGroups(pom.profiles.env).join(','))
console.log('  测试源码 ' + scans.length + ' 个文件；跳过手段审计通过（仅 environment 组允许条件跳过诊断，无 @EnabledIfSystemProperty）')
if (agg) console.log('  surefire 汇总：tests=' + agg.tests + ' skipped=' + agg.skipped + ' failures=' + agg.failures + ' errors=' + agg.errors + (EXPECT_IT ? '；集成报告核验通过' : ''))
else console.log('  (--static-only：未校验 surefire 汇总)')
if (runtimeNote) console.log('  ' + runtimeNote)
process.exit(0)
