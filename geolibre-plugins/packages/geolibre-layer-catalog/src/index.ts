/**
 * GE-P01 专题图层面板（样板插件）
 *
 * 落点：右侧栏 dock=right-of-layers（解决方案 §4.8.2 表 4-7）
 * 宿主 API：registerRightPanel / addLayerGroup / moveLayersToGroup / onLayersChanged
 *
 * 本文件是 P0 阶段的<b>样板插件</b>，用于验证 V7/V9：
 *   V7 —— 派生镜像构建期注入生效、面板可注册、切引擎后可恢复
 *   V9 —— 按宿主 3.13.0 类型编译通过、deployment.json 严格校验通过
 *
 * 约束（解决方案 §4.8.3）：
 *   1. 插件内不得打包 maplibre-gl / deck.gl 等宿主已提供的库，统一通过宿主 API 获取；
 *   2. CSS 全局注入，选择器必须加插件前缀隔离（本插件用 .glp- 前缀）；
 *   3. deactivate 必须释放监听与控件，否则切引擎后会泄漏。
 */

import './style.css'

/** 插件宿主 API 的最小类型声明（P0 阶段手写；正式版从 @geolibre/plugins 同步 types.ts） */
interface HostApp {
  registerRightPanel(options: {
    id: string
    title: string
    dock?: string
    render: (container: HTMLElement) => void
  }): () => void
  addLayerGroup(group: { id: string; name: string }): Promise<void> | void
  onLayersChanged?(handler: () => void): () => void
}

interface PluginContext {
  app: HostApp
  pluginId: string
}

let disposePanel: (() => void) | null = null
let disposeLayers: (() => void) | null = null

/**
 * 插件激活。
 *
 * @param ctx 宿主上下文
 */
export function activate(ctx: PluginContext): void {
  const { app } = ctx

  disposePanel = app.registerRightPanel({
    id: 'glp-catalog',
    title: '图层目录',
    dock: 'right-of-layers',
    render: (container: HTMLElement) => {
      container.innerHTML = ''
      const root = document.createElement('div')
      root.className = 'glp-catalog'
      root.innerHTML = '<div class="glp-catalog__empty">暂无图层</div>'
      container.appendChild(root)
    }
  })

  // 图层变化防抖刷新（详细设计 §7.6 要求 300ms 防抖合并）
  if (typeof app.onLayersChanged === 'function') {
    let timer: number | null = null
    disposeLayers = app.onLayersChanged(() => {
      if (timer !== null) window.clearTimeout(timer)
      timer = window.setTimeout(() => {
        timer = null
        const el = document.querySelector('.glp-catalog__empty')
        if (el) el.textContent = '图层已更新'
      }, 300)
    })
  }
}

/**
 * 插件停用：必须释放全部监听与 DOM。
 */
export function deactivate(): void {
  disposeLayers?.()
  disposeLayers = null
  disposePanel?.()
  disposePanel = null
  document.querySelectorAll('.glp-catalog').forEach((el) => el.remove())
}
