/**
 * GE-P01 专题图层面板 —— GeoLibre 官方外部插件
 *
 * 落点：右侧栏 dock=right-of-layers（解决方案 §4.8.2 表 4-7）
 * 宿主 API：registerRightPanel / onLayersChanged
 *
 * 契约来源（实测 + 源码核对，非文档推断）：
 *   入口模块必须 **default export** 一个 GeoLibrePlugin 对象
 *   （packages/plugins/src/types.ts:2196），否则宿主报
 *   "Entry must export a GeoLibrePlugin as default or plugin."
 *
 * GeoLibrePlugin 必填：id / name / version / activate / deactivate
 * registerRightPanel 契约见 GeoLibreRightPanelRegistration（types.ts:2118）：
 *   { id, title, dock?, render(container) => void | cleanup,
 *     onOpen?, onCollapse?, onClose?, onExplicitClose? }
 *
 * 约束（解决方案 §4.8.3）：
 *   1. 不打包 maplibre-gl / deck.gl 等宿主已提供库（vite external 已配置）；
 *   2. CSS 全局注入，选择器统一 glp- 前缀隔离；
 *   3. deactivate 必须释放监听与 DOM（本插件用 render 的 cleanup 返回值 + deactivate 兜底）。
 */

import './style.css'

/** 宿主 API 的最小类型声明。正式版应替换为从 @geolibre/plugins 同步的 types.ts */
interface RightPanelRegistration {
  id: string
  title: string | (() => string)
  dock?: string
  render: (container: HTMLElement) => void | (() => void)
  onOpen?: () => void
  onCollapse?: () => void
  onClose?: () => void
}

interface GeoLibreAppApiLike {
  registerRightPanel?: (panel: RightPanelRegistration) => () => void
  unregisterRightPanel?: (id: string) => void
  onLayersChanged?: (callback: (layerIds: string[]) => void) => () => void
  /**
   * 切换底图样式（宿主 API，types.ts 的 setBasemap）。
   *
   * 为什么由插件做：GeoLibre 默认底图是外网 OpenFreeMap，内网访问全部失败；
   * 而 embed API 没有 setBasemap 命令，宿主页无法从 iframe 外部改底图，
   * 只有插件侧能拿到这个 API。
   */
  setBasemap?: (styleUrl: string) => void
}

interface GeoLibrePluginLike {
  id: string
  name: string
  version: string
  engines?: string[]
  activate: (app: GeoLibreAppApiLike) => void
  deactivate: (app: GeoLibreAppApiLike) => void
}

const PLUGIN_ID = 'geolibre-layer-catalog'
const PANEL_ID = 'glp-catalog'

/**
 * 内网底图样式地址（相对当前站点根）。
 *
 * 由 deploy/basemap/style.json 提供，source 指向 /tilejson/public.basemap_*（本机 pg_tileserv）。
 * 换底图数据只需替换 PostGIS 里的 basemap_* 表，这里与前端都不用改。
 */
const LOCAL_BASEMAP_STYLE = '/basemap/style.json'

/** 面板卸载/清理函数（render 的 cleanup 返回值） */
let disposeRender: (() => void) | null = null
/** 图层变化取消订阅 */
let disposeLayers: (() => void) | null = null
/** onLayersChanged 的防抖定时器 */
let debounceTimer: number | null = null

/** 渲染面板主体：P0 阶段为空态占位，P1 接入 API-101 图层目录树后填充 */
function renderPanel(container: HTMLElement): () => void {
  container.innerHTML = ''

  const root = document.createElement('div')
  root.className = 'glp-catalog'

  const empty = document.createElement('div')
  empty.className = 'glp-catalog__empty'
  empty.textContent = '暂无图层'
  root.appendChild(empty)

  container.appendChild(root)

  // 返回 cleanup：宿主在面板关闭/注销时调用
  return () => {
    if (debounceTimer !== null) {
      window.clearTimeout(debounceTimer)
      debounceTimer = null
    }
    root.remove()
  }
}

/** 图层变化回调：300ms 防抖合并刷新（详细设计 §7.6 要求） */
function onLayersChanged(layerIds: string[]): void {
  if (debounceTimer !== null) {
    window.clearTimeout(debounceTimer)
  }
  debounceTimer = window.setTimeout(() => {
    debounceTimer = null
    const empty = document.querySelector('.glp-catalog__empty')
    if (empty) {
      empty.textContent = layerIds.length === 0 ? '暂无图层' : `共 ${layerIds.length} 个图层`
    }
  }, 300)
}

const plugin: GeoLibrePluginLike = {
  id: PLUGIN_ID,
  name: '图层目录',
  version: '0.1.0',
  // 多引擎：Maplibre 与 Cesium 下都应可加载（否则切三维时插件被挂起）
  engines: ['maplibre', 'cesium'],

  activate(app: GeoLibreAppApiLike) {
    // 诊断标记：供 V7 自动化验证判断插件是否被激活（生产可保留，开销可忽略）
    ;(window as unknown as Record<string, unknown>).__GLP_ACTIVATED__ = Date.now()
    console.log('[glp] activate() called, registerRightPanel=' + typeof app.registerRightPanel)

    // 把底图切到内网样式：默认底图请求外网 OpenFreeMap，离线环境会持续失败。
    // 失败不影响其它功能（例如宿主版本没有该 API 时保持原底图）。
    if (typeof app.setBasemap === 'function') {
      try {
        app.setBasemap(window.location.origin + LOCAL_BASEMAP_STYLE)
        console.log('[glp] setBasemap -> ' + LOCAL_BASEMAP_STYLE)
      } catch (e) {
        console.warn('[glp] setBasemap failed', e)
      }
    }

    // 注册右侧栏面板；返回的取消函数存入 disposePanel
    if (typeof app.registerRightPanel === 'function') {
      const unregister = app.registerRightPanel({
        id: PANEL_ID,
        title: '图层目录',
        dock: 'right-of-layers',
        render: (container: HTMLElement) => {
          ;(window as unknown as Record<string, unknown>).__GLP_RENDERED__ = Date.now()
          console.log('[glp] render() called')
          disposeRender = renderPanel(container)
          return disposeRender
        }
      })
      // 用 unregister 覆盖 disposeRender 的组合清理
      const renderCleanup = disposeRender
      disposeRender = () => {
        renderCleanup?.()
        unregister()
      }
    }

    // 图层变化订阅
    if (typeof app.onLayersChanged === 'function') {
      disposeLayers = app.onLayersChanged(onLayersChanged)
    }
  },

  deactivate(app: GeoLibreAppApiLike) {
    // 释放顺序：先退订，再清面板，最后兜底注销
    disposeLayers?.()
    disposeLayers = null

    if (debounceTimer !== null) {
      window.clearTimeout(debounceTimer)
      debounceTimer = null
    }

    ;(window as unknown as Record<string, unknown>).__GLP_DEACTIVATED__ = Date.now()
    console.log('[glp] deactivate() called')

    disposeRender?.()
    disposeRender = null

    // 兜底：即使 render cleanup 未被宿主调用，也确保面板注销
    if (typeof app.unregisterRightPanel === 'function') {
      app.unregisterRightPanel(PANEL_ID)
    }
    document.querySelectorAll('.glp-catalog').forEach((el) => el.remove())
  }
}

export default plugin
