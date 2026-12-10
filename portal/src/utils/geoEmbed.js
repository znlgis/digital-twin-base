import { connect as officialConnect } from '@geolibre/embed'

/**
 * GeoLibre iframe 连接封装（门户侧唯一的地图通信入口）。
 *
 * 为什么单独成文件：
 *   1. 原先 components/map/embedClient.js 与 MapFrame.vue 各自持有连接细节，
 *      与 ruoyi-ui 的副本逐渐漂移；这里只保留一处协议适配，组件只调函数。
 *   2. 等待 iframe load 的逻辑是纯函数，可以脱离浏览器做单元测试。
 *
 * 协议版本：GeoLibre 3.13.0 的 embed API 为 v2（EMBED_API_VERSION = 2），
 * away 消息需带 { v: 2, source: 'geolibre' }，官方包已封装。
 */

/**
 * 连接超时：GeoLibre 首屏含 Cesium 资源，冷启动实测 15–25 秒。
 * 取 60 秒：实测有机器在 30 秒处偶发 ready 抖动（服务端已渲染但 ready 消息晚到），
 * 30 秒会让用户看到「连接失败」而地图其实正在启动。
 */
const CONNECT_TIMEOUT_MS = 60000

/** 单条命令超时 */
const REQUEST_TIMEOUT_MS = 20000

/**
 * 等待 iframe 的 load 事件。
 *
 * GeoLibre 的 embed API 在渲染引擎就绪后才响应 ready；onMounted 时 iframe 仍是
 * about:blank，此时握手只能靠单次 ping 撞运气。先等 load 再 connect。
 *
 * @param {HTMLIFrameElement|null} frame iframe 元素
 * @param {number} [timeoutMs] 超时毫秒
 * @param {object} [win] 窗口对象（测试注入）
 * @returns {Promise<void>} load 或已在加载中即完成
 */
export function waitForFrameLoad(frame, timeoutMs = 60000, win = typeof window !== 'undefined' ? window : null) {
  return new Promise((resolve, reject) => {
    if (!frame) {
      reject(new Error('iframe 元素未就绪'))
      return
    }
    let settled = false
    const cleanup = () => {
      try {
        frame.removeEventListener('load', onLoad)
      } catch (e) {
        // 元素已卸载，忽略
      }
      if (win) {
        win.clearTimeout(timer)
      }
    }
    const done = (fn, arg) => {
      if (settled) return
      settled = true
      cleanup()
      fn(arg)
    }
    const onLoad = () => done(resolve)
    const timer = win
      ? win.setTimeout(() => done(reject, new Error('地图应用加载超时')), timeoutMs)
      : setTimeout(() => done(reject, new Error('地图应用加载超时')), timeoutMs)
    frame.addEventListener('load', onLoad)
    // 监听绑定前可能已完成加载
    try {
      if (frame.contentWindow && frame.contentWindow.location.href !== 'about:blank') {
        done(resolve)
      }
    } catch (e) {
      // 跨源访问 contentWindow.location 会抛错，此时只能等 load
    }
  })
}

/**
 * 连接 iframe 中的 GeoLibre。
 *
 * @param {HTMLIFrameElement} frame iframe
 * @param {string} origin GeoLibre 的源（与 embedOrigins 白名单一致）
 * @param {object} [options] 覆盖项
 * @returns {Promise<object>} 官方 GeoLibreEmbedClient
 */
export function connectMap(frame, origin, options = {}) {
  if (!frame) {
    return Promise.reject(new Error('iframe 元素未就绪'))
  }
  if (!origin) {
    return Promise.reject(new Error('缺少 GeoLibre 源（origin）配置'))
  }
  return officialConnect(frame, {
    origin,
    timeoutMs: options.timeoutMs ?? CONNECT_TIMEOUT_MS,
    requestTimeoutMs: options.requestTimeoutMs ?? REQUEST_TIMEOUT_MS
  })
}

/**
 * 订阅地图事件并返回取消函数。
 *
 * @param {object} client 地图客户端
 * @param {string} type 事件名
 * @param {Function} handler 回调
 * @returns {Function} 取消订阅
 */
export function subscribe(client, type, handler) {
  if (!client || typeof client.on !== 'function') {
    return () => {}
  }
  return client.on(type, handler)
}

/**
 * 把后端返回的服务地址补成绝对 URL，并保留 MVT 模板占位符。
 *
 * 两个坑都在真实联调里踩过：
 *   1. embed.addData 只接受 http(s) 绝对地址，相对路径会被直接拒绝；
 *   2. 不能用 new URL(raw, origin).toString()，它会把 {z}/{x}/{y} 编码成
 *      %7Bz%7D，地图端认不出占位符，请求会真的去取 %7Bz%7D 并 404。
 *
 * @param {string} raw 原始地址
 * @param {string} origin 当前源
 * @returns {string} 绝对地址
 */
export function toAbsoluteTileUrl(raw, origin) {
  if (typeof raw !== 'string' || !raw.trim()) {
    return ''
  }
  const value = raw.trim()
  if (/^https?:\/\//i.test(value)) {
    return value
  }
  const base = String(origin || '').replace(/\/+$/, '')
  return base + (value.startsWith('/') ? value : '/' + value)
}
