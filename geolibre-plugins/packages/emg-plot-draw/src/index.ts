/**
 * emg-plot-draw 标绘绘制插件（§7.6 表 7-7）。
 *
 * 职责：图标、文本、动作绘制。接口：E302 新增图形、E303 修改图形、E405 绑定动作。
 * 工具与宿主地图交互（坐标转换、落点）由宿主提供，插件只负责「工具选择 + 提交」。
 *
 * 不持有令牌、不缓存图形：提交后立即丢弃本地草图，图形状态由宿主/协同通道维护。
 */

import './style.css'

const PLUGIN_ID = 'emg-plot-draw'

type Tool = 'ICON' | 'TEXT' | 'LINE' | 'AREA'

let panelEl: HTMLElement | null = null
let disposeToolbar: (() => void) | null = null
let tool: Tool = 'ICON'
let roomNo = ''
let submitting = false

function toast(app: GeoLibreAppApiLike, level: 'info' | 'warning' | 'error', message: string) {
  if (typeof app.toast === 'function') app.toast(level, message)
  else {
    const logger = level === 'error' ? console.error : console.log
    logger('[' + PLUGIN_ID + '] ' + message)
  }
}

/** 生成 plotId：前端生成后重试同一载荷不会重复落图（服务端以 6104 去重） */
function plotId(): string {
  const c = (globalThis as any).crypto
  if (c && typeof c.randomUUID === 'function') return c.randomUUID()
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (ch) => {
    const r = (Math.random() * 16) | 0
    return (ch === 'x' ? r : (r & 0x3) | 0x8).toString(16)
  })
}

function renderPanel(app: GeoLibreAppApiLike, host: HTMLElement) {
  host.innerHTML = ''
  panelEl = document.createElement('div')
  panelEl.className = 'glp-plot-draw'
  panelEl.innerHTML = [
    '<div class="glp-plot-draw__row" data-role="tools"></div>',
    '<div class="glp-plot-draw__hint">在宿主地图上落点后点击「提交草图」；未提交的草图不会广播。</div>',
    '<input class="glp-plot-draw__room" data-role="room" placeholder="房间号" />',
    '<div class="glp-plot-draw__row">',
    '  <button class="glp-plot-draw__btn glp-plot-draw__btn--primary" data-action="commit">提交草图</button>',
    '  <button class="glp-plot-draw__btn" data-action="bindAction">绑定动作</button>',
    '</div>',
    '<div class="glp-plot-draw__error" data-role="error"></div>'
  ].join('')

  const tools = panelEl.querySelector('[data-role="tools"]') as HTMLElement
  for (const item of ['ICON', 'TEXT', 'LINE', 'AREA'] as Tool[]) {
    const btn = document.createElement('button')
    btn.className = 'glp-plot-draw__btn' + (item === tool ? ' glp-is-active' : '')
    btn.textContent = { ICON: '图标', TEXT: '文本', LINE: '折线', AREA: '多边形' }[item]
    btn.dataset.tool = item
    btn.addEventListener('click', () => {
      tool = item
      for (const el of Array.from(tools.querySelectorAll('button'))) {
        el.classList.toggle('glp-is-active', (el as HTMLElement).dataset.tool === item)
      }
      // 工具切换通知宿主：宿主据此启停地图绘制交互（互斥由宿主保证）
      app.emit?.({ type: 'emg.plot.tool', payload: { tool: item } })
    })
    tools.appendChild(btn)
  }

  panelEl.querySelector('[data-action="commit"]')?.addEventListener('click', () => commit(app))
  panelEl.querySelector('[data-action="bindAction"]')?.addEventListener('click', () => bindAction(app))
  host.appendChild(panelEl)
}

function setError(text: string) {
  const el = panelEl?.querySelector('[data-role="error"]')
  if (el) el.textContent = text
}

/**
 * 提交草图（E302）。
 *
 * <p>草图的几何由宿主提供（app.getSketch）：落点吸附与 4490 归一化是地图能力，
 * 插件重复算一遍只会与宿主的坐标不一致。</p>
 */
async function commit(app: GeoLibreAppApiLike) {
  if (submitting) return
  const input = panelEl?.querySelector('[data-role="room"]') as HTMLInputElement | null
  roomNo = (input?.value || roomNo || '').trim()
  if (!roomNo) {
    setError('请填写房间号')
    return
  }
  if (typeof app.request !== 'function') {
    setError('宿主未提供请求通道')
    return
  }
  const sketch = app.getSketch ? app.getSketch() : null
  if (!sketch || !sketch.geom) {
    setError('宿主没有可提交的草图（请在地图上先落点）')
    return
  }
  submitting = true
  try {
    await app.request({
      method: 'POST',
      path: '/emg/plot/' + encodeURIComponent(roomNo),
      body: {
        plotId: plotId(),
        plotType: sketch.plotType || tool,
        geom: { ...sketch.geom, srid: 4490 },
        zindex: 100
      }
    })
    app.emit?.({ type: 'emg.plot.committed', payload: { roomNo } })
    toast(app, 'info', '已提交')
    setError('')
  } catch (e) {
    setError('提交失败：' + (e as Error).message)
  } finally {
    submitting = false
  }
}

/**
 * 绑定动作（E405）。
 *
 * <p>动作库的读取在 emg-symbol-library / 宿主面板完成；这里只发绑定，
 * 避免插件各自缓存一份动作字典导致过期。</p>
 */
async function bindAction(app: GeoLibreAppApiLike) {
  const plotIdValue = app.getSelectedPlotId ? app.getSelectedPlotId() : null
  if (!plotIdValue) {
    setError('请先在宿主中选中一个图形')
    return
  }
  const actionIdText = window.prompt('请输入动作库编号（见宿主动作库）')
  if (!actionIdText) return
  try {
    await app.request?.({
      method: 'POST',
      path: '/emg/plot/' + encodeURIComponent(roomNo) + '/' + encodeURIComponent(plotIdValue) + '/action',
      body: { actionId: Number(actionIdText), params: { duration: 2000, loop: 1 } }
    })
    toast(app, 'info', '动作已绑定')
  } catch (e) {
    setError('绑定失败：' + (e as Error).message)
  }
}

export default {
  id: PLUGIN_ID,
  name: '标绘绘制',
  version: '1.0.0',
  engines: ['maplibre', 'cesium'],
  activate(app: GeoLibreAppApiLike) {
    if (typeof app.registerPanel === 'function') {
      app.registerPanel({ id: PLUGIN_ID + '-panel', title: '标绘绘制', render: (host) => renderPanel(app, host) })
    }
    if (typeof app.registerToolbarMenu === 'function') {
      disposeToolbar = app.registerToolbarMenu({
        id: PLUGIN_ID + '-toolbar',
        label: '标绘绘制',
        group: 'emg',
        onClick: () => app.emit?.({ type: 'emg.panel.open', payload: { id: PLUGIN_ID + '-panel' } })
      })
    }
  },
  deactivate() {
    if (disposeToolbar) disposeToolbar()
    disposeToolbar = null
    panelEl?.remove()
    panelEl = null
    submitting = false
    tool = 'ICON'
    roomNo = ''
  }
} as GeoLibrePluginLike