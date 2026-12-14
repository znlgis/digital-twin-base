#!/usr/bin/env node
/**
 * 实时授权审计（对已部署实例发真实 HTTP 请求）。
 *
 * 分工：EndpointAuthorizationMatrixTest 证明注解+方法级安全语义（不连库、进 CI）；
 * 本脚本证明真实部署的授权行为（需要后端+数据库，上线前/权限变更后审计，不进 CI）。
 *
 * 判定口径：
 *   1. 期望拒绝 = 有 @PreAuthorize 且权限串不在「地图用户」白名单里；POST 不等于写。
 *   2. /open/v1/** 是 HMAC 面、无用户 JWT，单独跳过。
 *   3. Spring MVC 先参数绑定后进方法代理：缺参数时无权身份也看到 400/500/1004，
 *      记为「参数先于鉴权」并在输出里给管理员对照，不计违规。
 *   4. 业务级 403（code 3004）是数据归属拒绝，不算鉴权违规。
 *
 * 退出码：0 = 无硬违规；1 = 硬违规。
 */
import { readFileSync, readdirSync } from 'node:fs'
import { join } from 'node:path'

const args = process.argv.slice(2)
const opt = (name, fallback) => {
  const i = args.indexOf('--' + name)
  return i >= 0 && args[i + 1] ? args[i + 1] : fallback
}

const BASE = opt('base', 'http://127.0.0.1:8080').replace(/\/+$/, '')
const ADMIN_USER = opt('admin-user', 'admin')
const ADMIN_PASS = opt('admin-pass', 'admin123')
const VIEWER_USER = opt('viewer-user', '')
const VIEWER_PASS = opt('viewer-pass', '')
const MANIFEST = opt('manifest', '')
const SQL_FILES = opt('sql', 'sql/V1_7__portal_role.sql,sql/V1_8__portal_menu_buttons.sql')
  .split(',')
  .map((s) => s.trim())

/** 从迁移脚本解析地图用户白名单（只读授权语句里的串，别看注释） */
function readViewerPerms() {
  const perms = new Set()
  for (const file of SQL_FILES) {
    let sql
    try {
      sql = readFileSync(file, 'utf8')
    } catch (e) {
      continue
    }
    const start = sql.indexOf('SET @portal_perms')
    if (start < 0) continue
    const end = sql.indexOf(';', start)
    const block = sql.slice(start, end < 0 ? sql.length : end)
    for (const quoted of block.matchAll(/'([^']*)'/g)) {
      for (const piece of quoted[1].split(',')) {
        const perm = piece.trim()
        if (/^gis:[a-zA-Z0-9:_]+$/.test(perm)) perms.add(perm)
      }
    }
  }
  return perms
}

/** 登录并取 token */
async function login(username, password) {
  const res = await fetch(BASE + '/login', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username, password })
  })
  const body = await res.json().catch(() => ({}))
  if (!body.token) throw new Error('登录失败：' + username + ' -> ' + JSON.stringify(body).slice(0, 200))
  return body.token
}

/** 扫描控制器源码（没有 manifest 时的兜底）；注解在映射注解之前，需向上收集 */
function scanControllers(dir) {
  const endpoints = []
  for (const name of readdirSync(dir)) {
    if (!name.endsWith('Controller.java')) continue
    const text = readFileSync(join(dir, name), 'utf8')
    const classMapping = /@RequestMapping\("([^"]+)"\)/.exec(text)
    const basePath = classMapping ? classMapping[1] : ''
    const handlerRe = /public\s+[\w<>,\s\[\]]+\s+(\w+)\s*\(/g
    let m
    while ((m = handlerRe.exec(text)) !== null) {
      const before = text.slice(0, m.index).split('\n')
      const block = []
      for (let i = before.length - 1; i >= 0; i--) {
        const line = before[i].trim()
        if (line === '') {
          if (block.length) break
          continue
        }
        if (line.endsWith(';') || line === '}' || line === '{') break
        block.unshift(before[i])
      }
      const joined = block.join('\n')
      const mapping = /@(Get|Post|Put|Delete|Patch)Mapping(?:\((?:value\s*=\s*)?"([^"]*)"\))?/.exec(joined)
      if (!mapping) continue
      const perm = /@ss\.hasPermi\('([^']+)'\)/.exec(joined)
      endpoints.push({
        method: mapping[1].toUpperCase(),
        path: (basePath + (mapping[2] || '')).replace(/\/+/g, '/'),
        perm: perm ? perm[1] : null,
        write: mapping[1].toUpperCase() !== 'GET',
        handler: name.replace(/\.java$/, '') + '#' + m[1]
      })
    }
  }
  return endpoints.sort((a, b) => a.handler.localeCompare(b.handler))
}

/** 请求一次端点 */
async function probe(ep, token) {
  const url = BASE + ep.path.replace(/\{[^}]+\}/g, '1')
  const headers = { 'Content-Type': 'application/json' }
  if (token) headers.Authorization = 'Bearer ' + token
  const init = { method: ep.method, headers }
  if (ep.method !== 'GET') init.body = '{}'
  const res = await fetch(url, init)
  let code = 0
  let msg = ''
  try {
    const body = await res.json()
    code = body.code || 0
    msg = body.msg || ''
  } catch (e) {
    // 非 JSON 响应
  }
  return { status: res.status, code, msg }
}

const isDenied = (r) => r.status === 403 || r.code === 403 || r.status === 401 || r.code === 401
const isAuthDeny = (r) => (r.code === 403 || r.status === 403) && /没有权限/.test(r.msg || '')
const isBusinessDeny = (r) => r.code === 3004 || ((r.code === 403 || r.status === 403) && !/没有权限/.test(r.msg || ''))
const isParamFirst = (r) => [1001, 1004, 500].includes(r.code) || r.status === 400

async function main() {
  const viewerPerms = readViewerPerms()
  const endpoints = MANIFEST
    ? JSON.parse(readFileSync(MANIFEST, 'utf8'))
    : scanControllers('ruoyi/ruoyi-gis/src/main/java/com/ruoyi/gis/controller')

  const open = endpoints.filter((e) => e.handler.startsWith('OpenApiController'))
  const rest = endpoints.filter((e) => !e.handler.startsWith('OpenApiController'))
  const withPerm = rest.filter((e) => e.perm)
  const withoutPerm = rest.filter((e) => !e.perm)

  console.log('端点清单：' + endpoints.length + '（开放面 ' + open.length + ' / 受保护 ' + withPerm.length + ' / 无标注 ' + withoutPerm.length + '）')
  console.log('地图用户白名单：' + viewerPerms.size + ' 条')

  const adminToken = await login(ADMIN_USER, ADMIN_PASS)
  const viewerToken = VIEWER_USER ? await login(VIEWER_USER, VIEWER_PASS) : ''

  const violations = []
  const paramFirst = []
  const allowed = []
  const deniedOk = []
  const businessDenied = []

  for (const ep of withoutPerm) {
    const anon = await probe(ep, null)
    if (isDenied(anon)) violations.push(ep.handler + ' 无权限声明的端点匿名被拒：' + JSON.stringify(anon))
  }

  for (const ep of withPerm) {
    const anon = await probe(ep, null)
    if (!isDenied(anon)) violations.push(ep.handler + ' 匿名未被拦截：' + JSON.stringify(anon))
    if (!viewerToken) continue
    const viewer = await probe(ep, viewerToken)
    const expectedDeny = !viewerPerms.has(ep.perm)
    if (!expectedDeny) {
      if (isAuthDeny(viewer)) violations.push(ep.handler + ' 白名单命中却被鉴权拒绝（' + ep.perm + '）：' + JSON.stringify(viewer))
      else if (isBusinessDeny(viewer)) businessDenied.push(ep.handler + '（' + viewer.msg + '）')
      else allowed.push(ep.handler)
      continue
    }
    if (isAuthDeny(viewer) || isDenied(viewer)) deniedOk.push(ep.handler)
    else if (isParamFirst(viewer)) {
      const admin = await probe(ep, adminToken)
      paramFirst.push(ep.handler + ' | 管理员 ' + JSON.stringify(admin) + ' | 地图用户 ' + JSON.stringify(viewer))
    } else {
      violations.push(ep.handler + ' 无权身份拿到业务响应：' + JSON.stringify(viewer))
    }
  }

  console.log('')
  console.log('无权限声明（应匿名可访问）：' + withoutPerm.length)
  console.log('期望拒绝且已拦截：' + deniedOk.length)
  console.log('白名单命中且执行：' + allowed.length)
  console.log('白名单命中但业务拒绝：' + businessDenied.length)
  console.log('参数先于鉴权（需人工复核）：' + paramFirst.length)
  for (const p of paramFirst) console.log('  ~ ' + p)
  console.log('硬违规：' + violations.length)
  for (const v of violations) console.error('  - ' + v)
  if (violations.length) process.exit(1)
}

main().catch((e) => {
  console.error('审计失败：' + e.message)
  process.exit(1)
})
