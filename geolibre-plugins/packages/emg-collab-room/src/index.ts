/**
 * emg-collab-room 协同房间插件（§7.6 表 7-7）。
 *
 * 职责：在线成员、邀请、申请加入。
 * 接口：E201 成员台账、E206 在线状态、E105 加入房间。
 *
 * 硬约束（§7.6）：不持有令牌、不缓存业务数据，全部经宿主请求通道；
 * deactivate 必须释放监听/定时器/DOM 且可重复调用。
 */

import './style.css'

const PLUGIN_ID = 'emg-collab-room'
const PANEL_ID = 'emg-collab-room-panel'

let disposeToolbar: (() => void) | null = null
let disposeRoomEvent: (() => void) | null = null
let panelEl: HTMLElement | null = null
let pollTimer = 0
let activeRoomNo = ''

/**
 * 代理请求（不持令牌）。
 *
 * 宿主没提供 request 通道时直接报错而不是退回 fetch：插件自己拼地址必然要碰令牌，
 * 那正是本架构明令禁止的事（§7.6「插件不持有令牌」）。
 */
async function proxy(app: GeoLibreAppApiLike, path: string, query?: Record<string, unknown>): Promise<any> {
  if (typeof app.request !== 'function') {
    throw new Error('宿主未提供请求通道（REQUEST_PROXY），插件无法取数')
  }
  const result = await app.request({ method: 'GET', path, query })
  return (result as any)?.data ?? result
}

function toast(app: GeoLibreAppApiLike, level: 'info' | 'warning' | 'error', message: string) {
  if (typeof app.toast === 'function') {
    app.toast(level, message)
  } else {
    const logger = level === 'error' ? console.error : console.log
    logger('[' + PLUGIN_ID + '] ' + message)
  }
}

/** 渲染成员面板（只读展示 + 邀请入口） */
function renderPanel(app: GeoLibreAppApiLike, host: HTMLElement) {
  host.innerHTML = ''
  panelEl = document.createElement('div')
  panelEl.className = 'glp-collab-room'
  panelEl.innerHTML = [
    '<div class="glp-collab-room__head"><span>在线成员</span><span class="glp-collab-room__count" data-role="count">—</span></div>',
    '<input class="glp-collab-room__room" data-role="room" placeholder="房间号（如 FIRE202612140001）" />',
    '<div class="glp-collab-room__actions">',
    '  <button class="glp-collab-room__btn" data-action="join">加入</button>',
    '  <button class="glp-collab-room__btn glp-collab-room__btn--ghost" data-action="refresh">刷新</button>',
    '</div>',
    '<ul class="glp-collab-room__list" data-role="list"></ul>',
    '<div class="glp-collab-room__hint" data-role="hint"></div>'
  ].join('')
  host.appendChild(panelEl)

  panelEl.querySelector('[data-action="refresh"]')?.addEventListener('click', () => refresh(app))
  panelEl.querySelector('[data-action="join"]')?.addEventListener('click', () => join(app))

  // 房间事件订阅：成员进出即时刷新面板（不轮询）
  if (typeof app.onRoomEvent === 'function') {
    disposeRoomEvent = app.onRoomEvent((event) => {
      if (event.type === 'MEMBER_JOIN' || event.type === 'MEMBER_LEAVE' || event.type === 'ROOM_STATE') {
        renderMembers(event.payload || {})
      }
    })
  }

  // 兜底轮询：宿主不通告 WS 消息时，30 秒拉一次在线状态（不缓存，只重绘）
  clearInterval(pollTimer)
  pollTimer = window.setInterval(() => {
    if (activeRoomNo) refresh(app)
  }, 30000)
}

async function refresh(app: GeoLibreAppApiLike) {
  const roomInput = panelEl?.querySelector('[data-role="room"]') as HTMLInputElement | null
  const roomNo = activeRoomNo || (roomInput?.value || '').trim()
  if (!roomNo) {
    setHint('请先填写房间号')
    return
  }
  activeRoomNo = roomNo
  try {
    // E201 成员台账 + E206 在线状态：两个接口分开调，避免掉线时整表重绘
    const [members, presence] = await Promise.all([
      proxy(app, '/emg/room/' + encodeURIComponent(roomNo) + '/member'),
      proxy(app, '/emg/room/' + encodeURIComponent(roomNo) + '/presence').catch(() => null)
    ])
    renderMembers({
      members: Array.isArray(members) ? members : members?.rows || [],
      onlineCount: presence?.onlineCount
    })
  } catch (e) {
    setHint('成员加载失败：' + (e as Error).message)
  }
}

function renderMembers(payload: Record<string, any>) {
  if (!panelEl) return
  const list = panelEl.querySelector('[data-role="list"]') as HTMLElement | null
  const count = panelEl.querySelector('[data-role="count"]') as HTMLElement | null
  const members = payload.members
  if (Array.isArray(members)) {
    if (list) {
      list.innerHTML = members.map((m: any) => {
        const online = m.online ? 'glp-is-online' : 'glp-is-offline'
        return '<li class="glp-collab-room__item ' + online + '"><span>' + escapeHtml(m.userName || '') + '</span>' +
          '<span class="glp-collab-room__perm">' + escapeHtml(m.perm || '') + '</span></li>'
      }).join('')
    }
    if (count) {
      const online = members.filter((m: any) => m.online).length
      count.textContent = online + ' / ' + members.length
    }
  }
  if (payload.onlineCount != null && count) {
    count.textContent = String(payload.onlineCount)
  }
}

/** 申请加入（E105）：口令由用户在宿主弹窗输入，插件不保存 */
async function join(app: GeoLibreAppApiLike) {
  const roomInput = panelEl?.querySelector('[data-role="room"]') as HTMLInputElement | null
  const roomNo = (roomInput?.value || activeRoomNo || '').trim()
  if (!roomNo) {
    setHint('请先填写房间号')
    return
  }
  if (typeof app.request !== 'function') {
    setHint('宿主未提供请求通道')
    return
  }
  const password = window.prompt('请输入房间口令（无口令可留空）') || ''
  try {
    await app.request({
      method: 'POST',
      path: '/emg/room/' + encodeURIComponent(roomNo) + '/join',
      body: { password, clientId: clientId() }
    })
    activeRoomNo = roomNo
    await refresh(app)
    app.emit?.({ type: 'emg.collab.joined', payload: { roomNo } })
    toast(app, 'info', '已加入房间 ' + roomNo)
  } catch (e) {
    setHint('加入失败：' + (e as Error).message)
  }
}

/** 席位标识：同一标签页内稳定，刷新后重新生成（插件不持久化业务数据） */
function clientId() {
  return 'plugin-' + Math.random().toString(36).slice(2, 10)
}

function setHint(text: string) {
  const hint = panelEl?.querySelector('[data-role="hint"]')
  if (hint) hint.textContent = text
}

function escapeHtml(value: string) {
  return String(value).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c] as string))
}

export default {
  id: PLUGIN_ID,
  name: '协同房间',
  version: '1.0.0',
  engines: ['maplibre', 'cesium'],
  activate(app: GeoLibreAppApiLike) {
    if (typeof app.registerPanel === 'function') {
      app.registerPanel({ id: PANEL_ID, title: '协同房间', render: (host) => renderPanel(app, host) })
    }
    if (typeof app.registerToolbarMenu === 'function') {
      disposeToolbar = app.registerToolbarMenu({
        id: PLUGIN_ID + '-toolbar',
        label: '协同房间',
        group: 'emg',
        onClick: () => app.emit?.({ type: 'emg.panel.open', payload: { id: PANEL_ID } })
      })
    }
  },
  deactivate() {
    clearInterval(pollTimer)
    pollTimer = 0
    if (disposeToolbar) disposeToolbar()
    if (disposeRoomEvent) disposeRoomEvent()
    disposeToolbar = null
    disposeRoomEvent = null
    panelEl?.remove()
    panelEl = null
    activeRoomNo = ''
  }
} as GeoLibrePluginLike