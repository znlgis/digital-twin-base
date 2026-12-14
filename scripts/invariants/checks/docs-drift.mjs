#!/usr/bin/env node
/**
 * 文档漂移守卫：现场重算项目状态数字，与 README / docs/项目状态总览.md 里写出来的数字逐项比对。
 *
 * 为什么需要它：`scripts/gen-status-doc.py` 是「生成器」，生成器自己不会失败 ——
 * 它只会把错的数字写进文档。历史上它只扫 ruoyi-gis 的 surefire 报告，于是文档写 179、
 * 实际 485；插件数写 8、实际 14；SQL 迁移写 7、实际 18；提交数写 33、实际 110。
 * 本守卫不看生成器，**只用 node 现场重算**，所以生成器漏扫/写死都会被它抓出来。
 *
 * 判定口径：
 *   - 后端测试：递归汇总 ruoyi/<module>/target/surefire-reports 下的 TEST-*.xml 的
 *               tests / failures / errors / skipped
 *   - 接口授权矩阵：两块矩阵测试类（gis 的 EndpointAuthorizationMatrixTest、emg 的
 *               EmgEndpointAuthorizationMatrixTest）各自的 @Test 方法数，合计；口径是测试方法数不是端点数
 *   - 提交数  ：以文档头部的「基线：<hash>」为锚，`git rev-list --count <hash>`；基线必须是当前 HEAD 的祖先
 *               （每次提交都让提交数变，若直接比 HEAD 会让守卫在每个新提交上误红；锚定基线后，
 *                「文档写 X、实际 Y」照样会红，且不会因为多了新提交就红）
 *   - 代码行数：与生成器相同的目录与排除规则（target/dist/node_modules/build-cache/coverage）
 *   - SQL 迁移：sql 目录下递归的 V 前缀、E 前缀 .sql
 *   - 插件    ：geolibre-plugins/packages/<插件>/plugin.json（平台 geolibre- / 业务 emg- 前缀）
 *   - 前端测试：portal / geolibre-plugins 现场跑 vitest（JSON reporter）；门户 E2E 跑 playwright --list
 *   - 数据表  ：docker exec 查询；docker 不可用时记 SKIP 并说明理由（不假装通过）
 *
 * 依赖缺失（无 surefire 报告、未装 node_modules、无 docker）时对应项输出「SKIP + 原因」：
 *   默认退出码仍为 0，但**全部**数字项都 SKIP 时判失败（防止守卫变成永远通过的空壳）；
 *   加 --require-all 时任何 SKIP 都判失败（本地/带产物的 CI 用）。
 *
 * 用法：
 *   node scripts/invariants/checks/docs-drift.mjs                 # 全量（含前端实跑）
 *   node scripts/invariants/checks/docs-drift.mjs --fast          # 跳过前端实跑与 DB 查询
 *   node scripts/invariants/checks/docs-drift.mjs --require-all   # 有 SKIP 即失败
 *
 * 跨平台：只用 node 内置模块，不写死 Windows 路径；子进程用 process.execPath 跑 node 脚本。
 */
import { existsSync, readFileSync, readdirSync, statSync, rmSync, mkdirSync, writeFileSync } from 'node:fs'
import { spawnSync } from 'node:child_process'
import { join, dirname, resolve, extname } from 'node:path'
import { fileURLToPath } from 'node:url'
import { tmpdir } from 'node:os'

const ROOT = resolve(join(dirname(fileURLToPath(import.meta.url)), "..", "..", ".."))
const STATUS_DOC = "docs/项目状态总览.md"
const README = "README.md"

const SKIP_DIRS = new Set(["target", "dist", "node_modules", "build-cache", "coverage", ".git"])
const CODE_EXTS = new Set([".java", ".js", ".vue", ".ts"])
const BACKEND_MODULES = ["ruoyi-admin", "ruoyi-common", "ruoyi-emg", "ruoyi-framework",
  "ruoyi-generator", "ruoyi-gis", "ruoyi-gis-spi", "ruoyi-quartz", "ruoyi-system"]

const args = process.argv.slice(2)
const FAST = args.includes("--fast")
const REQUIRE_ALL = args.includes("--require-all")

/* ---------------------------------------------------------------- 结果台账 */
const results = []
function record(kind, id, detail) {
  results.push({ kind, id, detail })
}
function pass(id, detail) { record("PASS", id, detail) }
function fail(id, detail) { record("FAIL", id, detail) }
function skip(id, detail) { record("SKIP", id, detail) }

/* ---------------------------------------------------------------- 通用工具 */
function readText(rel) {
  return readFileSync(join(ROOT, rel), "utf8")
}

function walkCode(relDir) {
  const base = join(ROOT, relDir)
  if (!existsSync(base)) return []
  const out = []
  const stack = [base]
  while (stack.length) {
    const dir = stack.pop()
    for (const entry of readdirSync(dir, { withFileTypes: true })) {
      if (SKIP_DIRS.has(entry.name)) continue
      const p = join(dir, entry.name)
      if (entry.isDirectory()) stack.push(p)
      else if (CODE_EXTS.has(extname(p))) out.push(p)
    }
  }
  return out
}

function countLines(file) {
  const buf = readFileSync(file)
  let n = 0
  for (let i = 0; i < buf.length; i++) if (buf[i] === 10) n++
  if (buf.length && buf[buf.length - 1] !== 10) n++
  return n
}

function countLoc(relDirs) {
  const files = []
  for (const d of relDirs) files.push(...walkCode(d))
  return { files: files.length, lines: files.reduce((a, f) => a + countLines(f), 0) }
}

/* ---------------------------------------------------------------- 统计口径（与 gen-status-doc.py 一致） */

/**
 * 后端测试汇总：优先读 run-all 在干净全量跑后落盘的 target/invariants/backend-tests.json。
 *
 * 为什么不能直接读 surefire：变异执行会把报告写成 failures>0（见 scripts/invariants/run-all.mjs
 * 里 writeBackendTestMarker 的注释）。直接读磁盘报告会周期性误红/误绿。
 *
 * 返回：
 *   { source: "marker"|"surefire", tests, failures, errors, skipped, moduleCount, xmls, ... }
 *   { polluted: true, failures, errors, newest }   ← 只有磁盘报告且含失败/错误（newest = 最新报告 mtime）
 *   null                                            ← 完全没有数据
 */
function backendStats() {
  const markerPath = join(ROOT, "target", "invariants", "backend-tests.json")
  const disk = surefireStats()
  let marker = null
  if (existsSync(markerPath)) {
    try {
      const m = JSON.parse(readFileSync(markerPath, "utf8"))
      if (m && typeof m.tests === "number") {
        marker = {
          source: "marker",
          tests: Number(m.tests) || 0,
          failures: Number(m.failures) || 0,
          errors: Number(m.errors) || 0,
          skipped: Number(m.skipped) || 0,
          moduleCount: Number(m.modules) || 0,
          xmls: Number(m.xmls) || 0,
          generatedAt: m.generatedAt || "",
          commit: m.commit || "",
        }
      }
    } catch { marker = null }
  }
  if (marker && marker.failures === 0 && marker.errors === 0) {
    if (disk && disk.failures === 0 && disk.errors === 0 &&
        (disk.tests !== marker.tests || disk.skipped !== marker.skipped)) {
      record("INFO", "backend-marker-stale",
        "干净标记 tests=" + marker.tests + "/skipped=" + marker.skipped + " 与磁盘最新报告 tests=" +
        disk.tests + "/skipped=" + disk.skipped + " 不一致；标记可能过期，重跑 node scripts/invariants/run-all.mjs 刷新")
    }
    return marker
  }
  if (disk) {
    if (disk.failures > 0 || disk.errors > 0) {
      return {
        polluted: true, failures: disk.failures, errors: disk.errors, newest: disk.latest,
        tests: disk.tests, skipped: disk.skipped, moduleCount: disk.modules.length, xmls: disk.reports,
      }
    }
    return {
      source: "surefire",
      tests: disk.tests,
      failures: disk.failures,
      errors: disk.errors,
      skipped: disk.skipped,
      moduleCount: disk.modules.length,
      xmls: disk.reports,
      latest: disk.latest,
      generatedAt: "",
      commit: "",
    }
  }
  return null
}

function surefireStats() {
  const base = join(ROOT, "ruoyi")
  if (!existsSync(base)) return null
  const dirs = []
  const stack = [base]
  while (stack.length) {
    const dir = stack.pop()
    for (const entry of readdirSync(dir, { withFileTypes: true })) {
      const p = join(dir, entry.name)
      if (entry.isDirectory()) {
        if (entry.name === "surefire-reports") dirs.push(p)
        else if (entry.name !== "target") stack.push(p)
        else {
          const inner = join(p, "surefire-reports")
          if (existsSync(inner)) dirs.push(inner)
        }
      }
    }
  }
  const modules = []
  let tests = 0, failures = 0, errors = 0, skipped = 0, reports = 0, latest = 0
  for (const d of dirs.sort()) {
    const xmls = readdirSync(d).filter((f) => /^TEST-.*\.xml$/.test(f)).sort()
    if (!xmls.length) continue
    const mod = d.split(/[\\/]/).slice(-3)[0]
    let mt = 0, mf = 0, me = 0, ms = 0
    for (const f of xmls) {
      const p = join(d, f)
      latest = Math.max(latest, statSync(p).mtimeMs)
      const text = readFileSync(p, "utf8")
      const m = /<testsuite\b[^>]*>/.exec(text)
      if (!m) continue
      for (const attr of ["tests", "failures", "errors", "skipped"]) {
        const mm = new RegExp("\\b" + attr + '="(\\d+)"').exec(m[0])
        const n = mm ? Number(mm[1]) : 0
        if (attr === "tests") mt += n
        else if (attr === "failures") mf += n
        else if (attr === "errors") me += n
        else ms += n
      }
    }
    modules.push({ module: mod, tests: mt, failures: mf, errors: me, skipped: ms, reports: xmls.length })
    tests += mt; failures += mf; errors += me; skipped += ms; reports += xmls.length
  }
  if (!modules.length) return null
  return { tests, failures, errors, skipped, modules, reports, latest }
}

function pluginList() {
  const dir = join(ROOT, "geolibre-plugins", "packages")
  if (!existsSync(dir)) return []
  const out = []
  for (const entry of readdirSync(dir, { withFileTypes: true }).sort((a, b) => a.name.localeCompare(b.name))) {
    if (!entry.isDirectory()) continue
    const mf = join(dir, entry.name, "plugin.json")
    if (!existsSync(mf)) continue
    let m
    try { m = JSON.parse(readFileSync(mf, "utf8")) } catch { continue }
    const dist = join(dir, entry.name, "dist", "index.js")
    out.push({
      id: m.id || entry.name,
      name: m.name || "",
      version: m.version || "",
      bytes: existsSync(dist) ? statSync(dist).size : 0,
      kind: entry.name.startsWith("geolibre-") ? "platform"
        : entry.name.startsWith("emg-") ? "business" : "unknown",
    })
  }
  return out
}

function sqlMigrations() {
  const base = join(ROOT, "sql")
  if (!existsSync(base)) return null
  const files = []
  const stack = [base]
  while (stack.length) {
    const dir = stack.pop()
    for (const entry of readdirSync(dir, { withFileTypes: true })) {
      const p = join(dir, entry.name)
      if (entry.isDirectory()) stack.push(p)
      else if (/\.sql$/.test(entry.name) && /^[VE]/.test(entry.name)) {
        files.push({ path: p, business: p.split(/[\\/]/).includes("emg") })
      }
    }
  }
  return {
    total: files.length,
    platform: files.filter((f) => !f.business).length,
    business: files.filter((f) => f.business).length,
  }
}

function git(args) {
  const r = spawnSync("git", args, { cwd: ROOT, encoding: "utf8" })
  if (r.status !== 0) return null
  return (r.stdout || "").trim()
}

function dbCounts() {
  const run = (argv) => {
    const r = spawnSync("docker", argv, { cwd: ROOT, encoding: "utf8", timeout: 60000 })
    if (r.status !== 0) return null
    const nums = (r.stdout || "").split(/\r?\n/).map((s) => s.trim()).filter((s) => /^\d+$/.test(s))
    return nums.length ? Number(nums[0]) : null
  }
  const postgis = run(["exec", "gis-postgis", "psql", "-U", "gis", "-d", "gisbase", "-tAc",
    "SELECT count(*) FROM information_schema.tables WHERE table_schema='public' AND table_name LIKE 'gis_%'"])
  const mariadb = run(["exec", "gis-mysql", "mariadb", "-uroot", "-proot_dev_pwd", "ry-vue", "-N", "-e",
    "SELECT count(*) FROM information_schema.tables WHERE table_schema='ry-vue'"])
  return postgis === null && mariadb === null ? null : { postgis, mariadb }
}

function runNode(argsArr, cwd) {
  const r = spawnSync(process.execPath, argsArr, { cwd, encoding: "utf8", timeout: 300000 })
  return { status: r.status, stdout: r.stdout || "", stderr: r.stderr || "" }
}

function frontendStats() {
  const out = {}
  const vitestOf = (cwd) => join(ROOT, cwd, "node_modules", "vitest", "vitest.mjs")
  for (const [key, cwd] of [["portal", "portal"], ["plugins", "geolibre-plugins"]]) {
    const vitest = vitestOf(cwd)
    if (!existsSync(vitest)) {
      out[key] = { error: "依赖未安装：" + cwd + "/node_modules/vitest 不存在（cd " + cwd + " && npm ci）" }
      continue
    }
    mkdirSync(join(ROOT, "target"), { recursive: true })
    const jsonPath = join(ROOT, "target", "docs-drift-" + key + "-vitest.json")
    const r = runNode([vitest, "run", "--reporter=json", "--outputFile=" + jsonPath], join(ROOT, cwd))
    if (!existsSync(jsonPath)) {
      out[key] = { error: "vitest 未产出 JSON 报告（退出码 " + r.status + "）" }
      continue
    }
    try {
      const j = JSON.parse(readFileSync(jsonPath, "utf8"))
      out[key] = {
        total: Number(j.numTotalTests || 0),
        failed: Number(j.numFailedTests || 0),
        files: Array.isArray(j.testResults) ? j.testResults.length : 0,
        exit: r.status,
      }
    } catch {
      out[key] = { error: "vitest JSON 报告解析失败" }
    }
  }
  const cli = join(ROOT, "portal", "node_modules", "@playwright", "test", "cli.js")
  if (!existsSync(cli)) {
    out.e2e = { error: "依赖未安装：portal/node_modules/@playwright/test 不存在" }
  } else {
    const r = runNode([cli, "test", "--list"], join(ROOT, "portal"))
    const m = /Total:\s*(\d+)\s+tests?\s+in\s+(\d+)\s+files?/.exec(r.stdout)
    out.e2e = m ? { total: Number(m[1]), files: Number(m[2]), exit: r.status }
      : { error: "playwright --list 输出无法解析（退出码 " + r.status + "）" }
  }
  return out
}

/* ---------------------------------------------------------------- 文档解析 */
function extractTable(text) {
  /** 返回 { 行标签: { cells: [...], line } }，只解析 markdown 表格行 */
  const rows = new Map()
  for (const line of text.split(/\r?\n/)) {
    const t = line.trim()
    if (!t.startsWith("|") || !t.endsWith("|")) continue
    const cells = t.slice(1, -1).split("|").map((s) => s.trim())
    if (!cells.length) continue
    const label = cells[0].replace(/\*/g, "").trim()
    if (!label || /^-{3,}$/.test(label)) continue
    if (!rows.has(label)) rows.set(label, [])
    rows.get(label).push({ cells, line: t })
  }
  return rows
}

function firstMatch(text, re, group = 1) {
  const m = re.exec(text)
  return m ? m[group] : null
}

function parseStatusDoc(text) {
  const rows = extractTable(text)
  const get = (label) => (rows.get(label) || [])[0] || null
  const data = {}

  const t = get("后端测试")
  if (t) {
    const m = /\*\*(\d+)\*\* 个（失败 (\d+)，错误 (\d+)，跳过 (\d+)）/.exec(t.cells[1])
    data.backend = m ? { tests: +m[1], failures: +m[2], errors: +m[3], skipped: +m[4] } : null
    const src = /（(\d+) 模块 \/ (\d+) 个 XML）/.exec(t.cells[2] || "")
    data.backendSource = src ? { modules: +src[1], xmls: +src[2] } : null
  }
  const a = get("接口授权矩阵")
  if (a) {
    const m = /(\d+) 项（gis (\d+) \/ emg (\d+)）/.exec(a.cells[1])
    data.authz = m ? { total: +m[1], gis: +m[2], emg: +m[3] } : null
  }
  const g = get("Git 提交")
  if (g) { const m = /(\d+)/.exec(g.cells[1].replace(/\*/g, "")); data.commits = m ? +m[1] : null }
  for (const [label, key] of [
    ["后端主代码", "locBackendMain"], ["后端测试代码", "locBackendTest"],
    ["管理端前端代码", "locRuoyiUi"], ["门户前端代码", "locPortal"], ["插件代码", "locPlugins"],
  ]) {
    const row = get(label)
    if (!row) continue
    const m = /([\d,]+) 文件 \/ ([\d,]+) 行/.exec(row.cells[1])
    data[key] = m ? { files: +m[1].replace(/,/g, ""), lines: +m[2].replace(/,/g, "") } : null
  }
  const s = get("SQL 迁移")
  if (s) {
    const m = /(\d+) 个（平台 (\d+) \/ 业务 (\d+)）/.exec(s.cells[1])
    data.sql = m ? { total: +m[1], platform: +m[2], business: +m[3] } : null
  }
  const pg = get("PostGIS 业务表")
  if (pg) { const m = /(\d+) 张/.exec(pg.cells[1]); data.postgis = m ? +m[1] : null }
  const my = get("MariaDB 表")
  if (my) { const m = /(\d+) 张/.exec(my.cells[1]); data.mariadb = m ? +m[1] : null }
  const pl = get("GeoLibre 插件")
  if (pl) {
    const m = /(\d+) 个（平台 (\d+) \/ 业务 (\d+)）/.exec(pl.cells[1])
    data.plugins = m ? { total: +m[1], platform: +m[2], business: +m[3] } : null
  }

  const baseline = /基线：\s*`([0-9a-f]+)`/.exec(text)
  data.baseline = baseline ? baseline[1] : null

  // 插件清单表：表头是 | id | 名称 | 版本 | 产物大小 |，数据行逐行解析
  data.pluginRows = []
  const lines = text.split(/\r?\n/)
  const headerIdx = lines.findIndex((l) => /^\|\s*id\s*\|\s*名称\s*\|/.test(l.trim()))
  if (headerIdx >= 0) {
    for (let i = headerIdx + 1; i < lines.length; i++) {
      const t = lines[i].trim()
      if (!t.startsWith("|")) break
      const cells = t.slice(1, -1).split("|").map((s) => s.trim())
      if (cells.length < 4 || /^-{3,}/.test(cells[0])) continue
      data.pluginRows.push({ id: cells[0], name: cells[1], version: cells[2], size: cells[3] })
    }
  }
  return data
}

function parseReadmeBlock(text) {
  const start = text.indexOf("<!-- AUTO-STATS:BEGIN")
  const end = text.indexOf("<!-- AUTO-STATS:END -->")
  if (start < 0 || end < 0 || end < start) return null
  const block = text.slice(start, end)
  const rows = extractTable(block)
  const data = {}
  const get = (label) => (rows.get(label) || [])[0] || null
  const b = get("后端测试")
  if (b) {
    const m = /\*\*(\d+)\*\* 个（失败 (\d+)，错误 (\d+)，跳过 (\d+)）/.exec(b.cells[1])
    data.backend = m ? { tests: +m[1], failures: +m[2], errors: +m[3], skipped: +m[4] } : null
  }
  const a = get("接口授权矩阵")
  if (a) {
    const m = /(\d+) 项（gis (\d+) \/ emg (\d+)）/.exec(a.cells[1])
    data.authz = m ? { total: +m[1], gis: +m[2], emg: +m[3] } : null
  }
  const p = get("门户单元测试")
  if (p) {
    const m = /\*\*(\d+)\*\* 个（(\d+) 个文件，失败 (\d+)）/.exec(p.cells[1])
    data.portalTests = m ? { total: +m[1], files: +m[2], failed: +m[3] } : null
  }
  const pl = get("插件契约测试")
  if (pl) {
    const m = /\*\*(\d+)\*\* 个（(\d+) 个文件，失败 (\d+)）/.exec(pl.cells[1])
    data.pluginTests = m ? { total: +m[1], files: +m[2], failed: +m[3] } : null
  }
  const e = get("门户 E2E")
  if (e) {
    const m = /(\d+) 个用例（(\d+) 个 spec 文件）/.exec(e.cells[1])
    data.e2e = m ? { total: +m[1], files: +m[2] } : null
  }
  const o = get("离线化静态守卫")
  if (o) { const m = /(\d+) 项/.exec(o.cells[1]); data.offlineGuard = m ? +m[1] : null }
  const c = get("CI job")
  if (c) { const m = /(\d+) 个/.exec(c.cells[1]); data.ciJobs = m ? +m[1] : null }
  return data
}

/* ---------------------------------------------------------------- 比对 */
function compare(id, docLabel, docValue, actual, opts = {}) {
  if (actual === null || actual === undefined) {
    skip(id, opts.skipReason || "无法现场重算（" + docLabel + "）")
    return
  }
  if (docValue === null || docValue === undefined) {
    fail(id, docLabel + "：文档里找不到这一项（或格式不可解析），而实际可算 = " + JSON.stringify(actual))
    return
  }
  if (JSON.stringify(docValue) !== JSON.stringify(actual)) {
    fail(id, docLabel + "：文档写 " + JSON.stringify(docValue) + "，实际 " + JSON.stringify(actual))
  } else {
    pass(id, docLabel + " = " + JSON.stringify(actual))
  }
}

function main() {
  const statusPath = join(ROOT, STATUS_DOC)
  const readmePath = join(ROOT, README)
  if (!existsSync(statusPath)) {
    console.error("缺少 " + STATUS_DOC + "，先跑 python scripts/gen-status-doc.py")
    process.exit(1)
  }
  if (!existsSync(readmePath)) {
    console.error("缺少 README.md")
    process.exit(1)
  }
  const statusText = readText(STATUS_DOC)
  const readmeText = readText(README)
  const doc = parseStatusDoc(statusText)
  const rd = parseReadmeBlock(readmeText)
  if (!rd) {
    fail("readme-block", "README.md 缺少 AUTO-STATS 标记块（生成器会写入，勿删）")
  }

  /* 1) 后端测试：干净标记优先；磁盘 surefire 疑似变异残留时判红，不拿污染数据比对 */
  const sf = backendStats()
  if (!sf) {
    skip("backend-tests", "未找到 target/invariants/backend-tests.json 与 surefire 报告" +
      "（先跑 node scripts/invariants/run-all.mjs 或 mvn test）——文档数字无法验证")
  } else if (sf.polluted) {
    fail("backend-tests", "磁盘 surefire 报告疑似变异残留（failures=" + sf.failures +
      "，errors=" + sf.errors + "，最新报告 " + new Date(sf.newest).toISOString() + "）。不拿污染数据比对：" +
      "先跑一次干净的全量 mvn test，或 node scripts/invariants/run-all.mjs")
    fail("backend-tests-source", "后端测试来源不可用：surefire 报告被判为变异残留，模块/XML 数也不可比对")
  } else {
    const actual = { tests: sf.tests, failures: sf.failures, errors: sf.errors, skipped: sf.skipped }
    compare("backend-tests", "后端测试（来源 " + sf.source + "）", doc.backend, actual)
    compare("backend-tests-source", "后端测试来源（模块/XML 数，来源 " + sf.source + "）",
      doc.backendSource, { modules: sf.moduleCount, xmls: sf.xmls })
    if (rd) compare("readme-backend-tests", "README 后端测试（来源 " + sf.source + "）", rd.backend, actual)
  }

  /* 2) 接口授权矩阵 @Test 数：gis 矩阵 + emg 矩阵，两块分别数再给总数 */
  const authzCount = (() => {
    const defs = [
      ["gis", "ruoyi/ruoyi-gis/src/test/java/com/ruoyi/gis/security/EndpointAuthorizationMatrixTest.java"],
      ["emg", "ruoyi/ruoyi-emg/src/test/java/com/ruoyi/emg/security/EmgEndpointAuthorizationMatrixTest.java"],
    ]
    const counts = {}
    for (const [key, rel] of defs) {
      const p = join(ROOT, rel)
      counts[key] = existsSync(p) ? (readFileSync(p, "utf8").match(/^\s*@Test\b/gm) || []).length : 0
    }
    if (!counts.gis && !counts.emg) return null
    return { total: counts.gis + counts.emg, gis: counts.gis, emg: counts.emg }
  })()
  compare("authz-matrix", "接口授权矩阵 @Test 数（gis + emg）", doc.authz, authzCount, {
    skipReason: "未找到两块授权矩阵测试类（gis/emg）",
  })
  if (rd) compare("readme-authz-matrix", "README 接口授权矩阵", rd.authz, authzCount)

  /* 3) 提交数（锚定文档基线提交） */
  const head = git(["rev-parse", "--short", "HEAD"])
  const baseline = doc.baseline
  if (!head || !baseline) {
    skip("git-commits", "无 git 或文档缺少「基线：<hash>」，无法锚定提交数")
  } else {
    const shallow = git(["rev-parse", "--is-shallow-repository"])
    const known = git(["cat-file", "-t", baseline])
    if (shallow === "true" || known !== "commit") {
      skip("git-commits", "浅克隆或基线 " + baseline + " 不在本地历史（CI 需 fetch-depth: 0）")
    } else {
      const ancestor = spawnSync("git", ["merge-base", "--is-ancestor", baseline, "HEAD"], { cwd: ROOT })
      if (ancestor.status !== 0) {
        fail("git-commits", "文档基线 " + baseline + " 不是当前 HEAD 的祖先；文档记录的是别的分支状态")
      } else {
        const countAtBaseline = Number(git(["rev-list", "--count", baseline]))
        compare("git-commits", "Git 提交数（基线 " + baseline + "）", doc.commits, countAtBaseline)
        if (head !== baseline) {
          const headCount = Number(git(["rev-list", "--count", "HEAD"]))
          record("INFO", "git-head-drift", "当前 HEAD " + head + "（" + headCount + " 提交）晚于文档基线 " +
            baseline + "（" + countAtBaseline + " 提交）；提交数按基线锚定校验，重生成文档即更新")
        }
      }
    }
  }

  /* 4) 代码行数 */
  const locChecks = [
    ["loc-backend-main", "后端主代码", doc.locBackendMain,
      BACKEND_MODULES.map((m) => "ruoyi/" + m + "/src/main/java")],
    ["loc-backend-test", "后端测试代码", doc.locBackendTest,
      BACKEND_MODULES.map((m) => "ruoyi/" + m + "/src/test/java")],
    ["loc-ruoyi-ui", "管理端前端代码", doc.locRuoyiUi, ["ruoyi-ui/src"]],
    ["loc-portal", "门户前端代码", doc.locPortal, ["portal/src"]],
    ["loc-plugins", "插件代码", doc.locPlugins,
      readdirSync(join(ROOT, "geolibre-plugins", "packages"), { withFileTypes: true })
        .filter((e) => e.isDirectory()).map((e) => "geolibre-plugins/packages/" + e.name + "/src")],
  ]
  for (const [id, label, docValue, dirs] of locChecks) {
    compare(id, label, docValue, countLoc(dirs))
  }

  /* 5) SQL 迁移 */
  compare("sql-migrations", "SQL 迁移", doc.sql, sqlMigrations(), {
    skipReason: "sql/ 目录不存在",
  })

  /* 6) 插件：总数 / 平台 / 业务 / 清单表逐行 */
  const plugins = pluginList()
  const platform = plugins.filter((p) => p.kind === "platform")
  const business = plugins.filter((p) => p.kind === "business")
  compare("plugins", "GeoLibre 插件", doc.plugins,
    { total: plugins.length, platform: platform.length, business: business.length })
  const listed = doc.pluginRows
  const idsDoc = listed.map((p) => p.id)
  const idsDisk = plugins.map((p) => p.id)
  if (idsDoc.length !== idsDisk.length || idsDoc.some((id) => !idsDisk.includes(id))) {
    fail("plugin-table", "插件清单表与磁盘 plugin.json 不一致：文档 " + idsDoc.length + " 行 " +
      JSON.stringify(idsDoc) + "，磁盘 " + idsDisk.length + " 个 " + JSON.stringify(idsDisk))
  } else {
    const versionMismatch = plugins.filter((p) => {
      const row = listed.find((r) => r.id === p.id)
      return row && row.version !== p.version
    })
    if (versionMismatch.length) {
      fail("plugin-table-versions", "插件版本与 plugin.json 不一致：" +
        versionMismatch.map((p) => {
          const row = listed.find((r) => r.id === p.id)
          return p.id + "（文档 " + row.version + " / 磁盘 " + p.version + "）"
        }).join(", "))
    } else {
      pass("plugin-table", "插件清单表 " + idsDoc.length + " 行与磁盘 plugin.json 一致（id/版本）")
    }
    // 产物大小只有在 dist/ 存在时才有意义：dist/ 被 .gitignore 忽略，
    // 干净检出（CI）里根本没有构建产物，此时 disksize 全是 0。
    // 这种情况必须显式 SKIP 并说明原因，不能判红（判红等于要求 CI 先 build），
    // 也不能静默通过（那等于没校验）。有产物时仍然逐项比对。
    const missingDist = plugins.filter((p) => p.bytes === 0).map((p) => p.id)
    if (missingDist.length) {
      skip("plugin-table-sizes", "未构建插件产物（dist/index.js 缺失）：" + missingDist.length
        + " 个插件无法比对产物大小；先 cd geolibre-plugins && pnpm -r build（不是通过）")
    }
    const sizeMismatch = plugins.filter((p) => {
      const row = listed.find((r) => r.id === p.id)
      if (!row || p.bytes === 0) return false
      const tenths = Math.floor((p.bytes * 10) / 1024 + 0.5)
      const expect = (tenths / 10).toFixed(1) + " KB"
      return row.size !== expect
    })
    if (sizeMismatch.length) {
      fail("plugin-table-sizes", "插件产物大小与磁盘 dist/index.js 不一致：" +
        sizeMismatch.map((p) => {
          const row = listed.find((r) => r.id === p.id)
          const tenths = Math.floor((p.bytes * 10) / 1024 + 0.5)
          return p.id + "（文档 " + row.size + " / 磁盘 " + (tenths / 10).toFixed(1) + " KB）"
        }).join(", "))
    } else if (!missingDist.length) {
      pass("plugin-table-sizes", "插件产物大小与磁盘一致（" + plugins.length + " 个）")
    }
  }

  /* 7) 数据表（docker 不可用则 SKIP） */
  const db = dbCounts()
  if (!db) {
    skip("postgis-tables", "docker 不可用或容器未启动，无法现场查表数（不是通过）")
    skip("mariadb-tables", "docker 不可用或容器未启动，无法现场查表数（不是通过）")
  } else {
    compare("postgis-tables", "PostGIS 业务表", doc.postgis, db.postgis)
    compare("mariadb-tables", "MariaDB 表", doc.mariadb, db.mariadb)
  }

  /* 8) 前端实跑 */
  let fe = null
  if (FAST) {
    skip("portal-tests", "--fast 档跳过前端实跑（不是通过）")
    skip("plugin-tests", "--fast 档跳过前端实跑（不是通过）")
    skip("e2e-tests", "--fast 档跳过前端实跑（不是通过）")
  } else {
    fe = frontendStats()
    if (fe.portal.error) skip("portal-tests", fe.portal.error)
    else {
      compare("portal-tests", "门户单元测试", rd ? rd.portalTests : null,
        { total: fe.portal.total, files: fe.portal.files, failed: fe.portal.failed })
      if (rd && !rd.portalTests) fail("readme-portal-tests", "README AUTO-STATS 块缺少/无法解析「门户单元测试」行")
    }
    if (fe.plugins.error) skip("plugin-tests", fe.plugins.error)
    else {
      compare("plugin-tests", "插件契约测试", rd ? rd.pluginTests : null,
        { total: fe.plugins.total, files: fe.plugins.files, failed: fe.plugins.failed })
      if (rd && !rd.pluginTests) fail("readme-plugin-tests", "README AUTO-STATS 块缺少/无法解析「插件契约测试」行")
    }
    if (fe.e2e.error) skip("e2e-tests", fe.e2e.error)
    else {
      compare("e2e-tests", "门户 E2E", rd ? rd.e2e : null, { total: fe.e2e.total, files: fe.e2e.files })
      if (rd && !rd.e2e) fail("readme-e2e", "README AUTO-STATS 块缺少/无法解析「门户 E2E」行")
    }
  }

  /* 9) 静态数字：离线守卫条数 / CI job 数（README） */
  const guardPath = existsSync(join(ROOT, "scripts/checks/offline-guard.mjs"))
    ? "scripts/checks/offline-guard.mjs" : "scripts/offline-guard.mjs"
  const guardCount = existsSync(join(ROOT, guardPath))
    ? (readFileSync(join(ROOT, guardPath), "utf8").match(/^check\(/gm) || []).length : null
  if (rd) compare("readme-offline-guard", "README 离线化静态守卫", rd.offlineGuard, guardCount, {
    skipReason: "未找到 offline-guard.mjs",
  })

  const ciPath = join(ROOT, ".github/workflows/ci.yml")
  let ciJobs = null
  if (existsSync(ciPath)) {
    const lines = readFileSync(ciPath, "utf8").split(/\r?\n/)
    let inJobs = false
    ciJobs = 0
    for (const line of lines) {
      if (!inJobs) { if (/^jobs:\s*$/.test(line)) inJobs = true; continue }
      if (/^\s{2}[A-Za-z0-9_-]+:\s*$/.test(line)) ciJobs++
      else if (line.trim() && !line.startsWith("  ")) break
    }
  }
  if (rd) compare("readme-ci-jobs", "README CI job 数", rd.ciJobs, ciJobs, {
    skipReason: "未找到 .github/workflows/ci.yml",
  })

  /* 10) README 正文里的结构数字（不在自动块内的人工论断，同样必须与现场相等） */
  const proseChecks = [
    ["readme-plugin-total", "README「GeoLibre 插件（N 个）」", /GeoLibre 插件（(\d+) 个/, plugins.length],
    ["readme-plugin-platform", "README「平台 N 个 geolibre-*」", /平台 (\d+) 个 geolibre-\*/, platform.length],
    ["readme-plugin-business", "README「业务 N 个 emg-*」", /业务 (\d+) 个 emg-\*/, business.length],
    ["readme-image-inject", "README「注入平台 N 个插件」", /注入平台 (\d+) 个插件/, platform.length],
    ["readme-spi-interfaces", "README「N 个 SPI 接口」", /(\d+) 个 SPI 接口/,
      (() => {
        const dir = join(ROOT, "ruoyi/ruoyi-gis-spi/src/main/java/com/ruoyi/gis/spi")
        if (!existsSync(dir)) return null
        return readdirSync(dir, { withFileTypes: true })
          .filter((e) => e.isFile() && /^I[A-Za-z]+Spi\.java$/.test(e.name)).length
      })()],
    ["readme-spi-impls", "README「N 个 SPI 实现」", /(\d+) 个 SPI 实现/,
      (() => {
        const dir = join(ROOT, "ruoyi/ruoyi-gis/src/main/java/com/ruoyi/gis/spi/impl")
        if (!existsSync(dir)) return null
        let n = 0
        for (const f of readdirSync(dir)) {
          if (!f.endsWith(".java")) continue
          if (/^\s*@Service\b/m.test(readFileSync(join(dir, f), "utf8"))) n++
        }
        return n
      })()],
    ["readme-mariadb-tables", "README「MariaDB 表 N 张」", /`gen_\*`，(\d+) 张/, db ? db.mariadb : null],
    ["readme-postgis-tables", "README「GIS 业务表 N 张」", /GIS 业务表（`gis_\*` (\d+) 张/, db ? db.postgis : null],
  ]
  for (const [id, label, re, actual] of proseChecks) {
    const m = re.exec(readmeText)
    compare(id, label, m ? Number(m[1]) : null, actual, {
      skipReason: "无法验证：" + label + "（锚点缺失或依赖不可用）",
    })
  }

  /* 11) 历史缺陷表：声称「N 个缺陷中 M 个已转化为自动化回归测试」 */
  const defectCheck = (() => {
    const manualPath = join(ROOT, "docs", "status-manual-section.md")
    if (!existsSync(manualPath)) return null
    const lines = readFileSync(manualPath, "utf8").split(/\r?\n/)
    const start = lines.findIndex((l) => /^\|\s*#\s*\|\s*类别\s*\|\s*缺陷\s*\|/.test(l.trim()))
    if (start < 0) return null
    const rows = []
    for (let i = start + 1; i < lines.length; i++) {
      const t = lines[i].trim()
      if (!t.startsWith("|")) break
      if (/^\|\s*-{3,}/.test(t)) continue
      const cells = t.slice(1, -1).split("|").map((s) => s.trim())
      if (cells.length < 5) continue
      rows.push({ num: Number(cells[0]), coverage: cells[4] })
    }
    const converted = rows.filter((r) => /✅/.test(r.coverage))
    let currentClass = null
    const missing = []
    for (const r of converted) {
      const explicit = /([A-Za-z0-9_]+Test)#defect\d+_/.exec(r.coverage)
      if (explicit) currentClass = explicit[1]
      const methodRe = new RegExp("defect" + r.num + "_[A-Za-z0-9_]+")
      let found = false
      if (currentClass) {
        const cls = walkCode("ruoyi").find((p) => p.endsWith(currentClass + ".java"))
        if (cls && methodRe.test(readFileSync(cls, "utf8"))) found = true
      }
      if (!found) missing.push(r.num)
    }
    return { total: rows.length, converted: converted.length, missing }
  })()
  if (!defectCheck) {
    skip("defect-conversion", "未找到 docs/status-manual-section.md 的缺陷表")
  } else {
    const docDefectTotal = /下表 (\d+) 个缺陷/.exec(statusText)
    const docDefectConverted = /其中 (\d+) 个已转化为自动化回归测试/.exec(statusText)
    const readmeDefect = /(\d+) 个历史缺陷中 (\d+) 个已转为自动化回归测试/.exec(readmeText)
    compare("defect-total", "历史缺陷数", docDefectTotal ? Number(docDefectTotal[1]) : null, defectCheck.total)
    compare("defect-converted", "已转化为自动化回归测试的缺陷数（状态文档）",
      docDefectConverted ? Number(docDefectConverted[1]) : null, defectCheck.converted)
    compare("readme-defect-total", "README 历史缺陷数",
      readmeDefect ? Number(readmeDefect[1]) : null, defectCheck.total)
    compare("readme-defect-converted", "README 已转化缺陷数",
      readmeDefect ? Number(readmeDefect[2]) : null, defectCheck.converted)
    if (defectCheck.missing.length) {
      fail("defect-methods", "标记为 ✅ 但源码里找不到 defectN_* 测试方法：第 " +
        defectCheck.missing.join("、") + " 条")
    } else {
      pass("defect-methods", defectCheck.converted + " 个 ✅ 缺陷均有对应的 defectN_* 测试方法")
    }
  }

  /* 12) 变异验证：登记条数（--list）与分域实跑结果（target/invariants/mutation-report.<area>.json） */
  const mutationCheck = (() => {
    const areas = ["gis", "emg", "front", "build"]
    const dir = join(ROOT, "target", "invariants")
    const reports = {}
    for (const a of areas) {
      const p = join(dir, "mutation-report." + a + ".json")
      if (!existsSync(p)) continue
      try { reports[a] = JSON.parse(readFileSync(p, "utf8")) } catch { /* ignore */ }
    }
    const listPath = join(ROOT, "scripts/invariants/mutation-runner.mjs")
    if (!existsSync(listPath) || !Object.keys(reports).length) return null
    const r = spawnSync(process.execPath, [listPath, "--list"], { cwd: ROOT, encoding: "utf8", timeout: 60000 })
    const m = /总计\s*(\d+)\s*条（登记表共\s*(\d+)\s*条）/.exec(r.stdout || "")
    if (!m) return null
    return { registry: Number(m[1]), reports }
  })()
  if (!mutationCheck) {
    skip("mutation-registry", "未找到 scripts/invariants/mutation-runner.mjs 或 target/invariants/mutation-report.<area>.json（变异实跑产物），无法校验 —— 不是通过")
  } else {
    const rendered = statusText
    const mReg = /截至 \d{4}-\d{2}-\d{2}：登记 (\d+) 条（gis (\d+) \/ emg (\d+) \/ front (\d+) \/ build (\d+)），实跑 (\d+)\/(\d+) 全部变红/.exec(rendered)
    if (!mReg) {
      fail("mutation-registry", "状态文档缺少「截至 YYYY-MM-DD：登记 N 条（gis a / emg b / front c / build d），实跑 K/M 全部变红」的定稿句（人工节 status-manual-section.md 第五节）")
    } else {
      compare("mutation-registry", "变异登记总数（--list）", Number(mReg[1]), mutationCheck.registry)
      const regByArea = { gis: Number(mReg[2]), emg: Number(mReg[3]), front: Number(mReg[4]), build: Number(mReg[5]) }
      for (const a of Object.keys(regByArea)) {
        const rep = mutationCheck.reports[a]
        if (!rep) {
          fail("mutation-area-" + a, "缺少分域 report target/invariants/mutation-report." + a + ".json —— 该区域尚未实跑，文档写的 " + regByArea[a] + " 条无法验证；先跑 node scripts/invariants/mutation-runner.mjs --area " + a + " --jobs 1")
          continue
        }
        const ok = rep.ok === true && Number(rep.executed) === regByArea[a] && Number(rep.killed) === regByArea[a]
        if (!ok) {
          fail("mutation-area-" + a, "变异实跑未全红：文档写该区域 " + regByArea[a] + " 条全部变红；report 实际 ok=" + rep.ok +
            ", executed=" + rep.executed + ", killed=" + rep.killed + ", registryTotal=" + rep.registryTotal)
        } else {
          pass("mutation-area-" + a, "实跑 " + rep.killed + "/" + regByArea[a] + " 全部变红（ok=true）")
        }
      }
      const sumKilled = Object.values(mutationCheck.reports).reduce((s, x) => s + Number(x.killed || 0), 0)
      compare("mutation-killed", "变异实跑变红总数（分域 report 合计）", Number(mReg[6]), sumKilled)
      compare("mutation-denominator", "变异实跑分母（分域实测合计 vs 文档）", Number(mReg[7]), Object.values(mutationCheck.reports).reduce((s, x) => s + Number(x.executed || 0), 0))
      const m9 = new RegExp("变异登记表截至 \\d{4}-\\d{2}-\\d{2} 共 (\\d+) 条（gis (\\d+) / emg (\\d+) / front (\\d+) / build (\\d+)），实跑 (\\d+)/(\\d+) 全部变红").exec(rendered)
      if (!m9) {
        fail("mutation-conclusion", "状态文档第九节缺少变异定稿句（共 N 条…实跑 K/M 全部变红）")
      } else if (Number(m9[1]) !== mutationCheck.registry) {
        fail("mutation-conclusion", "第九节：文档写登记 " + m9[1] + " 条，--list 实际 " + mutationCheck.registry + " 条")
      } else {
        pass("mutation-conclusion", "第九节登记 " + m9[1] + " 条，实跑 " + m9[6] + "/" + m9[7])
      }
    }
  }

  /* ---------------------------------------------------------------- 汇总 */
  const fails = results.filter((r) => r.kind === "FAIL")
  const skips = results.filter((r) => r.kind === "SKIP")
  const passes = results.filter((r) => r.kind === "PASS")

  console.log("文档漂移守卫（" + (FAST ? "--fast" : "全量") + "）")
  for (const r of results) {
    const mark = { PASS: "绿", FAIL: "红", SKIP: "跳过", INFO: "信息" }[r.kind]
    console.log("  [" + mark + "] " + r.id + "：" + r.detail)
  }
  console.log("")
  console.log("汇总：" + passes.length + " 绿 / " + fails.length + " 红 / " + skips.length + " 跳过")

  if (!passes.length) {
    console.log("全部数字项都无法验证 —— 守卫不能这样「通过」，判失败。")
    process.exit(1)
  }
  if (REQUIRE_ALL && skips.length) {
    console.log("--require-all：存在 " + skips.length + " 项跳过，判失败。")
    process.exit(1)
  }
  if (fails.length) {
    console.log("")
    console.log("文档与实跑不一致。修正文或重新生成：python scripts/gen-status-doc.py")
    process.exit(1)
  }
  console.log("文档数字与现场统计逐项相等。")
}

main()
