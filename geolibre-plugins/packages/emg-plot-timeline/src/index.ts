/**
 * emg-plot-timeline 时间轴插件（§7.6 表 7-7）。
 *
 * 职责：留痕时间轴、回放控制、点击定位高亮。接口：E802 时间轴、E804 回放。
 * 收到 LOG_APPEND 时追加一条并刷新游标（§5.4 操作流程第 3 步），
 * 定位经宿主 highlightFeature 指令完成——插件不直接操作地图渲染。
 */

import './style.css'

const PLUGIN_ID = 'emg-plot-timeline'
const PAGE_SIZE = 50

let panelEl: HTMLElement | null = null
let disposeToolbar: (() => void) | null = null
let disposeRoomEvent: (() => void) | null = null
let rows: Array<Record<string, any>> = []
let roomNo = ''
let appRef: GeoLibreAppApiLike | null = null
let playing = false
let playTimer = 0

function toast(app: GeoLibreAppApiLike, level: 'info' | 'warning' | 'error', message: string) {
  if (typeof app.toast === 'function') app.toast(level, message)
  else {
    const logger = level === 'error' ? console.error : console.log
    logger('[' + PLUGIN_ID + '] ' + message)
  }
}

function escapeHtml(value: string) {
  return String(value).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c] as string))
}

function opLabel(opType: string) {
  return ({
    CREATE: '新增', UPDATE: '修改', DELETE: '删除', MOVE: '移动',
    HIDE: '隐藏', SHOW: '显示', LOCK: '锁定', UNLOCK: '解锁',
    ZINDEX: '层级', PERM: '授权', ACTION: '动作'
  } as Record<string, string>)[opType] || opType || '—'
}

function renderPanel(app: GeoLibreAppApiLike, host: HTMLElement) {
  appRef = app
  host.innerHTML = ''
  panelEl = document.createElement('div')
  panelEl.className = 'glp-plot-timeline'
  panelEl.innerHTML = [
    '<div class="glp-plot-timeline__row">',
    '  <input class="glp-plot-timeline__room" data-role="room" placeholder="房间号" />',
    '  <button data-action="load">加载</button>',
    '</div>',
    '<div class="glp-plot-timeline__row">',
    '  <button data-action="replay">回放</button>',
    '  <button data-action="stop">停止</button>',
    '  <span class="glp-plot-timeline__muted" data-role="cursor">0</span>',
    '</div>',
    '<ul class="glp-plot-timeline__list" data-role="list"></ul>',
    '<div class="glp-plot-timeline__hint" data-role="hint"></div>'
  ].join('')
  host.appendChild(panelEl)

  panelEl.querySelector('[data-action="load"]')?.addEventListener('click', () => void loadTimeline(app))
  panelEl.querySelector('[data-action="replay"]')?.addEventListener('click', () => void startReplay(app))
  panelEl.querySelector('[data-action="stop"]')?.addEventListener('click', () => stopReplay())

  // 实时追加：收到 LOG_APPEND 时只 push 一行，不整表重拉（§7.3 表 7-4）
  if (typeof app.onRoomEvent === 'function') {
    disposeRoomEvent = app.onRoomEvent((event) => {
      if (event.type === 'LOG_APPEND') {
        rows = [...rows, { ...(event.payload || {}), seqNo: event.payload?.seq ?? event.seq }]
        renderList()
      }
    })
  }
}

function setHint(text: string) {
  const el = panelEl?.querySelector('[data-role="hint"]')
  if (el) el.textContent = text
}

function renderList() {
  const list = panelEl?.querySelector('[data-role="list"]') as HTMLElement | null
  const cursor = panelEl?.querySelector('[data-role="cursor"]')
  if (cursor) cursor.textContent = String(rows.length)
  if (!list) return
  list.innerHTML = ''
  for (const row of rows) {
    const item = document.createElement('li')
    item.className = 'glp-plot-timeline__item'
    item.innerHTML = '<span class="glp-plot-timeline__op">' + escapeHtml(opLabel(row.opType || row.type)) + '</span>' +
      '<span>' + escapeHtml(row.operatorName || '') + '</span>' +
      '<span class="glp-plot-timeline__muted">seq ' + escapeHtml(String(row.seqNo ?? row.seq ?? '')) + '</span>'
    item.addEventListener('click', () => void locate(row))
    list.appendChild(item)
  }
  if (!rows.length) {
    list.innerHTML = '<li class="glp-plot-timeline__muted">暂无留痕</li>'
  }
}

async function loadTimeline(app: GeoLibreAppApiLike) {
  const input = panelEl?.querySelector('[data-role="room"]') as HTMLInputElement | null
  roomNo = (input?.value || roomNo || '').trim()
  if (!roomNo) {
    setHint('请填写房间号')
    return
  }
  if (typeof app.request !== 'function') {
    setHint('宿主未提供请求通道')
    return
  }
  try {
    const data = await app.request({ method: 'GET', path: '/emg/log/' + encodeURIComponent(roomNo) + '/timeline', query: { afterSeq: 0, pageSize: PAGE_SIZE } })
    const payload = (data as any)?.data ?? data
    rows = payload?.rows || payload?.events || (Array.isArray(payload) ? payload : [])
    renderList()
    setHint('')
  } catch (e) {
    setHint('留痕加载失败：' + (e as Error).message)
  }
}

/** 定位并高亮：描边闪烁由宿主完成（§5.4「高亮不改变任何数据」） */
async function locate(row: Record<string, any>) {
  const plotId = row.plotId
  if (!plotId) {
    setHint('该条留痕没有关联图形')
    return
  }
  try {
    await appRef?.highlightFeature?.({ layerId: 'emg-plot', featureId: String(plotId) })
    setHint('已定位：' + String(plotId).slice(0, 8))
  } catch (e) {
    setHint('定位暂不可用')
  }
}

/** 回放（E804）：按序应用状态迁移，插件只驱动节拍，宿主管渲染 */
async function startReplay(app: GeoLibreAppApiLike) {
  if (playing) return
  if (!roomNo) {
    setHint('请先加载时间轴')
    return
  }
  try {
    const data = await app.request?.({
      method: 'GET',
      path: '/emg/log/' + encodeURIComponent(roomNo) + '/replay',
      query: { afterSeq: 0, pageSize: 500 }
    })
    const payload = (data as any)?.data ?? data
    const events = payload?.events || []
    if (!events.length) {
      setHint('没有可回放的数据')
      return
    }
    playing = true
    let index = 0
    const step = () => {
      if (!playing || index >= events.length) {
        stopReplay()
        return
      }
      const envelope = events[index++]
      app.emit?.({ type: 'emg.replay.apply', payload: envelope })
      const cursor = panelEl?.querySelector('[data-role="cursor"]')
      if (cursor) cursor.textContent = index + ' / ' + events.length
      playTimer = window.setTimeout(step, 400)
    }
    step()
  } catch (e) {
    setHint('回放数据加载失败：' + (e as Error).message)
  }
}

function stopReplay() {
  playing = false
  clearTimeout(playTimer)
  playTimer = 0
}

export default {
  id: PLUGIN_ID,
  name: '留痕时间轴',
  version: '1.0.0',
  engines: ['maplibre', 'cesium'],
  activate(app: GeoLibreAppApiLike) {
    appRef = app
    if (typeof app.registerPanel === 'function') {
      app.registerPanel({ id: PLUGIN_ID + '-panel', title: '留痕时间轴', render: (host) => renderPanel(app, host) })
    }
    if (typeof app.registerToolbarMenu === 'function') {
      disposeToolbar = app.registerToolbarMenu({
        id: PLUGIN_ID + '-toolbar', label: '留痕时间轴', group: 'emg',
        onClick: () => app.emit?.({ type: 'emg.panel.open', payload: { id: PLUGIN_ID + '-panel' } })
      })
    }
  },
  deactivate() {
    stopReplay()
    if (disposeToolbar) disposeToolbar()
    if (disposeRoomEvent) disposeRoomEvent()
    disposeToolbar = null
    disposeRoomEvent = null
    panelEl?.remove()
    panelEl = null
    rows = []
    roomNo = ''
    appRef = null
  }
} as GeoLibrePluginLike
