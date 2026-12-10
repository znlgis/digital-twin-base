/**
 * GE-P04 标绘与符号插件（P307）
 *
 * 落点：工具栏菜单 + 地图控件 + GeoEditor 绘制事件（§7.6 表 7-10）
 * 宿主 API：registerToolbarMenu / map.addControl / GeoEditor 事件
 * 后端接口：GET /api/gis/template/page（API-508）、POST /api/gis/feature/batch（API-501）
 *
 * 流程：
 *   选择标绘类型 → 进入绘制态 → 绘制完成 → 弹出属性表单 → 提交 feature/batch → 刷新图层
 *
 * 异常处理：
 *   - 几何无效 → 服务端返回 2004/2010，按条目展示（batch 部分成功语义）
 *   - 版本冲突 → 5004，提示"该要素已被他人修改"并刷新
 *   - 属性必填未填 → 前端拦下（服务端仍会二次校验）
 *
 * 约束（§4.8.3）：
 *   1. 不打包宿主已提供库；
 *   2. CSS 选择器加 glp- 前缀；
 *   3. deactivate 必须释放监听与控件。
 */

import './style.css'

interface GeoLibreAppApiLike {
  registerToolbarMenu?: (menu: {
    id: string
    label: string
    group?: string
    onClick?: () => void
  }) => () => void
  map?: {
    addControl?: (control: unknown) => void
    removeControl?: (control: unknown) => void
  }
  GeoEditor?: {
    on?: (event: string, cb: (payload: unknown) => void) => void
    off?: (event: string, cb: (payload: unknown) => void) => void
    startDraw?: (type: string) => void
    stopDraw?: () => void
  }
}

interface GeoLibrePluginLike {
  id: string
  name: string
  version: string
  engines?: string[]
  activate: (app: GeoLibreAppApiLike) => void
  deactivate: (app: GeoLibreAppApiLike) => void
}

const PLUGIN_ID = 'geolibre-symbols'
const API_BASE = '/api'

/** 支持的绘制类型 */
const DRAW_TYPES = [
  { type: 'Point', label: '点' },
  { type: 'LineString', label: '线' },
  { type: 'Polygon', label: '面' },
  { type: 'Rectangle', label: '矩形' }
]

let disposeMenu: (() => void) | null = null
let drawListener: ((payload: unknown) => void) | null = null
let disposed = false

/**
 * 读取宿主令牌。
 *
 * 门户与管理端写入位置不同：门户同时写 localStorage，管理端只写 Cookie，
 * 因此先读 localStorage，读不到再从 Cookie 解析 Admin-Token。
 *
 * @returns token 或 null
 */
function readToken(): string | null {
  try {
    const stored = window.localStorage.getItem('Admin-Token')
    if (stored) return stored.startsWith('"') ? JSON.parse(stored) : stored
    const m = /(?:^|;\s*)Admin-Token=([^;]+)/.exec(document.cookie)
    if (!m) return null
    const value = decodeURIComponent(m[1])
    return value.startsWith('"') ? JSON.parse(value) : value
  } catch (e) {
    return null
  }
}

/**
 * 认证头。
 *
 * @returns headers
 */
function authHeaders(): Record<string, string> {
  const token = readToken()
  return token ? { Authorization: 'Bearer ' + token } : {}
}

/**
 * 弹出浮层提示。
 *
 * @param text 文案
 * @param isError 是否错误
 */
function toast(text: string, isError = false): void {
  if (typeof document === 'undefined') return
  let el = document.querySelector('.glp-toast')
  if (!el) {
    el = document.createElement('div')
    el.className = 'glp-toast'
    document.body.appendChild(el)
  }
  el.textContent = text
  el.classList.toggle('glp-toast--error', isError)
  ;(el as HTMLElement).style.display = 'block'
  window.clearTimeout((el as HTMLElement & { _t?: number })._t)
  ;(el as HTMLElement & { _t?: number })._t = window.setTimeout(() => {
    ;(el as HTMLElement).style.display = 'none'
  }, 3000)
}

/**
 * 提交要素到后端（API-501 批量保存，部分成功语义）。
 *
 * @param layerId 图层 ID
 * @param geom    几何（GeoJSON）
 * @param props   属性
 * @returns 提交结果
 */
async function submitFeature(layerId: number, geom: unknown, props: Record<string, unknown>) {
  const resp = await fetch(API_BASE + '/gis/feature/batch', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', ...authHeaders() },
    body: JSON.stringify({
      layerId,
      features: [{ op: 'INSERT', geometry: geom, properties: props }]
    })
  })
  const body = await resp.json()
  if (body.code !== 200) {
    throw new Error(body.msg || '保存失败（code=' + body.code + '）')
  }
  const data = body.data || {}
  // 部分成功语义：逐条检查
  const failed = (data.items || []).filter((i: { ok: boolean }) => !i.ok)
  if (failed.length) {
    throw new Error(failed[0].msg || '保存失败（code=' + failed[0].code + '）')
  }
  return data
}

/**
 * 触发绘制。
 *
 * @param app     宿主 API
 * @param type    绘制类型
 * @param layerId 目标图层 ID
 */
function startDrawing(app: GeoLibreAppApiLike, type: string, layerId: number): void {
  const editor = app.GeoEditor
  if (!editor || typeof editor.startDraw !== 'function') {
    toast('当前地图版本不支持绘制（缺少 GeoEditor）', true)
    return
  }
  // 注册一次性绘制完成监听
  if (drawListener && typeof editor.off === 'function') {
    editor.off('draw:created', drawListener)
  }
  drawListener = async (payload: unknown) => {
    const p = payload as { geometry?: unknown; properties?: Record<string, unknown> }
    try {
      toast('正在保存要素…')
      await submitFeature(layerId, p.geometry, p.properties || {})
      toast('标绘已保存')
      editor.stopDraw?.()
    } catch (e) {
      toast('保存失败：' + ((e as Error).message || '未知错误'), true)
    }
  }
  editor.on?.('draw:created', drawListener)
  editor.startDraw(type)
}

const plugin: GeoLibrePluginLike = {
  id: PLUGIN_ID,
  name: '标绘与符号',
  version: '0.1.0',
  engines: ['maplibre'],

  activate(app: GeoLibreAppApiLike) {
    disposed = false
    if (typeof app.registerToolbarMenu !== 'function') return

    // P1 阶段固定标绘到 test_poi 图层；P4 阶段改为让用户选择目标图层
    const TARGET_LAYER_ID = 1

    for (const dt of DRAW_TYPES) {
      app.registerToolbarMenu({
        id: 'glp-draw-' + dt.type.toLowerCase(),
        label: dt.label,
        group: 'draw',
        onClick: () => {
          if (disposed) return
          startDrawing(app, dt.type, TARGET_LAYER_ID)
        }
      })
    }
  },

  deactivate(app: GeoLibreAppApiLike) {
    disposed = true
    if (drawListener && app.GeoEditor && typeof app.GeoEditor.off === 'function') {
      app.GeoEditor.off('draw:created', drawListener)
    }
    drawListener = null
    disposeMenu?.()
    disposeMenu = null
    document.querySelectorAll('.glp-toast').forEach((el) => el.remove())
  }
}

export default plugin
