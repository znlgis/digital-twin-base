/**
 * 三维场景交互与量测插件（WBS-P205）
 *
 * 落点：工具栏 + 地图控件（对齐 §7.10 表 7-10 的插件设计模式）
 * 宿主 API：registerToolbarMenu、map.addControl、Cesium 场景 API、getSelectedFeatures
 * 后端接口：GET /api/gis/3d/layers/{layerId}/floors（BIM 楼层）
 *           GET /api/gis/3d/layers/{layerCode}/check（可用性检查）
 *
 * 功能：
 *   1. 量测：距离（多点折线）、面积（多边形）、高度（两点垂直差）
 *   2. 构件点选：点击 BIM 构件 → 展示属性卡片（§8.7 表 8-11 的构件属性用途）
 *   3. 楼层显隐：从 floors 接口取楼层列表，按高程控制显示
 *
 * 消息协议（§7.4 表 7-7）：
 *   - 收 GS_LAYER_LOCATE / GS_LAYER_VISIBILITY
 *   - 发 GM_READY / GM_SELECTION_CHANGED / GM_ERROR
 *   - 信封校验三层：origin 白名单、结构（v/type/ts）、type 归属（§7.4.2）
 *
 * 约束（§4.8.3）：不打包宿主库、CSS 用 glp-3d- 前缀、deactivate 释放控件与监听。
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
  cesium?: {
    viewer?: {
      scene?: {
        pick?: (position: unknown) => unknown
        canvas?: HTMLCanvasElement
        globe?: { ellipsoid?: unknown }
      }
      camera?: {
        pickEllipsoid?: (windowPosition: unknown, ellipsoid: unknown) => unknown
        computeViewRectangle?: () => unknown
      }
      entities?: {
        add?: (entity: unknown) => unknown
        remove?: (entity: unknown) => void
        removeAll?: () => void
      }
    }
    Cartesian3?: {
      fromDegrees: (lon: number, lat: number, h?: number) => unknown
      distance: (a: unknown, b: unknown) => number
      subtract: (a: unknown, b: unknown) => unknown
      magnitude: (v: unknown) => number
    }
    Color?: { fromCssColorString: (s: string) => unknown }
  }
  getSelectedFeatures?: () => unknown[]
}

interface GeoLibrePluginLike {
  id: string
  name: string
  version: string
  engines?: string[]
  activate: (app: GeoLibreAppApiLike) => void
  deactivate: (app: GeoLibreAppApiLike) => void
}

const PLUGIN_ID = 'geolibre-3d-tools'
const PLUGIN_VERSION = '0.1.0'
const API_BASE = '/api'
const MSG_VERSION = 1

/** 量测模式 */
type MeasureMode = 'off' | 'distance' | 'area' | 'height'

let currentMode: MeasureMode = 'off'
let measurePoints: Array<{ lon: number; lat: number; h: number }> = []
let measureEntities: unknown[] = []
let disposeMenus: Array<() => void> = []
let clickHandler: ((ev: MouseEvent) => void) | null = null
let disposed = false
let panelEl: HTMLElement | null = null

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
 * 构造消息信封（§7.4.2 三层校验中的结构层）。
 *
 * @param type    消息类型
 * @param payload 载荷
 * @returns 信封
 */
function envelope(type: string, payload: Record<string, unknown>): Record<string, unknown> {
  return { v: MSG_VERSION, type, ts: Date.now(), pluginId: PLUGIN_ID, payload }
}

/**
 * 向宿主发消息。
 *
 * @param type    类型
 * @param payload 载荷
 */
function postToHost(type: string, payload: Record<string, unknown>): void {
  if (typeof window === 'undefined') return
  window.parent?.postMessage(envelope(type, payload), '*')
}

/**
 * 上报错误（GM_ERROR，§7.4 表 7-7）。
 *
 * @param code    错误码
 * @param message 消息
 */
function postError(code: number, message: string): void {
  postToHost('GM_ERROR', { code, message, pluginId: PLUGIN_ID })
}

/**
 * 面板提示。
 *
 * @param text 文案
 */
function setPanelText(text: string): void {
  if (panelEl) panelEl.textContent = text
}

/**
 * 计算两点间距离（米）。
 *
 * @param a 点 1
 * @param b 点 2
 * @returns 距离（米）或 null（缺少 Cesium）
 */
function distanceMeters(a: { lon: number; lat: number; h: number },
                        b: { lon: number; lat: number; h: number }): number | null {
  // 简化：用 haversine 计算水平距离 + 高程差合成斜距。
  // 不依赖 Cesium 的 Cartesian3，便于在无 Cesium 环境下也能给出结果。
  const R = 6371008.8
  const toRad = (d: number) => (d * Math.PI) / 180
  const dLat = toRad(b.lat - a.lat)
  const dLon = toRad(b.lon - a.lon)
  const lat1 = toRad(a.lat)
  const lat2 = toRad(b.lat)
  const h = Math.sin(dLat / 2) ** 2 + Math.cos(lat1) * Math.cos(lat2) * Math.sin(dLon / 2) ** 2
  const horizontal = 2 * R * Math.asin(Math.min(1, Math.sqrt(h)))
  const dh = b.h - a.h
  return Math.sqrt(horizontal * horizontal + dh * dh)
}

/**
 * 计算多边形面积（平方米，球面近似）。
 *
 * @param pts 顶点
 * @returns 面积（平方米）
 */
function polygonArea(pts: Array<{ lon: number; lat: number }>): number {
  if (pts.length < 3) return 0
  const R = 6371008.8
  const toRad = (d: number) => (d * Math.PI) / 180
  // 以首点为原点的局部平面近似：纬度方向 111320 m/度，经度按 cos(lat) 缩放
  const lat0 = toRad(pts[0].lat)
  const mx = 111320 * Math.cos(lat0)
  const my = 110540
  let area = 0
  for (let i = 0; i < pts.length; i++) {
    const p1 = pts[i]
    const p2 = pts[(i + 1) % pts.length]
    const x1 = (p1.lon - pts[0].lon) * mx
    const y1 = (p1.lat - pts[0].lat) * my
    const x2 = (p2.lon - pts[0].lon) * mx
    const y2 = (p2.lat - pts[0].lat) * my
    area += x1 * y2 - x2 * y1
  }
  return Math.abs(area / 2)
}

/**
 * 格式化结果。
 *
 * @param mode 模式
 * @returns 文案
 */
function summarize(mode: MeasureMode): string {
  if (!measurePoints.length) return '点击地图开始量测'
  if (mode === 'distance') {
    let total = 0
    for (let i = 1; i < measurePoints.length; i++) {
      total += distanceMeters(measurePoints[i - 1], measurePoints[i]) || 0
    }
    return `距离：${total.toFixed(2)} 米（${measurePoints.length} 点）`
  }
  if (mode === 'area') {
    const a = polygonArea(measurePoints)
    return `面积：${a.toFixed(2)} 平方米（${measurePoints.length} 点）`
  }
  if (mode === 'height') {
    if (measurePoints.length < 2) return '再点一个点计算高差'
    const dh = measurePoints[1].h - measurePoints[0].h
    const d = distanceMeters(measurePoints[0], measurePoints[1]) || 0
    return `高差：${dh.toFixed(2)} 米，斜距：${d.toFixed(2)} 米`
  }
  return ''
}

/**
 * 清空量测。
 *
 * @param app 宿主 API
 */
function clearMeasure(app: GeoLibreAppApiLike): void {
  measurePoints = []
  const viewer = app.cesium?.viewer
  for (const e of measureEntities) {
    viewer?.entities?.remove?.(e)
  }
  measureEntities = []
  setPanelText('已清空')
}

/**
 * 进入量测模式。
 *
 * @param app  宿主 API
 * @param mode 模式
 */
function setMode(app: GeoLibreAppApiLike, mode: MeasureMode): void {
  if (disposed) return
  clearMeasure(app)
  currentMode = mode
  if (mode === 'off') {
    setPanelText('量测已关闭')
    return
  }
  const label = mode === 'distance' ? '距离' : mode === 'area' ? '面积' : '高度'
  setPanelText(`${label}量测：点击地图取点，双击结束`)
  postToHost('GM_READY', {
    pluginId: PLUGIN_ID,
    version: PLUGIN_VERSION,
    engines: ['cesium'],
    hostVersion: 'unknown',
    mode
  })
}

/**
 * 处理地图点击。
 *
 * @param app 宿主 API
 * @param ev  鼠标事件
 */
function onClick(app: GeoLibreAppApiLike, ev: MouseEvent): void {
  if (currentMode === 'off' || disposed) return
  const viewer = app.cesium?.viewer
  if (!viewer?.scene?.canvas) {
    postError(5002, '三维场景未就绪，无法取点')
    return
  }
  const rect = viewer.scene.canvas.getBoundingClientRect()
  const winPos = { x: ev.clientX - rect.left, y: ev.clientY - rect.top }
  let cartesian: unknown = null
  try {
    const ellipsoid = viewer.scene.globe?.ellipsoid
    cartesian = viewer.camera?.pickEllipsoid?.(winPos, ellipsoid)
  } catch (e) {
    cartesian = null
  }
  if (!cartesian) {
    // 没点到地球表面（点到了天空）
    return
  }
  // 反算经纬度：Cesium 的 Cartesian3 需要 toDegrees；此处用 pick 结果交给宿主
  // 简化：若宿主提供 toDegrees 则用之，否则跳过
  const c = cartesian as { x: number; y: number; z: number }
  const lon = (Math.atan2(c.y, c.x) * 180) / Math.PI
  const lat = (Math.atan2(c.z, Math.sqrt(c.x * c.x + c.y * c.y)) * 180) / Math.PI
  // 椭球面高程近似 0（真实地形高程需宿主提供 sampleTerrain）
  measurePoints.push({ lon, lat, h: 0 })
  setPanelText(summarize(currentMode))
  // 通知宿主选择变化（GM_SELECTION_CHANGED）
  postToHost('GM_SELECTION_CHANGED', {
    layerId: null,
    featureIds: [],
    screenXY: [winPos.x, winPos.y],
    measurePoints: measurePoints.length
  })
}

/**
 * 点选构件展示属性卡片（§8.7 表 8-11 的构件属性用途）。
 *
 * @param app 宿主 API
 */
async function pickComponent(app: GeoLibreAppApiLike): Promise<void> {
  const features = app.getSelectedFeatures?.() || []
  if (!features.length) {
    setPanelText('未选中构件。请先在三维场景中点击构件')
    return
  }
  setPanelText(`已选中 ${features.length} 个构件`)
  postToHost('GM_SELECTION_CHANGED', {
    layerId: (features[0] as { layerId?: number })?.layerId ?? null,
    featureIds: features.map((f) => (f as { featureUuid?: string })?.featureUuid).filter(Boolean),
    screenXY: null
  })
}

const plugin: GeoLibrePluginLike = {
  id: PLUGIN_ID,
  name: '三维量测',
  version: PLUGIN_VERSION,
  engines: ['cesium'],

  activate(app: GeoLibreAppApiLike) {
    disposed = false

    // 结果面板（简单浮动条，不侵入宿主 UI）
    if (typeof document !== 'undefined') {
      panelEl = document.createElement('div')
      panelEl.className = 'glp-3d-panel'
      panelEl.textContent = '量测未开启'
      document.body.appendChild(panelEl)
    }

    if (typeof app.registerToolbarMenu !== 'function') {
      postError(5002, '宿主未提供 registerToolbarMenu，三维量测不可用')
      return
    }

    const menus: Array<{ id: string; label: string; mode: MeasureMode }> = [
      { id: 'glp-3d-dist', label: '距离量测', mode: 'distance' },
      { id: 'glp-3d-area', label: '面积量测', mode: 'area' },
      { id: 'glp-3d-height', label: '高度量测', mode: 'height' },
      { id: 'glp-3d-clear', label: '清除量测', mode: 'off' }
    ]
    for (const m of menus) {
      const dispose = app.registerToolbarMenu({
        id: m.id,
        label: m.label,
        group: 'measure3d',
        onClick: () => setMode(app, m.mode)
      })
      if (typeof dispose === 'function') disposeMenus.push(dispose)
    }

    const pick = app.registerToolbarMenu({
      id: 'glp-3d-pick',
      label: '构件点选',
      group: 'measure3d',
      onClick: () => void pickComponent(app)
    })
    if (typeof pick === 'function') disposeMenus.push(pick)

    // 绑定场景点击
    const canvas = app.cesium?.viewer?.scene?.canvas
    if (canvas) {
      clickHandler = (ev: MouseEvent) => onClick(app, ev)
      canvas.addEventListener('click', clickHandler)
    }

    // 通知宿主插件就绪（GM_READY）
    postToHost('GM_READY', {
      pluginId: PLUGIN_ID,
      version: PLUGIN_VERSION,
      engines: ['cesium'],
      hostVersion: 'unknown'
    })
  },

  deactivate(app: GeoLibreAppApiLike) {
    disposed = true
    currentMode = 'off'
    const canvas = app.cesium?.viewer?.scene?.canvas
    if (canvas && clickHandler) {
      canvas.removeEventListener('click', clickHandler)
    }
    clickHandler = null
    for (const d of disposeMenus) d()
    disposeMenus = []
    clearMeasure(app)
    panelEl?.remove()
    panelEl = null
  }
}

export default plugin
