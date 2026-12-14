#!/usr/bin/env node
/**
 * 声明式变异执行器（取代 scripts/mutation-verify.sh 的硬编码分支）。
 *
 * 原脚本把每条变异的 sed 表达式写死在 shell 里：加一条要改脚本、不能筛选、
 * 不能并行、失败时看不清是哪条没打红。现在变异点是数据（mutation/*.json），
 * 执行器只负责四件事：
 *   1. 施加变异（字面 find→replace），改不动就是「变异无效」，直接判失败；
 *   2. 跑该条声明的 verify 命令；
 *   3. 期望非零退出（测试变红）。零退出说明测试无效，判失败；
 *   4. 无论成败都还原（try/finally + 进程退出钩子）。
 *
 * 铁律：变异无效与变异未打红，在报告里都是失败，不是跳过。
 *
 * 用法：
 *   node scripts/invariants/mutation-runner.mjs --list
 *   node scripts/invariants/mutation-runner.mjs --area gis
 *   node scripts/invariants/mutation-runner.mjs --only encoding
 *   node scripts/invariants/mutation-runner.mjs --jobs 2 --timeout 300
 */
import { readFileSync, writeFileSync, existsSync, mkdirSync, readdirSync, unlinkSync, statSync, utimesSync, openSync, writeSync, closeSync } from 'node:fs'
import { join, dirname, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'
import { spawnSync } from 'node:child_process'

const ROOT = resolve(join(dirname(fileURLToPath(import.meta.url)), '..', '..'))
const REGISTRY_DIR = join(ROOT, 'scripts', 'invariants', 'mutation')
const OUT_DIR = join(ROOT, 'target', 'invariants')
const BACKUP_SUFFIX = '.mutation-backup'
const REQUIRED = ['id', 'area', 'file', 'find', 'replace', 'verify']

/**
 * 分域独占锁。
 *
 * 变异是「改文件 → 跑测试 → 还原」，同域并发会互相把对方的变异态还原成原文，
 * verify 读到干净代码 → 通过 → 被误判成「存活」（真实踩过：front-018 单跑 3s 变红，
 * 并发时被判 survived）。所以锁必须有。
 *
 * 但锁不必是全局的：gis 区只改 ruoyi/ruoyi-gis 的文件、verify 只跑 ruoyi-gis 的 mvn；
 * emg 区只改 ruoyi/ruoyi-emg。两个区的文件集合实测零交集（见 registry 的 file 字段）。
 * 全局锁会让 165 条 gis（~50 分钟）把 139 条 emg 干等 50 分钟。
 *
 * 策略：
 *   - 每个域一个锁文件 mutation.<area>.lock（独占创建 wx）；
 *   - 取锁时还要检查旧版全局锁 mutation.lock：若持有者的 area 与本次有交集（或为 '*'）则冲突；
 *     若其 area 与本次不相交（例如 legacy 锁 area=gis，本次跑 emg）则允许并行；
 *   - 按 area 字典序依次取，失败则回滚已取的锁。
 *
 * @param {string[]} areas 本次会改动的域（selected 的 area 去重）
 * @returns {{ok: boolean, release?: Function, holder?: string}}
 */
function acquireLocks(areas) {
  mkdirSync(OUT_DIR, { recursive: true })
  const wanted = [...new Set(areas)].sort()
  const legacyPath = join(OUT_DIR, 'mutation.lock')
  const aliveOf = (raw) => {
    try {
      const h = JSON.parse(raw)
      if (!h.pid) return false
      process.kill(h.pid, 0)
      return true
    } catch { return false }
  }
  // 旧版全局锁兼容：持有者已退出就清理；持有者活着且 area 与本次相交就冲突
  if (existsSync(legacyPath)) {
    let raw = ''
    try { raw = readFileSync(legacyPath, 'utf8') } catch { /* ignore */ }
    if (!aliveOf(raw)) {
      console.error('发现陈旧全局锁（持有进程已退出），清理')
      try { unlinkSync(legacyPath) } catch { /* ignore */ }
    } else {
      let area = '*'
      try { area = JSON.parse(raw).area || '*' } catch { /* ignore */ }
      const overlap = area === '*' || wanted.some((a) => a === area || a.startsWith(area) || area.startsWith(a))
      if (overlap) return { ok: false, holder: raw }
    }
  }
  const acquired = []
  for (const area of wanted) {
    const lockPath = join(OUT_DIR, 'mutation.' + area + '.lock')
    const writeLock = () => {
      const fd = openSync(lockPath, 'wx')
      writeSync(fd, JSON.stringify({ pid: process.pid, startedAt: new Date().toISOString(), area }))
      closeSync(fd)
    }
    try {
      writeLock()
    } catch (e) {
      if (e.code !== 'EEXIST') throw e
      let raw = ''
      try { raw = readFileSync(lockPath, 'utf8') } catch { /* ignore */ }
      if (aliveOf(raw)) {
        for (const p of acquired) { try { unlinkSync(p) } catch { /* ignore */ } }
        return { ok: false, holder: raw }
      }
      console.error('发现陈旧锁（持有进程已退出），接管：' + raw)
      try { unlinkSync(lockPath) } catch { /* ignore */ }
      writeLock()
    }
    acquired.push(lockPath)
  }
  const release = () => {
    for (const p of acquired) { try { unlinkSync(p) } catch { /* ignore */ } }
  }
  return { ok: true, release }
}
/* ---------------------------------------------------------------- 参数 */

export function parseArgs(argv) {
  const opts = { list: false, precheck: false, keepGoing: false, area: null, only: null, jobs: 1, timeout: 300 }
  for (let i = 0; i < argv.length; i++) {
    const arg = argv[i]
    if (arg === '--list') opts.list = true
    else if (arg === '--precheck') opts.precheck = true
    else if (arg === '--keep-going') opts.keepGoing = true
    else if (arg === '--area') opts.area = argv[++i]
    else if (arg === '--only') opts.only = argv[++i]
    else if (arg === '--jobs') opts.jobs = Number(argv[++i])
    else if (arg === '--timeout') opts.timeout = Number(argv[++i])
    else throw new Error('未知参数：' + arg)
  }
  if (!Number.isFinite(opts.jobs) || opts.jobs < 1) throw new Error('--jobs 必须是正整数')
  if (!Number.isFinite(opts.timeout) || opts.timeout < 1) throw new Error('--timeout 必须是正整数')
  return opts
}

/* ---------------------------------------------------------------- 登记表 */

export function loadRegistry() {
  if (!existsSync(REGISTRY_DIR)) throw new Error('登记表目录不存在：' + REGISTRY_DIR)
  const cases = []
  const seen = new Map()
  const files = readdirSync(REGISTRY_DIR).filter((f) => f.endsWith('.json')).sort()
  for (const name of files) {
    let parsed
    try {
      parsed = JSON.parse(readFileSync(join(REGISTRY_DIR, name), 'utf8'))
    } catch (e) {
      throw new Error(name + ' JSON 解析失败：' + e.message)
    }
    const list = Array.isArray(parsed) ? parsed : parsed.cases
    if (!Array.isArray(list)) throw new Error(name + '：缺少 cases 数组')
    for (const c of list) {
      for (const key of REQUIRED) {
        if (c[key] === undefined || c[key] === null || c[key] === '') {
          throw new Error(name + '：条目 ' + (c.id || '?') + ' 缺少字段 ' + key)
        }
      }
      if (seen.has(c.id)) throw new Error('变异 id 重复：' + c.id + '（' + seen.get(c.id) + ' 与 ' + name + '）')
      seen.set(c.id, name)
      cases.push({ ...c, registry: name })
    }
  }
  return cases
}

/* ---------------------------------------------------------------- 施加 / 还原 */

export function applyMutation(testCase) {
  const path = join(ROOT, testCase.file)
  if (!existsSync(path)) throw new Error('被变异文件不存在：' + testCase.file)
  const before = readFileSync(path, 'utf8')
  const occurrences = before.split(testCase.find).length - 1
  if (occurrences === 0) throw new Error('find 片段在 ' + testCase.file + ' 中不存在，变异无效')
  if (occurrences > 1 && !testCase.allowMultiple) {
    throw new Error('find 片段在 ' + testCase.file + ' 中出现 ' + occurrences + ' 次，需唯一')
  }
  const after = testCase.allowMultiple
    ? before.split(testCase.find).join(testCase.replace)
    : before.replace(testCase.find, () => testCase.replace)
  if (after === before) throw new Error('replace 结果与原文相同，变异无效：' + testCase.file)
  writeFileSync(path + BACKUP_SUFFIX, before, 'utf8')
  writeFileSync(path, after, 'utf8')
  // mvn 按 mtime 判增量：不 touch 会跑在旧 class 上，红得莫名其妙（原脚本踩过）
  const now = new Date()
  utimesSync(path, now, now)
  return path
}

export function restore(file) {
  const path = join(ROOT, file)
  const backup = path + BACKUP_SUFFIX
  if (!existsSync(backup)) return false
  writeFileSync(path, readFileSync(backup, 'utf8'), 'utf8')
  unlinkSync(backup)
  const now = new Date()
  utimesSync(path, now, now)
  return true
}

/* ---------------------------------------------------------------- 执行 */

const activeBackups = new Set()

/**
 * 注入本机工具链路径（java/maven 不在 PATH 时也能跑），并保持原有 PATH。
 *
 * 坑：Windows 的环境变量键名是 `Path`，不是 `PATH`。直接写 `env.PATH = ...`
 * 会在 Windows 上**新建**一个键、把原来的 Path 留在原地，而 cmd.exe 只认第一个
 * 大小写不敏感的匹配 —— 结果是 PATH 被覆盖成只剩 java+maven，`npx` 直接
 * 「不是内部或外部命令」。这种失败退出码非零，会被当成「变异被测试杀死」，
 * 于是几十条变异全部「变红」，全是假的。
 * 所以必须找到实际存在的那个键再赋值。
 *
 * @param {object} env 基础环境变量
 * @returns {object} 注入工具链后的环境变量
 */
function withToolchain(env) {
  const pathKey = Object.keys(env).find((k) => k.toUpperCase() === 'PATH') || 'PATH'
  const parts = []
  // 本机有锁定的 JDK17 就优先用它：环境里的 JAVA_HOME 可能是 JDK 25，
  // 而项目（BUILD.md / CI）钉的是 17，JDK 25 下 ArchUnit 会 import 失败。
  // CI 上该路径不存在，保留 setup-java 的 JAVA_HOME。
  if (existsSync('D:/work/tools/jdk-17.0.21.1+2')) {
    env.JAVA_HOME = 'D:/work/tools/jdk-17.0.21.1+2'
  }
  if (env.JAVA_HOME) parts.push(env.JAVA_HOME.replace(/\\/g, '/') + '/bin')
  if (existsSync('D:/work/tools/apache-maven-3.9.9/bin')) parts.push('D:/work/tools/apache-maven-3.9.9/bin')
  const existing = env[pathKey] || ''
  env[pathKey] = [...parts, existing].filter(Boolean).join(';')
  // 同时补齐小写形式，避免某些子进程只查 PATH
  if (pathKey !== 'PATH') env.PATH = env[pathKey]
  return env
}

function cleanupAll() {
  for (const file of activeBackups) {
    try { restore(file) } catch { /* 退出阶段尽力而为 */ }
  }
  activeBackups.clear()
}

function runVerify(testCase, timeoutSec) {
  const verify = testCase.verify
  const env = withToolchain({ ...process.env })
  const result = spawnSync(verify, {
    cwd: ROOT,
    shell: true,
    env,
    encoding: 'utf8',
    timeout: timeoutSec * 1000,
  })
  const out = ((result.stdout || '') + (result.stderr || '')).slice(-4000)
  // 环境级失败识别：命令根本没跑起来时退出码也是非零，会被误判成「变异被杀死」。
  // 这类假绿比「测试没打红」更危险，因为它静默地把整批变异变成无效证据。
  const ENV_FAILURE = /is not recognized as an internal or external command|command not found|'npx' is not recognized|不是内部或外部命令/i
  const envFailed = ENV_FAILURE.test(out)
  return {
    code: result.status === null ? -1 : result.status,
    output: out,
    timedOut: result.error?.code === 'ETIMEDOUT',
    envFailed,
  }
}

function executeOne(testCase, timeoutSec) {
  const started = Date.now()
  let applied = false
  try {
    applyMutation(testCase)
    applied = true
    activeBackups.add(testCase.file)
    const verify = runVerify(testCase, timeoutSec)
    const ms = Date.now() - started
    if (verify.envFailed) {
      return { id: testCase.id, area: testCase.area, status: 'env-failure', ms, detail: '验证命令没跑起来（工具链/PATH 问题），变异结果不可信', output: verify.output }
    }
    if (verify.code === 0) {
      return { id: testCase.id, area: testCase.area, status: 'survived', ms, detail: '变异后测试仍通过（测试无效）', output: verify.output }
    }
    if (verify.timedOut) {
      return { id: testCase.id, area: testCase.area, status: 'timeout', ms, detail: '验证命令超时', output: verify.output }
    }
    return { id: testCase.id, area: testCase.area, status: 'killed', ms, detail: '变异被测试捕获（符合预期）', output: verify.output }
  } catch (e) {
    return { id: testCase.id, area: testCase.area, status: 'invalid', ms: Date.now() - started, detail: e.message, output: '' }
  } finally {
    if (applied) {
      restore(testCase.file)
      activeBackups.delete(testCase.file)
    }
  }
}

/** 按模块分组串行、跨模块并行：同模块共享 target/，并行会互相踩 target 目录 */
function groupKeyOf(testCase) {
  if (testCase.group) return testCase.group
  if (testCase.verify.includes('ruoyi-gis')) return 'mvn:ruoyi-gis'
  if (testCase.verify.includes('ruoyi-emg')) return 'mvn:ruoyi-emg'
  return 'node'
}

export async function run(opts) {
  const all = loadRegistry()
  let selected = all
  if (opts.area) selected = selected.filter((c) => c.area === opts.area)
  if (opts.only) selected = selected.filter((c) => c.id.includes(opts.only))

  if (opts.list) {
    for (const c of selected) console.log(c.area.padEnd(10) + c.id.padEnd(48) + c.file)
    console.log('总计 ' + selected.length + ' 条（登记表共 ' + all.length + ' 条）')
    return 0
  }

  // --precheck：不施加变异，只确认「未变异时 verify 是绿的」。
  // 没有这一步，「变异后红了」可能是真的被测住，也可能是 verify 本来就红——
  // 后者是假绿：变异被杀与它毫无关系。所以 precheck 是变异验证的前置条件。
  if (opts.precheck) {
    // 预检不施加变异，但会跑 mvn 写 target/，必须与变异验证互斥。
    const lease = acquireLocks([...new Set(selected.map((c) => c.area))])
    if (!lease.ok) {
      console.error('另一个变异验证正在运行，预检退出：' + lease.holder)
      return 1
    }
    process.on('exit', lease.release)
    process.on('SIGINT', () => { lease.release(); process.exit(130) })
    // 去重：多条变异常常共用同一条 verify 命令（同一个测试类），
    // 预检「未变异时是否绿」与变异点无关，同一条命令跑一次即可。
    // gis 区 165 条 → 去重后只有 22 个 verify（省掉 20+ 分钟）。
    const byVerify = new Map()
    for (const c of selected) {
      if (!byVerify.has(c.verify)) byVerify.set(c.verify, [])
      byVerify.get(c.verify).push(c)
    }
    console.log('预检：' + selected.length + ' 条变异 → 去重后 ' + byVerify.size + ' 个 verify 命令')
    const bad = []
    for (const [verify, group] of byVerify) {
      process.stdout.write('[预检] ' + String(group.length).padStart(3) + ' 条共用 → ' + verify + ' ... ')
      const r = runVerify({ verify }, opts.timeout)
      if (r.code === 0) console.log('绿')
      else {
        console.log('红（未变异就该是绿的）')
        bad.push({ c: group[0], group, r })
      }
    }
    if (bad.length) {
      console.error('')
      for (const { c, r } of bad) {
        console.error('预检失败：' + c.area + '/' + c.id + ' —— ' + c.verify)
        console.error((r.output || '').split(/\r?\n/).slice(-15).join('\n'))
      }
      console.error('')
      console.error('这些条目的 verify 在未变异代码上就是红的，变异结果不可信。')
      return 1
    }
    console.log('预检通过：' + selected.length + ' 条的 verify 在未变异代码上全绿。')
    return 0
  }
  if (selected.length === 0) {
    console.error('没有匹配的变异条目')
    return 1
  }

  // ---- 独占锁（见 acquireLock 注释）
  const lease = acquireLocks([...new Set(selected.map((c) => c.area))])
  if (!lease.ok) {
    console.error('另一个变异验证正在运行（同域或全局锁），终止：' + lease.holder)
    console.error('变异会改源码文件，同域并发会互相还原、把「变红」变成「存活」或反过来。等它结束再跑。')
    return 1
  }
  const releaseLock = lease.release

  process.on('exit', () => { cleanupAll(); releaseLock() })
  process.on('SIGINT', () => { cleanupAll(); releaseLock(); process.exit(130) })

  // 只还原本次选中条目对应的残留备份。
  // 不能对「全部登记表」restore：那会把别的 runner 正在验证的变异文件还原掉。
  for (const c of selected) {
    try { restore(c.file) } catch { /* ignore */ }
  }

  const groups = new Map()
  for (const c of selected) {
    const key = groupKeyOf(c)
    if (!groups.has(key)) groups.set(key, [])
    groups.get(key).push(c)
  }

  const results = []
  const failures = []
  const startedAt = Date.now()
  const queue = [...groups.entries()]

  async function worker() {
    while (queue.length > 0) {
      const entry = queue.shift()
      if (!entry) break
      const [key, cases] = entry
      for (const c of cases) {
        const r = executeOne(c, opts.timeout)
        results.push(r)
        const mark = r.status === 'killed' ? '[变红]' : r.status === 'survived' ? '[未变红]' : '[' + r.status + ']'
        console.log(mark + ' ' + c.area + '/' + c.id + '  ' + r.detail + '  (' + r.ms + 'ms)')
        if (r.status !== 'killed') {
          failures.push(r)
          // 默认「遇到失败即终止」：CI 上要尽快给出结论。
          // --keep-going 时继续跑完，用于扩充登记表阶段一次性看到全部缺口。
          if (!opts.keepGoing) {
            cleanupAll()
            writeReport(results, all, startedAt, false)
            console.error('\n变异失败即终止：' + c.area + '/' + c.id + '\n' + (r.output || ''))
            return false
          }
          console.error('  继续（--keep-going）：' + c.id + '\n' + (r.output || '').split(/\r?\n/).slice(-12).join('\n'))
        }
      }
    }
    return true
  }

  const workers = []
  for (let i = 0; i < Math.min(opts.jobs, groups.size); i++) workers.push(worker())
  const outcomes = await Promise.all(workers)
  const ok = outcomes.every(Boolean) && failures.length === 0
  writeReport(results, all, startedAt, ok)
  if (failures.length) {
    console.error('')
    console.error('未通过 ' + failures.length + ' 条：')
    for (const f of failures) console.error('  · ' + f.area + '/' + f.id + '  ' + f.status + '  ' + f.detail)
  }

  const byArea = new Map()
  for (const r of results) {
    const a = byArea.get(r.area) || { killed: 0, bad: 0 }
    if (r.status === 'killed') a.killed++
    else a.bad++
    byArea.set(r.area, a)
  }
  console.log('')
  for (const [area, s] of [...byArea.entries()].sort()) {
    console.log('  ' + area.padEnd(12) + '变红 ' + s.killed + ' / 失败 ' + s.bad)
  }
  console.log('变异验证：' + results.filter((r) => r.status === 'killed').length + ' 变红 / ' + results.length + ' 总（登记表 ' + all.length + ' 条）')
  return ok ? 0 : 1
}

function writeReport(results, all, startedAt, ok) {
  mkdirSync(OUT_DIR, { recursive: true })
  const report = {
    generatedAt: new Date().toISOString(),
    durationMs: Date.now() - startedAt,
    ok,
    registryTotal: all.length,
    executed: results.length,
    killed: results.filter((r) => r.status === 'killed').length,
    results: results.map((r) => ({ id: r.id, area: r.area, status: r.status, ms: r.ms, detail: r.detail })),
  }
  writeFileSync(join(OUT_DIR, 'mutation-report.json'), JSON.stringify(report, null, 2) + '\n', 'utf8')
  // 分域锁之后 gis/emg/front/build 会并行，共用的 mutation-report.json 会被互相覆盖
  // （谁最后结束谁说了算）。按本次执行的 area 集合另存一份，互不覆盖，供验收引用。
  const areas = [...new Set(results.map((r) => r.area))].sort()
  const name = areas.length === 1 ? 'mutation-report.' + areas[0] + '.json' : 'mutation-report.' + areas.join('+') + '.json'
  writeFileSync(join(OUT_DIR, name), JSON.stringify({ ...report, areas }, null, 2) + '\n', 'utf8')
}

const invokedDirectly = process.argv[1] && process.argv[1].replace(/\\/g, '/').endsWith('scripts/invariants/mutation-runner.mjs')
if (invokedDirectly) {
  run(parseArgs(process.argv.slice(2)))
    .then((code) => process.exit(code))
    .catch((e) => { cleanupAll(); console.error(e.message); process.exit(1) })
}
