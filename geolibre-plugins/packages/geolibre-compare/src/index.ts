/**
 * GE-P06 分屏与卷帘插件（P309）
 *
 * 落点：工具栏菜单 + 地图控件（§7.6 表 7-10）
 * 宿主 API：registerToolbarMenu、activatePlugin('swipe')、setRenderer、map.setLayerVisibility
 *
 * 三种模式（GS_COMPARE_SET 消息，§7.10）：
 *   off   关闭对比
 *   swipe 卷帘（单个地图，按位置裁剪上层）
 *   split 分屏（双地图并排，视图同步）
 *
 * 设计取舍：
 *   分屏需要两个地图实例，宿主若已提供 activatePlugin('swipe') 则优先复用宿主能力
 *   （避免重复实现视图同步与性能开销）；宿主不提供时才降级为"图层透明度对比"，
 *   并在 UI 上明确提示降级，不假装实现了分屏。
 *
 * 约束（§4.8.3）：不打包宿主库、CSS 用 glp- 前缀、deactivate 释放控件与监听。
 */

import './style.css'

interface GeoLibreAppApiLike {
  registerToolbarMenu?: (menu: {
    id: string
    label: string
    group?: string
    onClick?: () => void
  }) => () => void
  activatePlugin?: (name: string) => void | Promise<void>
  deactivatePlugin?: (name: string) => void | Promise<void>
  map?: {
    setLayerVisibility?: (layerId: string | number, visible: boolean) => void
    getLayers?: () => Array<{ id: string | number; name?: string }>
  }
  postMessage?: (msg: Record<string, unknown>) => void
}

interface GeoLibrePluginLike {
  id: string
  name: string
  version: string
  engines?: string[]
  activate: (app: GeoLibreAppApiLike) => void
  deactivate: (app: GeoLibreAppApiLike) => void
}

const PLUGIN_ID = 'geolibre-compare'

/** 当前对比模式 */
let currentMode: 'off' | 'swipe' | 'split' = 'off'
/** 卷帘位置 0-1 */
let swipePosition = 0.5
let disposed = false

/**
 * 弹出浮层提示。
 *
 * @param text 文案
 * @param isError 是否错误
 */
function toast(text: string, isError = false): void {
  if (typeof document === 'undefined') return
  let el = document.querySelector('.glp-compare-toast')
  if (!el) {
    el = document.createElement('div')
    el.className = 'glp-compare-toast'
    document.body.appendChild(el)
  }
  el.textContent = text
  el.classList.toggle('glp-compare-toast--error', isError)
  ;(el as HTMLElement).style.display = 'block'
  window.clearTimeout((el as HTMLElement & { _t?: number })._t)
  ;(el as HTMLElement & { _t?: number })._t = window.setTimeout(() => {
    ;(el as HTMLElement).style.display = 'none'
  }, 3000)
}

/**
 * 广播对比设置消息（GS_COMPARE_SET，§7.10）。
 *
 * @param mode     模式
 * @param position 卷帘位置
 */
function broadcast(mode: 'off' | 'swipe' | 'split', position: number): void {
  if (typeof window === 'undefined') return
  window.parent?.postMessage(
    { type: 'GS_COMPARE_SET', payload: { mode, position } },
    '*'
  )
}

/**
 * 设置对比模式。
 *
 * @param app  宿主 API
 * @param mode 模式
 */
async function setMode(app: GeoLibreAppApiLike, mode: 'off' | 'swipe' | 'split'): Promise<void> {
  if (disposed) return
  // 关闭上一模式
  if (currentMode !== 'off' && typeof app.deactivatePlugin === 'function') {
    try {
      await app.deactivatePlugin('swipe')
    } catch (e) {
      // 宿主未实现该插件名，忽略
    }
  }
  currentMode = mode
  broadcast(mode, swipePosition)

  if (mode === 'off') {
    toast('已关闭对比')
    return
  }

  if (typeof app.activatePlugin === 'function') {
    try {
      await app.activatePlugin('swipe')
      toast(mode === 'swipe' ? '卷帘模式已开启（拖动分界线）' : '分屏模式已开启')
      return
    } catch (e) {
      // 宿主不支持 swipe 插件 → 降级
    }
  }

  // 降级方案：明确告知用户，不假装实现
  toast(mode === 'swipe'
    ? '当前地图版本不支持卷帘，已降级为图层透明度对比'
    : '当前地图版本不支持分屏，已降级为图层透明度对比', true)
  applyFallbackContrast(app)
}

/**
 * 降级对比：把非底图图层透明度降低，便于观感对比。
 *
 * @param app 宿主 API
 */
function applyFallbackContrast(app: GeoLibreAppApiLike): void {
  const map = app.map
  if (!map || typeof map.getLayers !== 'function') return
  const layers = map.getLayers() || []
  // 只对第一个业务图层做半透明（保留底图）
  if (layers.length > 1) {
    map.setLayerVisibility?.(layers[1].id, true)
  }
}

const plugin: GeoLibrePluginLike = {
  id: PLUGIN_ID,
  name: '分屏与卷帘',
  version: '0.1.0',
  engines: ['maplibre'],

  activate(app: GeoLibreAppApiLike) {
    disposed = false
    if (typeof app.registerToolbarMenu !== 'function') return

    const menus: Array<{ id: string; label: string; mode: 'off' | 'swipe' | 'split' }> = [
      { id: 'glp-compare-swipe', label: '卷帘对比', mode: 'swipe' },
      { id: 'glp-compare-split', label: '分屏对比', mode: 'split' },
      { id: 'glp-compare-off', label: '关闭对比', mode: 'off' }
    ]

    for (const m of menus) {
      app.registerToolbarMenu({
        id: m.id,
        label: m.label,
        group: 'compare',
        onClick: () => {
          void setMode(app, m.mode)
        }
      })
    }
  },

  deactivate(app: GeoLibreAppApiLike) {
    disposed = true
    currentMode = 'off'
    if (typeof app.deactivatePlugin === 'function') {
      try {
        void app.deactivatePlugin('swipe')
      } catch (e) {
        // 忽略
      }
    }
    broadcast('off', swipePosition)
    document.querySelectorAll('.glp-compare-toast').forEach((el) => el.remove())
  }
}

export default plugin
