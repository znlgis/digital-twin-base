/**
 * GeoLibre 地图应用连接封装。
 *
 * 官方契约：@geolibre/embed 3.13.0（EMBED_API_VERSION = 2，消息 source = "geolibre"）。
 * 依据：解决方案 §4.4.1（宿主系统与地图应用集成）、详细设计 §7.2.2。
 *
 * 为什么用官方包而不是自写 postMessage：
 *   官方包同时兼容 v1 与 v2 协议、内置信封校验（source/version/requestId）与超时兜底，
 *   自写实现容易在协议升级（v1 → v2）时静默失效。P0 阶段实测：v2 的握手消息为
 *   { v: 2, type: 'ready', source: 'geolibre', payload: { version } }。
 *
 * 约束（设计强制）：
 *   1. origin 必须与 GeoLibre deployment.json 的 sharing.embedOrigins 白名单一致；
 *   2. 宿主页不引入任何地图渲染库，只通过本封装发命令与订阅事件；
 *   3. 连接失败必须可降级（独立窗口打开地图），不阻断宿主业务。
 */
import { connect as officialConnect } from '@geolibre/embed'

/** 默认连接超时：GeoLibre 首屏含 Cesium 资源，冷启动较慢 */
const CONNECT_TIMEOUT_MS = 30000

/**
 * 连接 iframe 中的 GeoLibre 应用。
 *
 * @param {HTMLIFrameElement} frame iframe 元素
 * @param {string} origin GeoLibre 应用的确切源，例如 http://127.0.0.1:8081
 * @param {object} [options] 覆盖项
 * @param {number} [options.timeoutMs] 连接超时
 * @param {number} [options.requestTimeoutMs] 单命令超时
 * @returns {Promise<object>} 官方 GeoLibreEmbedClient 实例
 */
export function connect(frame, origin, options = {}) {
  if (!frame) {
    return Promise.reject(new Error('iframe 元素未就绪'))
  }
  if (!origin) {
    return Promise.reject(new Error('缺少 GeoLibre 源（origin）配置'))
  }
  return officialConnect(frame, {
    origin,
    timeoutMs: options.timeoutMs ?? CONNECT_TIMEOUT_MS,
    requestTimeoutMs: options.requestTimeoutMs ?? 20000
  })
}

/**
 * 订阅地图事件并返回取消函数；组件卸载时务必调用，避免监听泄漏。
 *
 * @param {object} client 官方客户端
 * @param {string} type 事件名，如 selectionChanged / featuresChanged / ready
 * @param {Function} handler 回调
 * @returns {Function} 取消订阅函数
 */
export function subscribe(client, type, handler) {
  if (!client || typeof client.on !== 'function') {
    return () => {}
  }
  return client.on(type, handler)
}
