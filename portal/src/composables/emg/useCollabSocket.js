import { ref } from 'vue'

/**
 * 协同连接内核（详设 §7.3 表 7-3 六态机）。
 *
 * <h3>状态</h3>
 * <p>idle → connecting → backfilling → connected；失败进 reconnecting（指数退避）；
 * 主动退出或收到 ROOM_CLOSE 进 closed（终态）。</p>
 *
 * <h3>为什么把「壳」抽出来（createSocket / fetchEvents 可注入）</h3>
 * <p>六态机与序号规则是纯逻辑，最容易写错（重复补拉、乱序回退、退避死循环）。
 * 用可注入的 socket 与补拉函数，单测就能在 Node 里跑完所有迁移，
 * 不需要浏览器、不需要真后端；组件只负责传真实依赖。</p>
 *
 * <h3>与文档的一处偏差：SSE 换成了轮询</h3>
 * <p>表 7-3 的「连续失败 3 次 → 切换 SSE 通道」在本期没有落地：后端只提供 REST 补拉
 * （GET /api/emg/room/{roomNo}/events），没有 SSE 端点。这里在连续失败 3 次后
 * 转入轮询模式（每 3 秒按 lastSeq 补拉一次），行为效果相同（断线仍能持续追赶），
 * 但协议不同。等后端补 SSE 时只需替换 pollOnce 的实现，状态机不用改。</p>
 */

export const CONN_STATES = Object.freeze({
  IDLE: 'idle',
  CONNECTING: 'connecting',
  BACKFILLING: 'backfilling',
  CONNECTED: 'connected',
  RECONNECTING: 'reconnecting',
  CLOSED: 'closed'
})

/** 补拉单页条数（服务端上限 1000） */
const BACKFILL_LIMIT = 1000

/**
 * 创建协同连接。
 *
 * @param {object} options
 * @param {Function} options.resolveUrl ({roomNo, token, clientId, lastSeq}) => ws 地址
 * @param {Function} options.fetchEvents (roomNo, afterSeq, limit) => Promise<{events,nextAfterSeq,maxSeq,hasMore}>
 * @param {Function} options.dispatch (envelope) => void 消息分发
 * @param {Function} [options.getToken] 取当前令牌
 * @param {Function} [options.createSocket] (url) => WebSocket 兼容对象（单测注入）
 * @param {number} [options.initialSeq] 初始进度
 * @param {number} [options.backoffBaseMs] 退避基数
 * @param {number} [options.maxBackoffMs] 退避上限
 * @param {number} [options.maxFailures] 转轮询的失败阈值
 * @param {number} [options.heartbeatMs] 心跳间隔
 * @param {number} [options.heartbeatTimeoutMs] 心跳超时
 * @param {number} [options.pollIntervalMs] 轮询间隔
 * @returns {object} 控制器
 */
export function useCollabSocket(options) {
  const {
    roomNo,
    clientId,
    resolveUrl,
    fetchEvents,
    dispatch = () => {},
    getToken = () => '',
    createSocket = (url) => new WebSocket(url),
    initialSeq = 0,
    backoffBaseMs = 1000,
    maxBackoffMs = 16000,
    maxFailures = 3,
    heartbeatMs = 25000,
    heartbeatTimeoutMs = 60000,
    pollIntervalMs = 3000
  } = options

  /** 连接状态 */
  const state = ref(CONN_STATES.IDLE)
  /** 已应用的最后一个序号 */
  const lastSeq = ref(Number(initialSeq) || 0)
  /** 传输模式：ws / polling */
  const mode = ref('ws')
  /** 最近一次错误（UI 展示用） */
  const error = ref('')

  /** 乱序缓冲：seq → envelope */
  const buffer = new Map()
  let socket = null
  let failures = 0
  let retryTimer = 0
  let heartbeatTimer = 0
  let pollTimer = 0
  let lastPongAt = 0
  let disposed = false

  /** 清定时器（反复调用安全） */
  function clearTimers() {
    clearTimeout(retryTimer)
    clearInterval(heartbeatTimer)
    clearInterval(pollTimer)
    retryTimer = 0
    heartbeatTimer = 0
    pollTimer = 0
  }

  /** 关闭底层连接（不改变状态，调用方负责迁移） */
  function closeSocket() {
    if (!socket) return
    try {
      socket.onopen = null
      socket.onmessage = null
      socket.onerror = null
      socket.onclose = null
      socket.close()
    } catch (e) {
      // 已关闭的连接再 close 会抛，忽略
    }
    socket = null
  }

  /**
   * 启动连接。
   *
   * <p>只允许从 idle / closed 启动；重复调用（例如组件重挂）直接返回，
   * 避免同一房间开出两条连接、序号各走各的。</p>
   */
  function start() {
    if (disposed) return
    if (state.value === CONN_STATES.CONNECTING || state.value === CONN_STATES.BACKFILLING || state.value === CONN_STATES.CONNECTED) {
      return
    }
    if (!roomNo) return
    connect()
  }

  /** 发起一次握手 */
  function connect() {
    if (disposed) return
    state.value = CONN_STATES.CONNECTING
    error.value = ''
    let url
    try {
      url = resolveUrl({
        roomNo,
        token: getToken(),
        clientId,
        lastSeq: lastSeq.value
      })
    } catch (e) {
      handleFailure('实时通道地址生成失败：' + messageOf(e))
      return
    }
    if (!url) {
      handleFailure('实时通道地址为空')
      return
    }
    let ws
    try {
      ws = createSocket(url)
    } catch (e) {
      handleFailure('实时通道建立失败：' + messageOf(e))
      return
    }
    socket = ws
    lastPongAt = Date.now()
    ws.onopen = () => {
      // 握手成功不等于可写：等 ROOM_STATE 决定是否需要补拉
      lastPongAt = Date.now()
      startHeartbeat()
    }
    ws.onmessage = (event) => {
      lastPongAt = Date.now()
      handleMessage(event?.data)
    }
    ws.onerror = () => {
      // onerror 之后浏览器还会给 onclose，这里只记录，迁移交给 onclose
      error.value = '实时通道异常'
    }
    ws.onclose = (event) => {
      if (disposed || state.value === CONN_STATES.CLOSED) return
      // 服务端因房间关闭/被踢而断开时，close 事件带 reason，迁移到 closed 而不是重连
      const reason = String(event?.reason || '')
      if (/closed|close|kicked|removed|关闭|踢/i.test(reason)) {
        close(reason)
        return
      }
      handleFailure('连接已断开')
    }
  }

  /**
   * 处理一条原始消息（JSON 字符串或对象）。
   *
   * @param {string|object} raw 原始数据
   */
  function handleMessage(raw) {
    let envelope = raw
    if (typeof raw === 'string') {
      try {
        envelope = JSON.parse(raw)
      } catch (e) {
        return
      }
    }
    if (!envelope || !envelope.type) return

    if (envelope.type === 'PONG') {
      lastPongAt = Date.now()
      return
    }

    if (envelope.type === 'ROOM_STATE') {
      dispatch(envelope)
      const maxSeq = Number(envelope.payload?.maxSeq ?? 0)
      if (Number.isFinite(maxSeq) && maxSeq > lastSeq.value) {
        startBackfill()
      } else {
        becomeConnected()
      }
      return
    }

    const seq = Number(envelope.seq)
    // 无序号的消息（CURSOR 等瞬时消息）不参与去重
    if (!Number.isFinite(seq) || seq <= 0) {
      dispatch(envelope)
      return
    }
    if (seq <= lastSeq.value) return // 重复到达，丢弃
    if (seq === lastSeq.value + 1) {
      apply(envelope)
      drainBuffer()
      return
    }
    // 序号跳跃：先入缓冲并发起补拉，补拉完成后按序应用
    buffer.set(seq, envelope)
    if (state.value !== CONN_STATES.BACKFILLING) {
      startBackfill()
    }
  }

  /** 应用一条已确认顺序正确的消息 */
  function apply(envelope) {
    dispatch(envelope)
    lastSeq.value = Number(envelope.seq)
  }

  /** 从缓冲中连续取出 lastSeq+1 的消息 */
  function drainBuffer() {
    let next = buffer.get(lastSeq.value + 1)
    while (next) {
      buffer.delete(lastSeq.value + 1)
      apply(next)
      next = buffer.get(lastSeq.value + 1)
    }
    // 缓冲里可能残留已被补拉覆盖的旧序号，清掉避免内存增长
    for (const seq of [...buffer.keys()]) {
      if (seq <= lastSeq.value) buffer.delete(seq)
    }
  }

  /** 补拉并应用缺口，完成后转 connected */
  async function startBackfill() {
    if (disposed) return
    state.value = CONN_STATES.BACKFILLING
    try {
      let after = lastSeq.value
      for (let guard = 0; guard < 100; guard++) {
        const page = await fetchEvents(roomNo, after, BACKFILL_LIMIT)
        const events = page?.events || (Array.isArray(page) ? page : [])
        for (const envelope of events) {
          const seq = Number(envelope?.seq)
          if (!Number.isFinite(seq) || seq <= lastSeq.value) continue
          if (seq === lastSeq.value + 1) {
            apply(envelope)
          } else {
            buffer.set(seq, envelope)
          }
        }
        drainBuffer()
        const nextAfter = Number(page?.nextAfterSeq)
        const hasMore = page?.hasMore === true || events.length >= BACKFILL_LIMIT
        if (hasMore && Number.isFinite(nextAfter) && nextAfter > after) {
          after = nextAfter
          continue
        }
        break
      }
      becomeConnected()
    } catch (e) {
      handleFailure('补拉失败：' + messageOf(e))
    }
  }

  /** 转已连接：清缓冲、开心跳、重置失败计数 */
  function becomeConnected() {
    failures = 0
    mode.value = 'ws'
    state.value = CONN_STATES.CONNECTED
    drainBuffer()
    startHeartbeat()
  }

  /** 心跳：定时 PING，超时视为断线 */
  function startHeartbeat() {
    clearInterval(heartbeatTimer)
    heartbeatTimer = setInterval(() => {
      if (disposed || state.value === CONN_STATES.CLOSED) return
      if (Date.now() - lastPongAt > heartbeatTimeoutMs) {
        closeSocket()
        handleFailure('心跳超时')
        return
      }
      send('PING', { clientTime: Date.now() })
    }, heartbeatMs)
  }

  /**
   * 失败处理：累计失败次数、按退避重连，超过阈值转轮询。
   *
   * @param {string} reason 失败原因
   */
  function handleFailure(reason) {
    if (disposed || state.value === CONN_STATES.CLOSED) return
    error.value = reason || '连接失败'
    failures += 1
    closeSocket()
    clearInterval(heartbeatTimer)
    heartbeatTimer = 0
    if (failures >= maxFailures) {
      startPolling()
      return
    }
    state.value = CONN_STATES.RECONNECTING
    // 指数退避：1s、2s、4s…封顶 maxBackoffMs；不做随机抖动，便于排障与测试
    const delay = Math.min(maxBackoffMs, backoffBaseMs * Math.pow(2, failures - 1))
    clearTimeout(retryTimer)
    retryTimer = setTimeout(() => {
      if (disposed || state.value === CONN_STATES.CLOSED) return
      connect()
    }, delay)
  }

  /**
   * 轮询降级（替代文档里的 SSE 通道）。
   *
   * <p>每 pollIntervalMs 拉一次 lastSeq 之后的事件；与实时流共用同一信封，
   * 因此 apply 逻辑完全复用。失败不额外计数——轮询本身就是兜底，
   * 下一次 tick 会再试。</p>
   */
  function startPolling() {
    mode.value = 'polling'
    // 表 7-3：重连等待 + 连续失败达 3 次 → 补拉中（这里以补拉态表示轮询追赶）
    state.value = CONN_STATES.BACKFILLING
    clearInterval(pollTimer)
    pollTimer = setInterval(() => {
      if (disposed || state.value === CONN_STATES.CLOSED) return
      pollOnce()
    }, pollIntervalMs)
    pollOnce()
  }

  /** 轮询一次 */
  async function pollOnce() {
    try {
      const page = await fetchEvents(roomNo, lastSeq.value, BACKFILL_LIMIT)
      const events = page?.events || (Array.isArray(page) ? page : [])
      for (const envelope of events) {
        const seq = Number(envelope?.seq)
        if (Number.isFinite(seq) && seq === lastSeq.value + 1) apply(envelope)
      }
      drainBuffer()
      error.value = ''
    } catch (e) {
      error.value = '轮询补拉失败：' + messageOf(e)
    }
  }

  /**
   * 发送一条上行消息。
   *
   * <p>只允许 PING / CURSOR / PLOT_VISIBLE / PLOT_LOCK（服务端按方向校验，
   * 其它类型会被计协议错误），因此这里不做类型白名单之外的扩展。</p>
   *
   * @param {string} type 消息类型
   * @param {object} payload 载荷
   * @returns {boolean} 是否发出
   */
  function send(type, payload) {
    if (!socket || socket.readyState !== 1) return false
    try {
      socket.send(JSON.stringify({
        v: 1,
        type,
        seq: 0,
        ts: Date.now(),
        roomNo,
        from: clientId,
        payload: payload || {}
      }))
      return true
    } catch (e) {
      return false
    }
  }

  /**
   * 主动关闭（终态）。
   *
   * @param {string} [reason] 关闭原因
   */
  function close(reason) {
    state.value = CONN_STATES.CLOSED
    error.value = reason || ''
    clearTimers()
    closeSocket()
  }

  /** 释放资源（组件卸载时调用；与 close 的区别是不改状态，便于重挂） */
  function dispose() {
    disposed = true
    clearTimers()
    closeSocket()
    buffer.clear()
  }

  // 生命周期由调用方负责（组件在 onBeforeUnmount 里调 dispose）：
  // 组合式函数可能在组件外被调用（单测、脚本），自己注册钩子会告警且静默失效。

  return {
    state,
    lastSeq,
    mode,
    error,
    failures: () => failures,
    start,
    close,
    dispose,
    send,
    handleMessage
  }
}

/** 提取错误信息（Error / string / 其它） */
function messageOf(error) {
  if (!error) return '未知错误'
  if (typeof error === 'string') return error
  return error.message || String(error)
}