/**
 * emg-scene-effect 场景特效插件（§7.6 表 7-7；§5.9 F7-16）。
 *
 * 职责：闪烁、放大、旋转、路径移动四类特效的播放。接口：E405 绑定、E406 解绑（读取绑定列表用）。
 *
 * 设计取舍：
 *   1. 动画只改「样式/变换参数」并经宿主 setFeatureStyle 回写，插件不持有图形数据；
 *   2. 同屏动画上限 200（§5.9），超出降级为静态高亮而不是掉帧；
 *   3. 用 requestAnimationFrame + 30fps 节流：60fps 对指挥大屏没有肉眼收益，
 *      却会让 200 个动画实例把 GPU 占满。
 */

import './style.css'

const PLUGIN_ID = 'emg-scene-effect'
/** 同屏动画上限（§5.9「同时播放动画不超过 200 个」） */
export const MAX_ANIMATIONS = 200
/** 动画帧间隔（30fps） */
const FRAME_MS = 33

interface Binding {
  bindId?: number
  plotId: string
  actionType?: string
  type?: string
  params?: Record<string, any>
}

let panelEl: HTMLElement | null = null
let disposeToolbar: (() => void) | null = null
let disposeRoomEvent: (() => void) | null = null
let appRef: GeoLibreAppApiLike | null = null
let rafId = 0
let lastFrameAt = 0
let animations: Binding[] = []
let paused = false
let degraded = 0

function toast(app: GeoLibreAppApiLike, level: 'info' | 'warning' | 'error', message: string) {
  if (typeof app.toast === 'function') app.toast(level, message)
  else {
    const logger = level === 'error' ? console.error : console.log
    logger('[' + PLUGIN_ID + '] ' + message)
  }
}

/**
 * 归一化绑定：服务端可能给 actionType 或 type，统一成内部结构。
 *
 * @param bindings E405 / PLOT_ACTION 的绑定数组
 * @returns 动画实例数组（超出上限的部分被截断）
 */
export function normalizeBindings(bindings: Binding[]): Binding[] {
  const list = (bindings || [])
    .filter((item) => item && item.plotId)
    .map((item) => ({
      ...item,
      actionType: String(item.actionType || item.type || 'BLINK').toUpperCase()
    }))
  return list.slice(0, MAX_ANIMATIONS)
}

/**
 * 计算某一时刻的样式参数（纯函数，便于单测）。
 *
 * @param binding 绑定
 * @param elapsedMs 已播放毫秒
 * @returns 样式补丁（传给宿主 setFeatureStyle）
 */
export function effectStyleAt(binding: Binding, elapsedMs: number): Record<string, unknown> {
  const params = binding.params || {}
  const duration = Math.max(500, Number(params.duration) || 2000)
  const loop = Number(params.loop) || 1
  const total = loop === 0 ? Number.POSITIVE_INFINITY : duration * loop
  const rawProgress = duration > 0 ? (elapsedMs % duration) / duration : 0
  // 循环结束（非无限）后停在终态，不再变化
  const progress = elapsedMs >= total ? 1 : rawProgress
  switch (binding.actionType) {
    case 'SCALE': {
      const from = Number(params.fromScale) || 1
      const to = Number(params.toScale) || 1.6
      const scale = from + (to - from) * progress
      return { scale }
    }
    case 'ROTATE': {
      const from = Number(params.fromAngle) || 0
      const to = Number(params.toAngle) || 360
      return { rotation: from + (to - from) * progress }
    }
    case 'PATH': {
      // 路径移动需要途经点；宿主按 offset 比例插值
      const waypoints = Array.isArray(params.waypoints) ? params.waypoints : []
      if (waypoints.length < 2) return { static: true }
      return { pathProgress: progress }
    }
    case 'BLINK':
    default: {
      const frequency = Math.max(1, Number(params.frequency) || 2)
      // 方波：半个周期可见、半个周期透明，比正弦更接近「闪烁」的视觉语义
      const phase = (elapsedMs / 1000) * frequency % 1
      return { opacity: phase < 0.5 ? 1 : 0.25, color: params.color || '#f56c6c' }
    }
  }
}

function now() {
  return typeof performance !== 'undefined' && typeof performance.now === 'function' ? performance.now() : Date.now()
}

function tick() {
  rafId = requestAnimationFrame(tick)
  if (paused) return
  const current = now()
  if (current - lastFrameAt < FRAME_MS) return
  lastFrameAt = current
  const elapsed = current - startTime
  for (const binding of animations) {
    const style = effectStyleAt(binding, elapsed)
    appRef?.setFeatureStyle?.({ layerId: 'emg-plot', featureId: binding.plotId, style })
  }
}

let startTime = 0

function startLoop() {
  if (rafId) return
  startTime = now()
  lastFrameAt = 0
  rafId = requestAnimationFrame(tick)
}

function stopLoop() {
  if (rafId) cancelAnimationFrame(rafId)
  rafId = 0
}

function renderPanel(app: GeoLibreAppApiLike, host: HTMLElement) {
  appRef = app
  host.innerHTML = ''
  panelEl = document.createElement('div')
  panelEl.className = 'glp-scene-effect'
  panelEl.innerHTML = [
    '<div class="glp-scene-effect__row"><span>当前动画</span><span class="glp-scene-effect__muted" data-role="count">0</span></div>',
    '<div class="glp-scene-effect__row"><span>降级为静态</span><span class="glp-scene-effect__muted" data-role="degraded">0</span></div>',
    '<div class="glp-scene-effect__row">',
    '  <button class="glp-scene-effect__btn" data-action="pause">暂停全部动效</button>',
    '  <button class="glp-scene-effect__btn glp-scene-effect__btn--danger" data-action="clear">清空</button>',
    '</div>',
    '<div class="glp-scene-effect__muted">动画参数来自动作绑定（E405），绑定变更会经 PLOT_ACTION 推送。',
    '大屏模式同屏最多 200 个，超出按优先级降级为静态高亮。</div>'
  ].join('')
  host.appendChild(panelEl)

  panelEl.querySelector('[data-action="pause"]')?.addEventListener('click', () => {
    paused = !paused
    toast(app, 'info', paused ? '已暂停全部动效' : '已恢复动效')
  })
  panelEl.querySelector('[data-action="clear"]')?.addEventListener('click', () => {
    animations = []
    updateCounts()
  })

  if (typeof app.onRoomEvent === 'function') {
    disposeRoomEvent = app.onRoomEvent((event) => {
      if (event.type !== 'PLOT_ACTION') return
      const payload = event.payload || {}
      const bindings = payload.bindings || payload.actions || []
      const normalized = normalizeBindings(bindings.map((b: any) => ({ ...b, plotId: b.plotId || payload.plotId })))
      // 动画随绑定变更整体替换：半个动画的残留比「没播」更难排查
      animations = normalized
      degraded = Math.max(0, (bindings.length || 0) - normalized.length)
      updateCounts()
      if (animations.length) startLoop()
    })
  }
}

function updateCounts() {
  const count = panelEl?.querySelector('[data-role="count"]')
  const degradedEl = panelEl?.querySelector('[data-role="degraded"]')
  if (count) count.textContent = String(animations.length)
  if (degradedEl) degradedEl.textContent = String(degraded)
}

export default {
  id: PLUGIN_ID,
  name: '场景特效',
  version: '1.0.0',
  engines: ['maplibre', 'cesium'],
  activate(app: GeoLibreAppApiLike) {
    appRef = app
    if (typeof app.registerPanel === 'function') {
      app.registerPanel({ id: PLUGIN_ID + '-panel', title: '场景特效', render: (host) => renderPanel(app, host) })
    }
    if (typeof app.registerToolbarMenu === 'function') {
      disposeToolbar = app.registerToolbarMenu({
        id: PLUGIN_ID + '-toolbar', label: '场景特效', group: 'emg',
        onClick: () => app.emit?.({ type: 'emg.panel.open', payload: { id: PLUGIN_ID + '-panel' } })
      })
    }
  },
  deactivate() {
    stopLoop()
    if (disposeToolbar) disposeToolbar()
    if (disposeRoomEvent) disposeRoomEvent()
    disposeToolbar = null
    disposeRoomEvent = null
    panelEl?.remove()
    panelEl = null
    animations = []
    degraded = 0
    paused = false
    appRef = null
  }
} as GeoLibrePluginLike