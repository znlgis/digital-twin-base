/**
 * GeoLibre iframe 桩：实现最小 embed v2 协议。
 *
 * 协议细节读自 node_modules/@geolibre/embed/dist/index.js（3.13.0），不是猜的：
 *   - 宿主 → 应用：{v:2, type, payload, requestId}，targetOrigin 取应用的源；
 *   - 应用 → 宿主 ready：{v:2, source:'geolibre', type:'ready', payload:{version}}；
 *   - 应用 → 宿主 ack：{v:2, source:'geolibre', type:'ack', payload:{requestId, ok, result}}，
 *     注意 requestId 在 payload 里而不是顶层——放错位置宿主永远等不到 ack，命令全部超时。
 *
 * 桩不画地图，只做三件事：
 *   1. 回 ready / ack，让 MapFrame 的连接流程完整走完（含 initialView 的 setView）；
 *   2. 把收到的命令通过 postMessage 回传给宿主，用例据此断言 addData 的 url
 *      与 setLayerVisibility 的图层映射；
 *   3. getViewport 返回固定视图，书签用例才能断言 viewState 确实取自 embed。
 */

/** iframe 文档：无外部资源，避免桩页自己再发网络请求 */
const STUB_HTML = `<!doctype html>
<html lang="zh-CN">
<head><meta charset="utf-8"><title>GeoLibre E2E 桩</title></head>
<body>
<div id="geolibre-stub">GeoLibre E2E stub</div>
<script>
  (function () {
    /** 已收到的宿主命令，便于在 iframe 内自查 */
    var commands = []
    window.__geolibreCommands = commands

    /** 各命令的固定返回：addData 返回图层 id 数组，验证门户按返回值建映射 */
    var RESULTS = {
      addData: ['mvt-e2e-layer-1'],
      getViewport: { center: [113.12, 23.02], zoom: 10, pitch: 0, bearing: 0 },
      listLayers: []
    }

    /** 桩维护一个最小图层栈，让 addLayer / removeLayer / listLayers 前后一致 */
    var layerStack = []
    var renderer = 'maplibre'

    /**
     * 命令执行：返回 ack 的 result。
     *
     * @param {object} command 宿主命令
     * @returns {unknown} 结果
     */
    function execute(command) {
      var type = command.type
      var payload = command.payload || {}
      if (type === 'addLayer') {
        var spec = payload.spec || {}
        if (spec.beforeId) {
          var at = layerStack.findIndex(function (l) { return l.id === spec.beforeId })
          var node = { id: spec.id, name: spec.name, type: spec.type, visible: !!spec.visible, opacity: 1 }
          if (at >= 0) { layerStack.splice(at, 0, node) } else { layerStack.push(node) }
        } else {
          layerStack.push({ id: spec.id, name: spec.name, type: spec.type, visible: !!spec.visible, opacity: 1 })
        }
        return spec.id
      }
      if (type === 'removeLayer') {
        layerStack = layerStack.filter(function (l) { return l.id !== payload.layerId })
        return null
      }
      if (type === 'listLayers') {
        return layerStack.slice()
      }
      if (type === 'setLayerVisibility') {
        layerStack.forEach(function (l) { if (l.id === payload.layerId) { l.visible = !!payload.visible } })
        return null
      }
      if (type === 'setRenderer') {
        renderer = payload.renderer
        return null
      }
      if (type === 'getRenderer') {
        return renderer
      }
      return null
    }

    /** 回复宿主。同源部署，targetOrigin 取 location.origin 即宿主源 */
    function reply(message) {
      window.parent.postMessage(message, window.location.origin)
    }

    window.addEventListener('message', function (event) {
      if (event.source !== window.parent) return
      var data = event.data || {}
      if (data.v !== 2) return

      var command = {
        type: data.type,
        payload: data.payload || {},
        requestId: data.requestId == null ? null : data.requestId,
        receivedAt: Date.now()
      }
      commands.push(command)
      // 回传宿主：iframe 内变量无法跨进程直接读，回传后用例从 page 侧日志断言
      try {
        window.parent.postMessage(
          { source: 'geolibre-mock', event: 'command', command: command },
          window.location.origin
        )
      } catch (e) {
        /* 父窗口不可达时忽略 */
      }

      if (data.type === 'ping') {
        reply({ v: 2, source: 'geolibre', type: 'ready', payload: { version: '3.13.0' } })
        return
      }
      if (command.requestId) {
        reply({
          v: 2,
          source: 'geolibre',
          type: 'ack',
          payload: {
            requestId: command.requestId,
            ok: true,
            result: execute(command)
          }
        })
      }
    })
  })()
</script>
</body>
</html>
`

/**
 * 安装 /geo/ iframe 桩，并在宿主页登记消息监听。
 *
 * @param {import('@playwright/test').Page} page 页面
 * @returns {Promise<void>}
 */
export async function installGeolibreMock(page) {
  // 只拦 /geo/ 本身：桩页没有子资源，拦太宽会把别的请求也吞掉。
  // 末尾允许查询串——门户用 ?layerPanel=false&stylePanel=true 隐藏 GeoLibre 自带图层面板。
  await page.route(/\/geo\/(\?.*)?$/, async (route) => {
    await route.fulfill({
      status: 200,
      contentType: 'text/html; charset=utf-8',
      body: STUB_HTML
    })
  })

  // 宿主侧日志：iframe 回传的命令按到达顺序存入 window.__geolibreHostLog
  await page.addInitScript(() => {
    window.__geolibreHostLog = []
    window.addEventListener('message', (event) => {
      const data = event.data
      if (!data || data.source !== 'geolibre-mock' || data.event !== 'command') return
      window.__geolibreHostLog.push(data.command)
    })
  })
}

/**
 * 读取宿主页收到的 iframe 命令。
 *
 * @param {import('@playwright/test').Page} page 页面
 * @returns {Promise<object[]>} 命令数组
 */
export function embedCommands(page) {
  return page.evaluate(() => (window.__geolibreHostLog || []).slice())
}