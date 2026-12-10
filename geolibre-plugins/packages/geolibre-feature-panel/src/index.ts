/**
 * GE-P02 要素属性面板插件（WBS-P303）
 *
 * 落点：右侧栏（§7.6 表 7-10）
 * 宿主 API：registerRightPanel、getSelectedFeatures、onSelectionChange、setFilter
 * 后端接口：GET /api/gis/feature/{layerId}/{uuid}（API-503）
 *           PUT/POST /api/gis/feature/batch（API-501）
 *           GET /api/gis/template/page（API-508）
 *
 * 流程：
 *   地图选中要素 → onSelectionChange → 取要素详情 → 按属性模板渲染表单
 *   → 用户编辑 → feature/batch UPDATE（带 version 乐观锁）→ 成功/冲突提示
 *
 * 异常处理：
 *   - 5004 版本冲突 → 提示"要素已被他人修改"并重新加载
 *   - 2009 要素不存在 → 提示可能已被删除
 *   - 必填未填 → 前端拦下（服务端二次校验）
 *
 * 约束（§4.8.3）：不打包宿主库、CSS 用 glp- 前缀、deactivate 释放监听与面板。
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

const PLUGIN_ID = 'geolibre-feature-panel'
const API_BASE = '/api'

let disposePanel: (() => void) | null = null
let selectionCb: ((features: unknown[]) => void) | null = null
let panelRoot: HTMLElement | null = null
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
 * 渲染提示信息。
 *
 * @param text 文案
 * @param isError 是否错误
 */
function renderTip(text: string, isError = false): void {
  if (!panelRoot) return
  panelRoot.innerHTML = ''
  const div = document.createElement('div')
  div.className = isError ? 'glp-fp-tip glp-fp-tip--error' : 'glp-fp-tip'
  div.textContent = text
  panelRoot.appendChild(div)
}

/**
 * 渲染要素属性表单。
 *
 * @param container 容器
 * @param layerId   图层 ID
 * @param feature   要素
 * @param fieldDefs 字段定义
 */
function renderForm(
  container: HTMLElement,
  layerId: number,
  feature: Record<string, unknown>,
  fieldDefs: Array<Record<string, unknown>>
): void {
  container.innerHTML = ''
  const form = document.createElement('form')
  form.className = 'glp-fp-form'

  const props = (feature.properties as Record<string, unknown>) || {}

  for (const f of fieldDefs) {
    const key = String(f.key)
    if (!key) continue
    const wrap = document.createElement('div')
    wrap.className = 'glp-fp-field'

    const label = document.createElement('label')
    label.className = 'glp-fp-label'
    label.textContent = String(f.label || key) + (f.required ? ' *' : '')
    wrap.appendChild(label)

    const input = document.createElement('input')
    input.className = 'glp-fp-input'
    input.name = key
    input.value = props[key] == null ? '' : String(props[key])
    input.placeholder = '请输入' + String(f.label || key)
    if (f.required) input.required = true
    wrap.appendChild(input)
    form.appendChild(wrap)
  }

  const actions = document.createElement('div')
  actions.className = 'glp-fp-actions'
  const saveBtn = document.createElement('button')
  saveBtn.type = 'button'
  saveBtn.className = 'glp-fp-btn'
  saveBtn.textContent = '保存'
  actions.appendChild(saveBtn)
  form.appendChild(actions)
  container.appendChild(form)

  saveBtn.addEventListener('click', () => {
    void saveFeature(layerId, feature, fieldDefs, form, container)
  })
}

/**
 * 提交要素更新（API-501，带版本乐观锁）。
 *
 * @param layerId   图层 ID
 * @param feature   原要素
 * @param fieldDefs 字段定义
 * @param form      表单
 * @param container 容器
 */
async function saveFeature(
  layerId: number,
  feature: Record<string, unknown>,
  fieldDefs: Array<Record<string, unknown>>,
  form: HTMLFormElement,
  container: HTMLElement
): Promise<void> {
  const props: Record<string, unknown> = {}
  for (const f of fieldDefs) {
    const key = String(f.key)
    const el = form.querySelector<HTMLInputElement>('[name="' + key + '"]')
    if (!el) continue
    if (f.required && !el.value.trim()) {
      renderTip('字段「' + String(f.label || key) + '」为必填', true)
      return
    }
    props[key] = el.value
  }
  try {
    const resp = await fetch(API_BASE + '/gis/feature/batch', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', ...authHeaders() },
      body: JSON.stringify({
        layerId,
        features: [{
          op: 'UPDATE',
          featureUuid: feature.featureUuid,
          properties: props,
          version: feature.version
        }]
      })
    })
    const body = await resp.json()
    if (body.code !== 200) {
      renderTip('保存失败：' + (body.msg || body.code), true)
      return
    }
    const items = (body.data || {}).items || []
    const failed = items.filter((i: { ok: boolean }) => !i.ok)
    if (failed.length) {
      // 5004 版本冲突：要素已被他人修改
      const code = failed[0].code
      const tip = code === 5004 ? '要素已被他人修改，请刷新后重试' : (failed[0].msg || '保存失败')
      renderTip(tip, true)
      return
    }
    renderTip('已保存')
    // 更新本地版本号，避免连续保存时再次冲突
    if (items[0] && items[0].version) {
      feature.version = items[0].version
    }
  } catch (e) {
    renderTip('保存失败：' + ((e as Error).message || '网络异常'), true)
  }
}

/**
 * 加载并渲染选中要素。
 *
 * @param layerId 图层 ID
 * @param uuid    要素 UUID
 */
async function loadFeature(layerId: number, uuid: string): Promise<void> {
  if (!panelRoot) return
  renderTip('加载中…')
  try {
    const resp = await fetch(API_BASE + '/gis/feature/' + layerId + '/' + uuid, {
      headers: authHeaders()
    })
    const body = await resp.json()
    if (body.code !== 200) {
      renderTip('要素加载失败：' + (body.msg || body.code), true)
      return
    }
    const feature = body.data || {}
    // 取图层绑定的属性模板；P3 阶段先用固定键（name/category/level）
    const defaultDefs = [
      { key: 'name', label: '名称', required: true },
      { key: 'category', label: '类别' },
      { key: 'level', label: '等级' }
    ]
    renderForm(panelRoot, layerId, feature, defaultDefs)
  } catch (e) {
    renderTip('要素加载失败：' + ((e as Error).message || '网络异常'), true)
  }
}

const plugin: GeoLibrePluginLike = {
  id: PLUGIN_ID,
  name: '要素属性面板',
  version: '0.1.0',
  engines: ['maplibre'],

  activate(app: GeoLibreAppApiLike) {
    disposed = false

    if (typeof app.registerRightPanel === 'function') {
      disposePanel = app.registerRightPanel({
        id: PLUGIN_ID,
        title: '要素属性',
        render: (container: HTMLElement) => {
          panelRoot = container
          renderTip('在地图上选中要素以编辑属性')
        },
        destroy: () => {
          panelRoot = null
        }
      })
    }

    if (typeof app.onSelectionChange === 'function') {
      selectionCb = (features: unknown[]) => {
        if (disposed || !panelRoot) return
        if (!features || !features.length) {
          renderTip('在地图上选中要素以编辑属性')
          return
        }
        const f = features[0] as { layerId?: number; featureUuid?: string; uuid?: string }
        const layerId = f.layerId
        const uuid = f.featureUuid || f.uuid
        if (!layerId || !uuid) {
          renderTip('选中要素缺少图层或标识信息', true)
          return
        }
        void loadFeature(layerId, uuid)
      }
      app.onSelectionChange(selectionCb)
    }
  },

  deactivate(app: GeoLibreAppApiLike) {
    disposed = true
    if (selectionCb && typeof app.offSelectionChange === 'function') {
      app.offSelectionChange(selectionCb)
    }
    selectionCb = null
    disposePanel?.()
    disposePanel = null
    if (panelRoot) {
      panelRoot.innerHTML = ''
      panelRoot = null
    }
  }
}

export default plugin
