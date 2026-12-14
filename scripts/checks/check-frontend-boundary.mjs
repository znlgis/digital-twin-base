#!/usr/bin/env node
/**
 * 前端页面归属检查（V1.2 §7.11 / V1.3 §4.9.4 表 4-14「前端页面越界」）。
 *
 * 规则：业务页（views/emg、components/emg）不得 import 平台页（views/gis、views/map）；
 * 平台页也不得 import 业务页。可复用的是组件与组合式函数（components/map、composables），
 * 被禁的是「页面级」互相引用——页面是路由终点，互相引用会让两侧路由耦合在一起。
 *
 * 为什么不用 ESLint：两个前端工程都没装 ESLint（见开发计划待确认 7），
 * 这里按仓库既有做法写成静态契约脚本，与 offline-guard.mjs / frontend-contract-check.mjs 同风格，
 * 零新依赖、CI 里一行就能跑。
 *
 * 退出码：0 通过；1 越界；2 脚本自身错误。
 */
import { readdirSync, readFileSync, existsSync } from 'node:fs'
import { join, relative } from 'node:path'

const ROOT = process.cwd()

/** 需要检查的前端工程根（各自独立构建） */
const APPS = ['ruoyi-ui/src', 'portal/src']

/** 业务目录 → 禁止其引用的平台页面目录 */
const FORBIDDEN = [
  { from: /views[\\/]emg/, deny: [/views[\\/]gis/, /views[\\/]map/], label: "业务页不得引用平台页" },
  { from: /views[\\/]gis/, deny: [/views[\\/]emg/], label: "平台页不得引用业务页" },
  { from: /views[\\/]map/, deny: [/views[\\/]emg/], label: "平台页不得引用业务页" },
  { from: /components[\\/]emg/, deny: [/views[\\/]gis/, /views[\\/]emg/], label: "业务组件不得引用页面" },
]

/**
 * 递归收集源码文件。
 * @param {string} dir 目录
 * @returns {string[]} 文件路径
 */
function sourceFiles(dir) {
  if (!existsSync(dir)) return []
  const out = []
  for (const entry of readdirSync(dir, { withFileTypes: true })) {
    if (entry.name === "node_modules" || entry.name === "dist") continue
    const full = join(dir, entry.name)
    if (entry.isDirectory()) {
      out.push(...sourceFiles(full))
    } else if (/\.(vue|js|ts|jsx|tsx)$/.test(entry.name)) {
      out.push(full)
    }
  }
  return out
}

/** 匹配 import ... from 与 import() 的路径字面量（单双引号与反引号都支持） */
const IMPORT_RE = /(?:from|import|require)\s*\(?\s*['"`]([^'"`]+)['"`]/g

/**
 * 提取导入路径。
 * @param {string} text 源码
 * @returns {string[]} 导入路径
 */
function importPaths(text) {
  const out = []
  for (const m of text.matchAll(IMPORT_RE)) out.push(m[1])
  return out
}

const violations = []
let scanned = 0

for (const app of APPS) {
  const base = join(ROOT, app)
  for (const file of sourceFiles(base)) {
    const rel = relative(ROOT, file).replace(/\\/g, "/")
    const text = readFileSync(file, "utf8")
    scanned++
    for (const rule of FORBIDDEN) {
      if (!rule.from.test(rel)) continue
      for (const p of importPaths(text)) {
        if (rule.deny.some((d) => d.test(p))) {
          violations.push({ file: rel, target: p, label: rule.label })
        }
      }
    }
  }
}

if (scanned === 0) {
  console.error("[check-frontend-boundary] 未扫描到任何前端源码，检查应用路径是否写错")
  process.exit(2)
}

if (violations.length > 0) {
  console.error("[check-frontend-boundary] 前端页面归属越界：")
  for (const v of violations) {
    console.error(`  ${v.label}：${v.file} -> ${v.target}`)
  }
  console.error("\n业务页与平台页不得互相 import；需要复用时改调 components/map 下的组件或 composables（V1.2 §7.11.2）。")
  process.exit(1)
}

console.log(`[check-frontend-boundary] 通过：扫描 ${scanned} 个前端文件，零越界`)
