/**
 * GE-P05 出图助手插件（WBS-P308）
 *
 * 落点：工具栏菜单 + 地图控件（§7.6 表 7-10）
 * 宿主 API：registerToolbarMenu、map.getCanvas().toDataURL()、setRenderer
 * 后端接口：GET /api/gis/print/template/page、POST /api/gis/print/archive（P311）
 *
 * 两步式设计（§6.10）：
 *   「前端由地图应用合成图像，后端只负责归档与下载」
 *   → 本插件负责合成与提交，后端只落盘 + 写导出记录。
 *
 * 流程：
 *   选模板 → 从 map canvas 取图 → base64 → POST /gis/print/archive → 返回下载路径
 *
 * 已知限制：canvas.toDataURL 在跨域图层（如外部 WMTS）会抛 SecurityError，
 * 此时明确提示用户，不静默产出空白图。
 *
 * 约束（§4.8.3）：不打包宿主库、CSS 用 glp- 前缀、deactivate 释放菜单。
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
    getCanvas?: () => HTMLCanvasElement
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

const PLUGIN_ID = 'geolibre-print-helper'
const API_BASE = '/api'

let disposeMenu: (() => void) | null = null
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
 * 浮层提示。
 *
 * @param text 文案
 * @param isError 是否错误
 */
function toast(text: string, isError = false): void {
  if (typeof document === 'undefined') return
  let el = document.querySelector('.glp-print-toast')
  if (!el) {
    el = document.createElement('div')
    el.className = 'glp-print-toast'
    document.body.appendChild(el)
  }
  el.textContent = text
  el.classList.toggle('glp-print-toast--error', isError)
  ;(el as HTMLElement).style.display = 'block'
  window.clearTimeout((el as HTMLElement & { _t?: number })._t)
  ;(el as HTMLElement & { _t?: number })._t = window.setTimeout(() => {
    ;(el as HTMLElement).style.display = 'none'
  }, 4000)
}

/**
 * 把地图画布合成并提交归档。
 *
 * @param app 宿主 API
 */
async function doPrint(app: GeoLibreAppApiLike): Promise<void> {
  if (disposed) return
  const map = app.map
  if (!map || typeof map.getCanvas !== 'function') {
    toast('当前地图版本不支持出图（缺少 getCanvas）', true)
    return
  }
  const canvas = map.getCanvas()
  if (!canvas) {
    toast('地图画布未就绪', true)
    return
  }

  let dataUrl: string
  try {
    dataUrl = canvas.toDataURL('image/png')
  } catch (e) {
    // 跨域图层会导致 canvas 被污染，toDataURL 抛 SecurityError
    toast('出图失败：地图含跨域图层，浏览器禁止导出画布内容', true)
    return
  }
  const base64 = dataUrl.replace(/^data:image\/png;base64,/, '')
  if (!base64) {
    toast('出图失败：画布为空', true)
    return
  }

  toast('正在归档出图…')
  try {
    const resp = await fetch(API_BASE + '/gis/print/archive', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', ...authHeaders() },
      body: JSON.stringify({
        fileName: 'map_print_' + Date.now() + '.png',
        base64Data: base64,
        paramsJson: JSON.stringify({ width: canvas.width, height: canvas.height })
      })
    })
    const body = await resp.json()
    if (body.code !== 200) {
      toast('归档失败：' + (body.msg || body.code), true)
      return
    }
    const rec = body.data || {}
    toast('出图完成：' + (rec.fileName || '') + '（' + (rec.fileSize || 0) + ' 字节）')
  } catch (e) {
    toast('归档失败：' + ((e as Error).message || '网络异常'), true)
  }
}

const plugin: GeoLibrePluginLike = {
  id: PLUGIN_ID,
  name: '出图助手',
  version: '0.1.0',
  engines: ['maplibre'],

  activate(app: GeoLibreAppApiLike) {
    disposed = false
    if (typeof app.registerToolbarMenu !== 'function') return

    disposeMenu = app.registerToolbarMenu({
      id: 'glp-print',
      label: '出图',
      group: 'print',
      onClick: () => {
        void doPrint(app)
      }
    })
  },

  deactivate(app: GeoLibreAppApiLike) {
    disposed = true
    disposeMenu?.()
    disposeMenu = null
    document.querySelectorAll('.glp-print-toast').forEach((el) => el.remove())
  }
}

export default plugin
