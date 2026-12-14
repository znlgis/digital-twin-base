/**
 * emg-info-card 信息卡片插件（§7.6 表 7-7）。
 *
 * 职责：点击图形弹出卡片、按模板渲染字段、跳转详情页。接口：E310 卡片数据、E607 卡片模板。
 * 卡片数据每次点击都重新取（插件不缓存业务数据）；字段值为空时显示占位符（§5.10）。
 */

import './style.css'

const PLUGIN_ID = 'emg-info-card'

let popupEl: HTMLElement | null = null
let disposeFeatureClick: (() => void) | null = null
let disposeToolbar: (() => void) | null = null
let roomNo = ''
let appRef: GeoLibreAppApiLike | null = null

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

/**
 * 跳转地址白名单校验（§5.10：站内相对路径或以 https 开头的绝对地址）。
 *
 * <p>用 URL 解析而不是字符串前缀判断：'javascript:' 与 'httpsx://' 都能被朴素判断放过；
 * 站内路径必须以单个 / 开头，排除 protocol-relative '//evil.com'。</p>
 */
export function safeJumpUrl(raw: string): string {
  const value = String(raw || '').trim()
  if (!value) return ''
  if (value.startsWith('/') && !value.startsWith('//')) return value
  try {
    const parsed = new URL(value)
    return parsed.protocol === 'https:' ? parsed.toString() : ''
  } catch (e) {
    return ''
  }
}

function removePopup() {
  popupEl?.remove()
  popupEl = null
}

function renderCard(card: Record<string, any>) {
  removePopup()
  popupEl = document.createElement('div')
  popupEl.className = 'glp-info-card'
  const fields = card.fields || []
  const jump = safeJumpUrl(card.jumpUrl || '')
  popupEl.innerHTML = [
    '<div class="glp-info-card__title"><span>' + escapeHtml(card.tplName || '信息卡片') + '</span>',
    '  <button class="glp-info-card__close" data-role="close">✕</button></div>',
    '<div class="glp-info-card__body">',
    fields.length
      ? fields.map((field: any) => {
          const raw = field.value ?? field.sample
          const empty = raw == null || raw === ''
          return '<div class="glp-info-card__row"><span class="glp-info-card__label">' +
            escapeHtml(field.displayName || field.label || '') + '</span><span class="glp-info-card__value' +
            (empty ? ' glp-is-empty' : '') + '">' + escapeHtml(empty ? '—' : String(raw)) + '</span></div>'
        }).join('')
      : '<div class="glp-info-card__row">该模板未配置字段</div>',
    '</div>',
    '<div class="glp-info-card__footer">' +
      (jump ? '<button class="glp-info-card__btn" data-role="jump">查看详情</button>' : '') +
    '</div>'
  ].join('')
  // 浮层位置：右上方；不跟随鼠标，避免遮挡图形本身
  popupEl.style.right = '16px'
  popupEl.style.top = '64px'
  document.body.appendChild(popupEl)

  popupEl.querySelector('[data-role="close"]')?.addEventListener('click', removePopup)
  popupEl.querySelector('[data-role="jump"]')?.addEventListener('click', () => {
    if (appRef?.openUrl) appRef.openUrl(jump)
    else if (jump.startsWith('https://')) window.open(jump, '_blank', 'noopener')
    else window.location.href = jump
  })
}

/** 点击图形 → 取卡片（E310） */
async function openCard(app: GeoLibreAppApiLike, plotId: string) {
  appRef = app
  if (!roomNo) {
    toast(app, 'warning', '请先填写房间号')
    return
  }
  if (typeof app.request !== 'function') {
    toast(app, 'error', '宿主未提供请求通道')
    return
  }
  try {
    const data = await app.request({
      method: 'GET',
      path: '/emg/plot/' + encodeURIComponent(roomNo) + '/' + encodeURIComponent(plotId) + '/card'
    })
    renderCard(((data as any)?.data ?? data) || {})
  } catch (e) {
    removePopup()
    popupEl = document.createElement('div')
    popupEl.className = 'glp-info-card glp-info-card__error'
    popupEl.textContent = '卡片加载失败：' + (e as Error).message
    document.body.appendChild(popupEl)
  }
}

export default {
  id: PLUGIN_ID,
  name: '信息卡片',
  version: '1.0.0',
  engines: ['maplibre', 'cesium'],
  activate(app: GeoLibreAppApiLike) {
    appRef = app
    if (typeof app.onFeatureClick === 'function') {
      disposeFeatureClick = app.onFeatureClick((payload) => {
        if (payload?.featureId) void openCard(app, String(payload.featureId))
      })
    }
    if (typeof app.registerToolbarMenu === 'function') {
      disposeToolbar = app.registerToolbarMenu({
        id: PLUGIN_ID + '-toolbar', label: '信息卡片', group: 'emg',
        onClick: () => {
          const roomNoInput = window.prompt('房间号（用于读取卡片）')
          if (roomNoInput) roomNo = roomNoInput.trim()
          toast(app, 'info', roomNo ? '已设置房间：' + roomNo : '未设置房间')
        }
      })
    }
  },
  deactivate() {
    if (disposeFeatureClick) disposeFeatureClick()
    if (disposeToolbar) disposeToolbar()
    disposeFeatureClick = null
    disposeToolbar = null
    removePopup()
    roomNo = ''
    appRef = null
  }
} as GeoLibrePluginLike