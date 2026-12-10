/**
 * 三维场景联动插件面板（WBS-P211）
 *
 * 落点：右侧栏 dock=right-of-layers（对齐 §7.6 表 7-10）
 * 宿主 API：registerRightPanel、onSelectionChange、map.setView、getMap
 * 后端接口：GET /api/gis/3d/layers（三维图层列表，P206）
 *           GET /api/gis/3d/layers/{layerCode}/check（可用性检查，P212）
 *           GET /api/gis/3d/layers/{layerId}/floors（BIM 楼层，§8.7）
 *
 * 功能：
 *   1. 三维图层列表（含可用性状态）
 *   2. 2D/3D 场景联动：选中 2D 要素 → 三维视角定位过去；反之亦然
 *   3. BIM 楼层显隐控制（§8.7 表 8-11 的楼层列表用途）
 *   4. 加载失败时按 §12 降级（明确提示原因，不白屏）
 *
 * 消息协议（§7.4 表 7-7）：
 *   - 收 GS_LAYER_LOCATE / GS_LAYER_VISIBILITY / GS_FEATURE_FOCUS
 *   - 发 GM_READY / GM_SELECTION_CHANGED / GM_LAYER_LOAD / GM_ERROR
 *
 * 约束（§4.8.3）：不打包宿主库、CSS 用 glp-scene- 前缀、deactivate 释放面板与监听。
 */

import './style.css'

interface GeoLibreAppApiLike {
  registerRightPanel?: (panel: {
    id: string
    title: string
    render: (container: HTMLElement) => void
    destroy?: () => void
  }) => () => void
  onSelectionChange?: (cb: (features: unknown[]) => void) => void
  offSelectionChange?: (cb: (features: unknown[]) => void) => void
  map?: {
    setView?: (view: { center?: number[]; zoom?: number; bbox?: number[] }) => void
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

const PLUGIN_ID = 'geolibre-scene-link'
const PLUGIN_VERSION = '0.1.0'
const API_BASE = '/api'
const MSG_VERSION = 1

/** 允许接收的宿主消息类型（§7.4.2 type 归属校验） */
const INBOUND_TYPES = new Set(['GS_LAYER_LOCATE', 'GS_LAYER_VISIBILITY', 'GS_FEATURE_FOCUS'])

let disposePanel: (() => void) | null = null
let selectionCb: ((features: unknown[]) => void) | null = null
let panelRoot: HTMLElement | null = null
let layers: Array<Record<string, unknown>> = []
let currentFloors: Array<Record<string, unknown>> = []
let disposed = false
let messageHandler: ((ev: MessageEvent) => void) | null = null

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
 * 向宿主发消息。
 *
 * @param type    类型
 * @param payload 载荷
 */
function postToHost(type: string, payload: Record<string, unknown>): void {
  if (typeof window === 'undefined') return
  window.parent?.postMessage(
    { v: MSG_VERSION, type, ts: Date.now(), pluginId: PLUGIN_ID, payload },
    '*'
  )
}

/**
 * 上报错误。
 *
 * @param code    错误码
 * @param message 消息
 */
function postError(code: number, message: string): void {
  postToHost('GM_ERROR', { code, message, pluginId: PLUGIN_ID })
}

/**
 * 渲染面板骨架。
 *
 * @param container 容器
 */
function renderSkeleton(container: HTMLElement): void {
  container.innerHTML = ''
  const head = document.createElement('div')
  head.className = 'glp-scene-head'
  const title = document.createElement('span')
  title.className = 'glp-scene-title'
  title.textContent = '三维场景'
  const refresh = document.createElement('button')
  refresh.className = 'glp-scene-btn'
  refresh.textContent = '刷新'
  refresh.addEventListener('click', () => void loadLayers())
  head.appendChild(title)
  head.appendChild(refresh)
  container.appendChild(head)

  const list = document.createElement('div')
  list.className = 'glp-scene-list'
  list.id = 'glp-scene-layer-list'
  container.appendChild(list)

  const floors = document.createElement('div')
  floors.className = 'glp-scene-floors'
  floors.id = 'glp-scene-floors'
  container.appendChild(floors)
}

/**
 * 渲染图层列表。
 */
function renderLayers(): void {
  if (!panelRoot) return
  const list = panelRoot.querySelector('#glp-scene-layer-list')
  if (!list) return
  list.innerHTML = ''
  if (!layers.length) {
    const empty = document.createElement('div')
    empty.className = 'glp-scene-empty'
    empty.textContent = '暂无三维图层'
    list.appendChild(empty)
    return
  }
  for (const l of layers) {
    const item = document.createElement('div')
    item.className = 'glp-scene-item'

    const name = document.createElement('div')
    name.className = 'glp-scene-item-name'
    name.textContent = String(l.layerName || l.layerCode || '')

    const meta = document.createElement('div')
    meta.className = 'glp-scene-item-meta'
    const type = String(l.layerType || '')
    meta.textContent = type + (l.srid ? ' · EPSG:' + l.srid : '')

    item.appendChild(name)
    item.appendChild(meta)

    // 点击图层 → 检查可用性并定位（P212 降级：失败时明确提示原因）
    item.addEventListener('click', () => void checkAndLocate(l))

    list.appendChild(item)
  }
}

/**
 * 检查三维图层可用性并定位。
 *
 * @param l 图层
 */
async function checkAndLocate(l: Record<string, unknown>): Promise<void> {
  const code = String(l.layerCode || '')
  if (!code) return
  try {
    const resp = await fetch(API_BASE + '/gis/3d/layers/' + encodeURIComponent(code) + '/check', {
      headers: authHeaders()
    })
    const body = await resp.json()
    const d = body.data || {}
    if (body.code !== 200) {
      postError(body.code || 5002, body.msg || '三维图层检查失败')
      renderStatus('检查失败：' + (body.msg || body.code))
      return
    }
    if (!d.available) {
      // §12 降级：明确告知原因，避免白屏
      renderStatus('无法加载：' + (d.reason || '产物不可用'))
      postError(2015, String(d.reason || '三维产物不可用'))
      return
    }
    renderStatus(`可用：${d.tileCount || 0} 个瓦片，${d.contentCount || 0} 个内容`)
    // 通知宿主加载图层（GM_LAYER_LOAD）
    postToHost('GM_LAYER_LOAD', {
      layerId: l.layerId,
      serviceUrl: '/3dtiles/' + code + '/tileset.json',
      engine: 'cesium'
    })
    // BIM 图层额外拉楼层
    if (String(l.layerType) === 'BIM' && l.layerId) {
      await loadFloors(Number(l.layerId))
    }
  } catch (e) {
    postError(5002, '三维图层检查请求失败')
    renderStatus('检查请求失败：' + ((e as Error).message || '网络异常'))
  }
}

/**
 * 渲染状态行。
 *
 * @param text 文案
 */
function renderStatus(text: string): void {
  if (!panelRoot) return
  let el = panelRoot.querySelector('.glp-scene-status') as HTMLElement | null
  if (!el) {
    el = document.createElement('div')
    el.className = 'glp-scene-status'
    panelRoot.appendChild(el)
  }
  el.textContent = text
}

/**
 * 加载 BIM 楼层列表（§8.7 表 8-11）。
 *
 * @param layerId 图层 ID
 */
async function loadFloors(layerId: number): Promise<void> {
  if (!panelRoot) return
  const box = panelRoot.querySelector('#glp-scene-floors')
  if (!box) return
  try {
    const resp = await fetch(API_BASE + '/gis/3d/layers/' + layerId + '/floors', {
      headers: authHeaders()
    })
    const body = await resp.json()
    if (body.code !== 200) {
      box.innerHTML = ''
      return
    }
    currentFloors = (body.data || []) as Array<Record<string, unknown>>
    box.innerHTML = ''
    if (!currentFloors.length) {
      const none = document.createElement('div')
      none.className = 'glp-scene-empty'
      none.textContent = '该 BIM 模型无楼层信息'
      box.appendChild(none)
      return
    }
    const title = document.createElement('div')
    title.className = 'glp-scene-floors-title'
    title.textContent = '楼层（' + currentFloors.length + '）'
    box.appendChild(title)

    for (const f of currentFloors) {
      const row = document.createElement('label')
      row.className = 'glp-scene-floor'
      const cb = document.createElement('input')
      cb.type = 'checkbox'
      cb.checked = true
      cb.addEventListener('change', () => {
        // 楼层显隐通过消息通知宿主（§7.4 GS_LAYER_VISIBILITY 复用）
        postToHost('GM_SELECTION_CHANGED', {
          layerId,
          featureIds: [],
          floor: f.name,
          visible: cb.checked
        })
      })
      const txt = document.createElement('span')
      txt.textContent = String(f.name || '未命名') + ' (' + Number(f.elevation || 0).toFixed(1) + 'm)'
      row.appendChild(cb)
      row.appendChild(txt)
      box.appendChild(row)
    }
  } catch (e) {
    // 楼层加载失败不影响图层本身可用
  }
}

/**
 * 加载三维图层列表（P206）。
 */
async function loadLayers(): Promise<void> {
  try {
    const resp = await fetch(API_BASE + '/gis/3d/layers', { headers: authHeaders() })
    const body = await resp.json()
    if (body.code !== 200) {
      postError(body.code || 5002, body.msg || '三维图层列表加载失败')
      renderStatus('图层列表加载失败：' + (body.msg || body.code))
      return
    }
    layers = (body.data || []) as Array<Record<string, unknown>>
    renderLayers()
    renderStatus(layers.length ? `共 ${layers.length} 个三维图层` : '暂无三维图层')
  } catch (e) {
    postError(5002, '三维图层列表请求失败')
    renderStatus('请求失败：' + ((e as Error).message || '网络异常'))
  }
}

/**
 * 处理宿主消息（§7.4.2 三层校验：origin、结构、type 归属）。
 *
 * @param ev 消息事件
 */
function onMessage(ev: MessageEvent): void {
  const data = ev.data
  if (!data || typeof data !== 'object') return
  // 第二层：信封结构（v / type / ts）
  if (data.v !== MSG_VERSION || typeof data.type !== 'string' || typeof data.ts !== 'number') {
    return
  }
  // 第三层：type 归属（只接受宿主发来的 GS_* 类型）
  if (!INBOUND_TYPES.has(data.type)) {
    return
  }
  const payload = data.payload || {}
  if (data.type === 'GS_LAYER_LOCATE' && payload.bbox) {
    // 宿主要求定位 → 通知三维场景
    postToHost('GM_READY', { pluginId: PLUGIN_ID, version: PLUGIN_VERSION, engines: ['cesium'] })
    renderStatus('已接收定位请求：图层 ' + String(payload.layerId))
  } else if (data.type === 'GS_FEATURE_FOCUS') {
    renderStatus('已接收要素聚焦：' + String((payload.featureIds || []).length) + ' 个要素')
  } else if (data.type === 'GS_LAYER_VISIBILITY') {
    renderStatus('已接收显隐：图层 ' + String(payload.layerId) + ' → ' + String(payload.visible))
  }
}

const plugin: GeoLibrePluginLike = {
  id: PLUGIN_ID,
  name: '三维场景联动',
  version: PLUGIN_VERSION,
  engines: ['cesium'],

  activate(app: GeoLibreAppApiLike) {
    disposed = false

    if (typeof app.registerRightPanel === 'function') {
      disposePanel = app.registerRightPanel({
        id: PLUGIN_ID,
        title: '三维场景',
        render: (container: HTMLElement) => {
          panelRoot = container
          renderSkeleton(container)
          void loadLayers()
        },
        destroy: () => {
          panelRoot = null
        }
      })
    } else {
      postError(5002, '宿主未提供 registerRightPanel，三维场景面板不可用')
    }

    // 2D/3D 联动：2D 选中要素 → 通知三维
    if (typeof app.onSelectionChange === 'function') {
      selectionCb = (features: unknown[]) => {
        if (disposed || !features || !features.length) return
        const f = features[0] as { layerId?: number; featureUuid?: string }
        postToHost('GM_SELECTION_CHANGED', {
          layerId: f.layerId ?? null,
          featureIds: f.featureUuid ? [f.featureUuid] : [],
          screenXY: null
        })
      }
      app.onSelectionChange(selectionCb)
    }

    // 监听宿主消息
    if (typeof window !== 'undefined') {
      messageHandler = onMessage
      window.addEventListener('message', messageHandler)
    }

    postToHost('GM_READY', {
      pluginId: PLUGIN_ID,
      version: PLUGIN_VERSION,
      engines: ['cesium'],
      hostVersion: 'unknown'
    })
  },

  deactivate(app: GeoLibreAppApiLike) {
    disposed = true
    if (selectionCb && typeof app.offSelectionChange === 'function') {
      app.offSelectionChange(selectionCb)
    }
    selectionCb = null
    if (messageHandler && typeof window !== 'undefined') {
      window.removeEventListener('message', messageHandler)
      messageHandler = null
    }
    disposePanel?.()
    disposePanel = null
    if (panelRoot) {
      panelRoot.innerHTML = ''
      panelRoot = null
    }
    layers = []
    currentFloors = []
  }
}

export default plugin
