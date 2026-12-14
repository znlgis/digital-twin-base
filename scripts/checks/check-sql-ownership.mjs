#!/usr/bin/env node
/**
 * 迁移脚本归属检查（V1.2 §12.11 用例 P12-34）。
 *
 * 规则：sql/gis 只能建 gis_ / lyr_ / v_gis_ 对象；sql/emg 只能建 emg_ 对象。
 * 理由：归属在目录上可见是分层拆分验收项 AC-30 的一部分；靠目录名识别归属，
 * 一旦业务表混进平台目录，schema 隔离就被悄悄绕过了。
 *
 * 兼容现状：仓库目前是 sql/V1_*.sql 平铺（迁移未物理拆分，见开发计划「目录迁移」决策）。
 * 平铺脚本按平台脚本处理——它们只建 gis_ 表。sql/emg/ 一旦出现即按业务规则校验。
 *
 * 退出码：0 通过；1 越界；2 脚本自身错误（如目录都读不到）。
 */
import { readdirSync, readFileSync, existsSync } from 'node:fs'
import { join } from 'node:path'

const ROOT = process.cwd()
const SQL_DIR = join(ROOT, 'sql')

/** 平台允许的对象前缀 */
const PLATFORM_PREFIXES = ['gis_', 'lyr_', 'v_gis_']
/** 业务允许的对象前缀 */
const BUSINESS_PREFIXES = ['emg_', 'v_emg_']

/**
 * 建表 / 建视图 / 建序列语句提取（只关心对象名的归属前缀）。
 *
 * 刻意不收 index：索引名（idx_*）是全库命名空间，平台建 `idx_layer_status` 是正常的，
 * 把它当作归属判定会产出一堆假阳性——第一版就是这么误报 33 条的。
 * 归属只看「数据对象」：表、视图、物化视图、序列。
 */
const DDL_RE =
  /\bcreate\s+(?:table|view|materialized\s+view|sequence)\s+(?:if\s+not\s+exists\s+)?([a-zA-Z_][\w.]*)/gi

/**
 * 收集目录下的 sql 文件。
 * @param {string} dir 目录
 * @returns {string[]} 绝对路径列表
 */
function sqlFiles(dir) {
  if (!existsSync(dir)) return []
  return readdirSync(dir, { withFileTypes: true })
    .filter((e) => e.isFile() && e.name.toLowerCase().endsWith(".sql"))
    .map((e) => join(dir, e.name))
    .sort()
}

/**
 * 判断对象名是否属于某归属。
 * @param {string} name 对象名（可能带 schema 前缀）
 * @param {string[]} prefixes 允许的前缀
 * @returns {boolean} 是否命中
 */
function belongsTo(name, prefixes) {
  const bare = name.includes('.') ? name.split('.').pop() : name
  const lower = bare.toLowerCase()
  return prefixes.some((p) => lower.startsWith(p))
}

/**
 * 扫描一批文件，返回越界记录。
 * @param {string[]} files 文件列表
 * @param {string[]} allowed 允许前缀
 * @param {string} label 归属标签
 * @returns {{file: string, object: string, label: string}[]} 越界列表
 */
function scan(files, allowed, label) {
  const violations = []
  for (const file of files) {
    const text = readFileSync(file, 'utf8')
    for (const m of text.matchAll(DDL_RE)) {
      const obj = m[1]
      if (obj.toLowerCase() === 'on') continue;
      if (!belongsTo(obj, allowed)) {
        violations.push({ file: file.replace(ROOT, '.').replace(/\\/g, '/'), object: obj, label })
      }
    }
  }
  return violations
}

const platformFiles = [
  ...sqlFiles(SQL_DIR).filter((f) => /[\\/]V\d+_\d+__/.test(f)),
  ...sqlFiles(join(SQL_DIR, 'gis'))
]
const businessFiles = sqlFiles(join(SQL_DIR, 'emg'))

if (platformFiles.length === 0) {
  console.error('[check-sql-ownership] 未找到平台迁移脚本，检查路径是否写错')
  process.exit(2)
}

const violations = [
  ...scan(platformFiles, PLATFORM_PREFIXES, '平台(sql/gis)'),
  ...scan(businessFiles, BUSINESS_PREFIXES, '业务(sql/emg)')
]

if (violations.length > 0) {
  console.error('[check-sql-ownership] 迁移脚本归属越界：')
  for (const v of violations) {
    console.error(`  ${v.label} 目录出现非本归属对象 ${v.object}  ← ${v.file}`)
  }
  console.error('\n平台目录只允许 gis_ / lyr_ / v_gis_，业务目录只允许 emg_ / v_emg_（V1.2 §5.11.1）。')
  process.exit(1)
}

console.log(
  `[check-sql-ownership] 通过：平台脚本 ${platformFiles.length} 个、业务脚本 ${businessFiles.length} 个，零越界`
)