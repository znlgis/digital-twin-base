#!/usr/bin/env node
/**
 * 单一不变量运行器：一条命令跑完项目的全部可失败断言。
 *
 * 设计目标（对应本轮「脚本收敛」要求）：
 *   - 维护者只需要记住一条命令，不需要记住 13 个脚本各跑什么、先后顺序、哪些进 CI；
 *   - 每个检查都声明为数据（下面 CHECKS 表），新增检查不改逻辑；
 *   - 缺文件算失败，不算跳过 —— 「忘了跑」与「没这项」必须能被区分；
 *   - 输出汇总表：每项 绿/红/缺失 + 耗时，红的那项附最后一次输出尾部。
 *
 * 用法：
 *   node scripts/invariants/run-all.mjs            # 全量（CI）
 *   node scripts/invariants/run-all.mjs --fast     # 秒级静态子集（提交前）
 *   node scripts/invariants/run-all.mjs --only mutation,rest-contract
 *   node scripts/invariants/run-all.mjs --list
 */
import { existsSync, mkdirSync, writeFileSync, readFileSync, readdirSync } from 'node:fs'
import { join, dirname, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'
import { spawnSync } from 'node:child_process'

const ROOT = resolve(join(dirname(fileURLToPath(import.meta.url)), '..', '..'))
const OUT_DIR = join(ROOT, 'target', 'invariants')

/*
 * Java/Maven 本机不在 PATH：注入后缀。CI 上这两个目录不存在时只是不加，
 * 因为 CI 的 PATH 里本来就有。
 *
 * 坑（真实踩过，代价是几十条变异全变成假绿）：Windows 的环境变量键名是 `Path`，
 * 写 `env.PATH = x` 会在 Windows 上新建键而不是覆盖原值，cmd.exe 只看第一个
 * 大小写不敏感的匹配，于是 PATH 被截断成只剩 java+maven，`npx` 直接 command not found。
 * 必须找到实际存在的那个键再赋值。
 */
function envWithToolchain() {
  const env = { ...process.env }
  const pathKey = Object.keys(env).find((k) => k.toUpperCase() === 'PATH') || 'PATH'
  // 只要本机锁定的 JDK17 目录存在就优先用它 —— 不能只在 JAVA_HOME 缺失时才设：
  // 本机环境里 JAVA_HOME 指向 JDK 25，ArchUnit 在 25 下 import 失败（真实踩到：
  // run-all 的 test-backend 红了，而手工 export JAVA_HOME=17 的同一条 mvn 却成功）。
  // CI 上该路径不存在，不会覆盖 setup-java 提供的 JDK17。
  if (existsSync('D:/work/tools/jdk-17.0.21.1+2')) env.JAVA_HOME = 'D:/work/tools/jdk-17.0.21.1+2'
  const parts = []
  if (env.JAVA_HOME) parts.push(env.JAVA_HOME.replace(/\\/g, '/') + '/bin')
  if (existsSync('D:/work/tools/apache-maven-3.9.9/bin')) parts.push('D:/work/tools/apache-maven-3.9.9/bin')
  env[pathKey] = [...parts, env[pathKey] || ''].filter(Boolean).join(';')
  if (pathKey !== 'PATH') env.PATH = env[pathKey]
  return env
}

/**
 * 检查表。
 *   tier: fast=秒级静态；slow=分钟级（测试/变异）
 *   kind: node | npm | mvn | python
 *   file: 该检查的执行文件；缺失即失败（防止「忘了加」变成静默通过）
 */
const CHECKS = [
  // ---------------- 静态守卫（秒级，fast 档） ----------------
  { id: 'offline-guard', tier: 'fast', kind: 'node', file: 'scripts/checks/offline-guard.mjs', desc: '离线化 5 条约束' },
  { id: 'contract-check', tier: 'fast', kind: 'node', file: 'scripts/checks/contract-check.mjs', desc: '前后端 mock 契约漂移' },
  { id: 'frontend-contract', tier: 'fast', kind: 'node', file: 'scripts/checks/frontend-contract-check.mjs', desc: '前端/构建接线契约' },
  { id: 'sql-ownership', tier: 'fast', kind: 'node', file: 'scripts/checks/check-sql-ownership.mjs', desc: '迁移脚本归属' },
  { id: 'frontend-boundary', tier: 'fast', kind: 'node', file: 'scripts/checks/check-frontend-boundary.mjs', desc: '前端页面归属' },
 { id: 'rest-contract', tier: 'fast', kind: 'node', file: 'scripts/invariants/checks/rest-contract.mjs', desc: '159 个 REST 端点契约指纹' },
  { id: 'sql-immutable', tier: 'fast', kind: 'node', file: 'scripts/invariants/checks/sql-immutable.mjs', desc: '18 个迁移脚本只读（只能新增）' },
  // fast 档没有 mvn 产物（CI 的 invariants-fast 不跑 mvn），走 --static-only 只做静态断言：
  // pom 的 excludedGroups/profile、@Tag 集合 == 台账、不得用 @EnabledIf*/Assumptions。
  // 运行期「默认 skipped==0」由 slow 档的 skip-ledger-runtime 在 test-backend 之后校验。
  { id: 'skip-ledger', tier: 'fast', kind: 'node', file: 'scripts/invariants/checks/skip-ledger.mjs', args: ['--static-only'], desc: '排除集合=环境台账（静态）' },
  { id: 'docs-drift', tier: 'fast', kind: 'node', file: 'scripts/invariants/checks/docs-drift.mjs', desc: '文档数字与实跑一致' },
 { id: 'plugin-manifest', tier: 'fast', kind: 'node', file: 'scripts/invariants/checks/plugin-manifest.mjs', desc: '14 个插件清单与产物一致' },
  { id: 'test-ratchet', tier: 'fast', kind: 'node', file: 'scripts/invariants/checks/test-ratchet.mjs', desc: '已编写测试数只许涨（禁止删测试）' },

  // ---------------- 前端单测 ----------------
  { id: 'test-portal', tier: 'slow', kind: 'npm', cwd: 'portal', args: ['test'], desc: '门户单测' },
  { id: 'test-ruoyi-ui', tier: 'slow', kind: 'npm', cwd: 'ruoyi-ui', args: ['test'], desc: '管理端单测' },
  { id: 'test-plugins', tier: 'slow', kind: 'npm', cwd: 'geolibre-plugins', args: ['test'], desc: '插件契约测试' },

  // ---------------- 后端 / 变异 ----------------
  // 不加 -o：CI 首次构建可能还没把依赖灌进本地仓；本地已缓存时等价。
  { id: 'test-backend', tier: 'slow', kind: 'mvn', args: ['-B', '-q', '-f', 'ruoyi/pom.xml', 'test'], desc: '后端单测（默认档 skip 必须为 0）' },
  { id: 'skip-ledger-runtime', tier: 'slow', kind: 'node', file: 'scripts/invariants/checks/skip-ledger.mjs', desc: '默认运行 skipped==0（需先跑 test-backend）' },
  // 全量变异（分钟级）：每个条目都要真变红。单条超时 300s。
  { id: 'mutation', tier: 'slow', kind: 'node', file: 'scripts/invariants/mutation-runner.mjs', args: ['--jobs', '1', '--timeout', '300'], desc: '变异验证全量变红' },
]

function parseArgs(argv) {
  const opts = { fast: false, list: false, only: null }
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i]
    if (a === '--fast') opts.fast = true
    else if (a === '--list') opts.list = true
    else if (a === '--only') opts.only = argv[++i].split(',').map((s) => s.trim()).filter(Boolean)
    else throw new Error('未知参数：' + a)
  }
  return opts
}

function select(opts) {
  let list = CHECKS.filter((c) => (opts.fast ? c.tier === 'fast' : true))
  if (opts.only) list = CHECKS.filter((c) => opts.only.includes(c.id))
  return list
}

function commandOf(check) {
  if (check.kind === 'node') return { cmd: process.execPath, args: [check.file, ...(check.args || [])] }
  if (check.kind === 'npm') return { cmd: process.platform === 'win32' ? 'npm.cmd' : 'npm', args: check.args }
  if (check.kind === 'mvn') return { cmd: process.platform === 'win32' ? 'mvn.cmd' : 'mvn', args: check.args }
  if (check.kind === 'python') return { cmd: process.platform === 'win32' ? 'python' : 'python3', args: [check.file, ...(check.args || [])] }
  throw new Error('未知 kind：' + check.kind)
}

/**
 * 干净跑完后把 surefire 汇总量落盘，供 docs-drift 使用。
 *
 * 为什么要这个中转文件：surefire 报告会被**变异运行**污染 —— 变异执行为让测试变红会
 * 短暂把报告写成 failures>0，即使源码已还原，磁盘上的报告仍是红的。docs-drift 若直接
 * 读磁盘报告，就会周期性误报「文档与实际不一致」。这里只在 test-backend 通过后写标记，
 * 标记存在 = 这份数字来自一次干净的全量运行。
 */
function writeBackendTestMarker() {
  const modules = readdirSync(join(ROOT, 'ruoyi'), { withFileTypes: true })
    .filter((d) => d.isDirectory())
    .map((d) => join(ROOT, 'ruoyi', d.name, 'target', 'surefire-reports'))
    .filter((p) => existsSync(p))
  const totals = { tests: 0, failures: 0, errors: 0, skipped: 0, modules: modules.length, xmls: 0 }
  for (const dir of modules) {
    for (const name of readdirSync(dir).filter((f) => f.startsWith('TEST-') && f.endsWith('.xml'))) {
      const text = readFileSync(join(dir, name), 'utf8').slice(0, 4000)
      const pick = (attr) => {
        const m = new RegExp(attr + '="(\\d+)"').exec(text)
        return m ? Number(m[1]) : 0
      }
      totals.tests += pick('tests')
      totals.failures += pick('failures')
      totals.errors += pick('errors')
      totals.skipped += pick('skipped')
      totals.xmls++
    }
  }
  totals.generatedAt = new Date().toISOString()
  totals.commit = (() => {
    // 不走 shell：git 是真实可执行文件，Windows 下也能直接 spawn，免掉 DEP0190
    const r = spawnSync('git', ['rev-parse', '--short', 'HEAD'], { cwd: ROOT, encoding: 'utf8' })
    return (r.stdout || '').trim()
  })()
  mkdirSync(OUT_DIR, { recursive: true })
  writeFileSync(join(OUT_DIR, 'backend-tests.json'), JSON.stringify(totals, null, 2) + '\n', 'utf8')
  return totals
}

/** Windows 命令行参数引用：含空白或引号时用双引号包住、内部引号转义 */
function quoteWin(arg) {
  const s = String(arg)
  if (s === '') return '""'
  if (!/[\s"]/.test(s)) return s
  return '"' + s.replace(/"/g, '\\"') + '"'
}

function runCheck(check) {
  const started = Date.now()
  if (check.file && !existsSync(join(ROOT, check.file))) {
    return { id: check.id, desc: check.desc, status: 'missing', ms: 0, output: '缺少执行文件：' + check.file }
  }
  const { cmd, args } = commandOf(check)
  const cwd = check.cwd ? join(ROOT, check.cwd) : ROOT
  // Windows 下必须走 shell（npm/mvn 是 .cmd）；此时把命令引成单个字符串传给 shell，
  // 不要 shell:true + args 数组（Node 会报 DEP0190，且参数转义语义不清）。
  const r = process.platform === 'win32'
    ? spawnSync([cmd, ...args].map(quoteWin).join(' '), { cwd, env: envWithToolchain(), encoding: 'utf8', shell: true })
    : spawnSync(cmd, args, { cwd, env: envWithToolchain(), encoding: 'utf8' })
  const output = ((r.stdout || '') + (r.stderr || ''))
  const ms = Date.now() - started
  if (check.id === 'test-backend' && r.status === 0) {
    const totals = writeBackendTestMarker()
    console.log('')
    console.log('  └ 后端测试汇总已落盘：tests=' + totals.tests + ' failures=' + totals.failures
      + ' errors=' + totals.errors + ' skipped=' + totals.skipped
      + '（' + totals.modules + ' 模块 / ' + totals.xmls + ' 份报告）')
  }
  return { id: check.id, desc: check.desc, status: r.status === 0 ? 'pass' : 'fail', ms, output: output.slice(-6000) }
}

const opts = parseArgs(process.argv.slice(2))
const selected = select(opts)

if (opts.list) {
  for (const c of selected) console.log(c.tier.padEnd(5) + c.id.padEnd(22) + c.desc)
  console.log('共 ' + selected.length + ' 项')
  process.exit(0)
}

console.log('不变量套件：' + selected.length + ' 项' + (opts.fast ? '（fast 档）' : '（全量）'))
console.log('')

const results = []
const startedAll = Date.now()
for (const check of selected) {
  process.stdout.write('  ' + check.id.padEnd(22))
  const r = runCheck(check)
  results.push(r)
  const mark = r.status === 'pass' ? '绿' : r.status === 'missing' ? '缺失' : '红'
  console.log(mark + '  ' + (r.ms / 1000).toFixed(1) + 's  ' + check.desc)
  if (r.status !== 'pass') {
    console.log('---- ' + check.id + ' 输出末尾 ----')
    console.log(r.output.split(/\r?\n/).slice(-30).join('\n'))
    console.log('---- 以上为 ' + check.id + ' ----')
  }
}

mkdirSync(OUT_DIR, { recursive: true })
const failed = results.filter((r) => r.status !== 'pass')
const report = {
  generatedAt: new Date().toISOString(),
  durationMs: Date.now() - startedAll,
  fast: opts.fast,
  total: results.length,
  passed: results.length - failed.length,
  failed: failed.length,
  results: results.map((r) => ({ id: r.id, desc: r.desc, status: r.status, ms: r.ms })),
}
writeFileSync(join(OUT_DIR, 'run-all-report.json'), JSON.stringify(report, null, 2) + '\n', 'utf8')

console.log('')
console.log('汇总：' + report.passed + ' 绿 / ' + report.failed + ' 红 / 共 ' + report.total + '，用时 ' + (report.durationMs / 1000).toFixed(1) + 's')
if (failed.length) {
  console.log('失败项：' + failed.map((r) => r.id + '(' + r.status + ')').join(', '))
  process.exit(1)
}
console.log('全部不变量成立。')
