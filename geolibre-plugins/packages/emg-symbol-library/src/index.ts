/**
 * emg-symbol-library 图标库插件（§7.6 表 7-7）。
 *
 * 职责：分类浏览、关键词检索、拖放到地图。接口：E501 分类树、E502 分页、E506 检索。
 * 拖放不直接落图：图标拖到地图后的坐标换算与提交由宿主/emg-plot-draw 完成，
 * 本插件只通过消息总线发出 emg.symbol.drop（带 iconId），避免两个插件各写一套落点逻辑。
 */

import './style.css'

const PLUGIN_ID = 'emg-symbol-library'

let panelEl: HTMLElement | null = null
let disposeToolbar: (() => void) | null = null
let catalogs: Array<{ catalogId: number, catalogName: string }> = []
let activeCatalog: number | null = null
let keyword = ''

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

async function proxy(app: GeoLibreAppApiLike, path: string, query?: Record<string, unknown>): Promise<any> {
  if (typeof app.request !== 'function') throw new Error('宿主未提供请求通道')
  const result = await app.request({ method: 'GET', path, query })
  return (result as any)?.data ?? result
}

function renderPanel(app: GeoLibreAppApiLike, host: HTMLElement) {
  host.innerHTML = ''
  panelEl = document.createElement('div')
  panelEl.className = 'glp-symbol-library'
  panelEl.innerHTML = [
    '<input class="glp-symbol-library__search" data-role="search" placeholder="名称模糊 / 编码精确" />',
    '<div class="glp-symbol-library__cats" data-role="cats"></div>',
    '<div class="glp-symbol-library__grid" data-role="grid"></div>',
    '<div class="glp-symbol-library__hint">拖拽图标到地图，或由宿主工具触发落点。</div>'
  ].join('')
  host.appendChild(panelEl)

  const search = panelEl.querySelector('[data-role="search"]') as HTMLInputElement
  search.addEventListener('keyup', (event) => {
    if ((event as KeyboardEvent).key === 'Enter') {
      keyword = search.value.trim()
      void loadIcons(app)
    }
  })

  void loadCatalogs(app)
  void loadIcons(app)
}

async function loadCatalogs(app: GeoLibreAppApiLike) {
  try {
    const tree = await proxy(app, '/emg/icon/catalog/tree')
    const flat: Array<{ catalogId: number, catalogName: string }> = []
    const walk = (nodes: any[]) => {
      for (const node of nodes || []) {
        flat.push({ catalogId: node.catalogId, catalogName: node.catalogName })
        walk(node.children)
      }
    }
    walk(Array.isArray(tree) ? tree : [])
    catalogs = flat
    renderCatalogs()
  } catch (e) {
    toast(app, 'warning', '分类加载失败：' + (e as Error).message)
  }
}

function renderCatalogs() {
  const box = panelEl?.querySelector('[data-role="cats"]') as HTMLElement | null
  if (!box) return
  box.innerHTML = ''
  const all = document.createElement('span')
  all.className = 'glp-symbol-library__cat' + (activeCatalog == null ? ' glp-is-active' : '')
  all.textContent = '全部'
  all.addEventListener('click', () => { activeCatalog = null; renderCatalogs(); void loadIcons(appRef as GeoLibreAppApiLike) })
  box.appendChild(all)
  for (const item of catalogs) {
    const el = document.createElement('span')
    el.className = 'glp-symbol-library__cat' + (activeCatalog === item.catalogId ? ' glp-is-active' : '')
    el.textContent = item.catalogName
    el.addEventListener('click', () => {
      activeCatalog = item.catalogId
      renderCatalogs()
      void loadIcons(appRef as GeoLibreAppApiLike)
    })
    box.appendChild(el)
  }
}

/** 当前面板所属宿主：用于分类点击等异步回调（render 时注入） */
let appRef: GeoLibreAppApiLike | null = null

async function loadIcons(app: GeoLibreAppApiLike) {
  appRef = app
  const grid = panelEl?.querySelector('[data-role="grid"]') as HTMLElement | null
  if (!grid) return
  try {
    const data = keyword
      ? await proxy(app, '/emg/icon/search', { keyword, catalogId: activeCatalog ?? undefined })
      : await proxy(app, '/emg/icon/page', { catalogId: activeCatalog ?? undefined, pageNum: 1, pageSize: 120 })
    const rows = Array.isArray(data) ? data : data?.rows || []
    grid.innerHTML = ''
    for (const row of rows) {
      const cell = document.createElement('div')
      cell.className = 'glp-symbol-library__cell'
      cell.draggable = true
      cell.title = row.iconCode || ''
      // 图标文件走 E508：用 <img> 直接引用，浏览器带 Cookie，插件不碰令牌
      cell.innerHTML = '<img alt="' + escapeHtml(row.iconName || '') + '" src="/api/emg/icon/' + encodeURIComponent(row.iconId) + '/file" />' +
        '<div class="glp-symbol-library__name">' + escapeHtml(row.iconName || '') + '</div>'
      cell.addEventListener('dragstart', (event) => {
        // 只把 iconId 交给宿主：落图由宿主的绘制流程完成（避免插件重复实现坐标转换）
        event.dataTransfer?.setData('application/x-emg-icon', String(row.iconId))
        app.emit?.({ type: 'emg.symbol.drag', payload: { iconId: row.iconId } })
      })
      grid.appendChild(cell)
    }
    if (!rows.length) {
      grid.innerHTML = '<div class="glp-symbol-library__hint">没有匹配的图标</div>'
    }
  } catch (e) {
    grid.innerHTML = '<div class="glp-symbol-library__hint">图标加载失败：' + escapeHtml((e as Error).message) + '</div>'
  }
}

export default {
  id: PLUGIN_ID,
  name: '图标库',
  version: '1.0.0',
  engines: ['maplibre', 'cesium'],
  activate(app: GeoLibreAppApiLike) {
    appRef = app
    if (typeof app.registerPanel === 'function') {
      app.registerPanel({ id: PLUGIN_ID + '-panel', title: '图标库', render: (host) => renderPanel(app, host) })
    }
    if (typeof app.registerToolbarMenu === 'function') {
      disposeToolbar = app.registerToolbarMenu({
        id: PLUGIN_ID + '-toolbar', label: '图标库', group: 'emg',
        onClick: () => app.emit?.({ type: 'emg.panel.open', payload: { id: PLUGIN_ID + '-panel' } })
      })
    }
  },
  deactivate() {
    if (disposeToolbar) disposeToolbar()
    disposeToolbar = null
    panelEl?.remove()
    panelEl = null
    catalogs = []
    activeCatalog = null
    keyword = ''
    appRef = null
  }
} as GeoLibrePluginLike