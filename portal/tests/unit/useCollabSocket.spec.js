import { describe, expect, it, beforeEach, afterEach, vi } from 'vitest'
import { createDispatcher } from '@/composables/emg/dispatch'
import { useCollabSocket, CONN_STATES } from '@/composables/emg/useCollabSocket'

/**
 * 协同内核契约（§7.3 表 7-3 / 表 7-4）。
 *
 * <p>六态机与序号规则是「静默失效」的重灾区：写错了页面照样能画，
 * 只是偶尔少一条图形或永远停在连接中。这里用可注入的 socket 与补拉函数，
 * 在 Node 里把迁移、去重、乱序、退避、降级全部跑一遍。</p>
 */

/** 假 socket：记录发送内容，暴露 emit/close 供测试驱动 */
class FakeSocket {
  constructor(url) {
    this.url = url
    this.readyState = 0
    this.sent = []
    FakeSocket.instances.push(this)
  }

  send(data) {
    this.sent.push(JSON.parse(data))
  }

  close() {
    this.readyState = 3
  }

  /** 模拟握手成功 */
  open() {
    this.readyState = 1
    this.onopen && this.onopen({})
  }

  /** 模拟收到服务端消息 */
  emit(envelope) {
    this.onmessage && this.onmessage({ data: JSON.stringify(envelope) })
  }

  /** 模拟连接断开 */
  serverClose(reason = '') {
    this.readyState = 3
    this.onclose && this.onclose({ reason })
  }
}
FakeSocket.instances = []

/** 构造一个最小 socket 控制器 */
function makeSocket(overrides = {}) {
  const dispatched = []
  const errors = []
  const socket = useCollabSocket({
    roomNo: 'R001',
    clientId: 'client-0001',
    resolveUrl: ({ lastSeq }) => 'ws://test/room/R001?lastSeq=' + lastSeq,
    fetchEvents: vi.fn(async () => ({ events: [], nextAfterSeq: 0, maxSeq: 0, hasMore: false })),
    dispatch: (envelope) => dispatched.push(envelope),
    createSocket: (url) => new FakeSocket(url),
    backoffBaseMs: 100,
    maxBackoffMs: 1000,
    heartbeatMs: 1000,
    heartbeatTimeoutMs: 5000,
    pollIntervalMs: 100,
    ...overrides
  })
  return { socket, dispatched, errors }
}

/** 让挂起的 Promise 链跑完 */
async function flush() {
  for (let i = 0; i < 20; i++) {
    await Promise.resolve()
  }
}

beforeEach(() => {
  FakeSocket.instances = []
  vi.useFakeTimers()
})

afterEach(() => {
  vi.useRealTimers()
})

describe('useCollabSocket: 状态迁移', () => {
  it('start 进入 connecting 并握手携带 lastSeq', () => {
    const { socket } = makeSocket({ initialSeq: 7 })
    expect(socket.state.value).toBe(CONN_STATES.IDLE)
    socket.start()
    expect(socket.state.value).toBe(CONN_STATES.CONNECTING)
    expect(FakeSocket.instances).toHaveLength(1)
    expect(FakeSocket.instances[0].url).toContain('lastSeq=7')
  })

  it('ROOM_STATE 序号无缺口 → connected；有缺口 → backfilling 并补齐', async () => {
    const fetchEvents = vi.fn(async () => ({
      events: [{ type: 'PLOT_ADD', seq: 1, payload: {} }, { type: 'PLOT_ADD', seq: 2, payload: {} }],
      nextAfterSeq: 2,
      maxSeq: 2,
      hasMore: false
    }))
    const { socket, dispatched } = makeSocket({ fetchEvents })
    socket.start()
    const ws = FakeSocket.instances[0]
    ws.open()
    ws.emit({ type: 'ROOM_STATE', seq: 3, payload: { maxSeq: 2 } })
    await flush()
    expect(fetchEvents).toHaveBeenCalled()
    expect(socket.state.value).toBe(CONN_STATES.CONNECTED)
    expect(socket.lastSeq.value).toBe(2)
    expect(dispatched.filter((e) => e.type === 'PLOT_ADD')).toHaveLength(2)
  })

  it('ROOM_STATE 序号已对齐 → 直接 connected，不补拉', async () => {
    const fetchEvents = vi.fn(async () => ({ events: [] }))
    const { socket } = makeSocket({ fetchEvents })
    socket.start()
    FakeSocket.instances[0].open()
    FakeSocket.instances[0].emit({ type: 'ROOM_STATE', seq: 3, payload: { maxSeq: 0 } })
    await flush()
    expect(fetchEvents).not.toHaveBeenCalled()
    expect(socket.state.value).toBe(CONN_STATES.CONNECTED)
  })
})

describe('useCollabSocket: 序号规则（§7.3）', () => {
  it('重复序号丢弃，连续序号应用', () => {
    const { socket, dispatched } = makeSocket()
    socket.start()
    const ws = FakeSocket.instances[0]
    ws.open()
    ws.emit({ type: 'ROOM_STATE', seq: 0, payload: { maxSeq: 0 } })
    ws.emit({ type: 'PLOT_ADD', seq: 1, payload: { plot: { plotId: 'a' } } })
    ws.emit({ type: 'PLOT_ADD', seq: 1, payload: { plot: { plotId: 'a' } } })
    ws.emit({ type: 'PLOT_UPDATE', seq: 2, payload: { plotId: 'a' } })
    const plotEvents = dispatched.filter((e) => e.type !== 'ROOM_STATE')
    expect(plotEvents.map((e) => e.seq)).toEqual([1, 2])
  })

  it('序号跳跃：先入缓冲并发补拉，补拉后按序应用', async () => {
    const fetchEvents = vi.fn(async () => ({
      events: [{ type: 'PLOT_ADD', seq: 2, payload: { plot: { plotId: 'b' } } }],
      nextAfterSeq: 2,
      maxSeq: 2,
      hasMore: false
    }))
    const { socket, dispatched } = makeSocket({ fetchEvents, initialSeq: 1 })
    socket.start()
    const ws = FakeSocket.instances[0]
    ws.open()
    // 先到 3（1+1=2 缺失），等待补拉
    ws.emit({ type: 'PLOT_ADD', seq: 3, payload: { plot: { plotId: 'c' } } })
    await flush()
    const seqs = dispatched.filter((e) => e.type === 'PLOT_ADD').map((e) => e.seq)
    expect(seqs).toEqual([2, 3])
  })
})

describe('useCollabSocket: 失败与降级', () => {
  it('连续失败达阈值后转轮询（替代 SSE）', async () => {
    const fetchEvents = vi.fn(async () => ({ events: [], maxSeq: 0, hasMore: false }))
    const { socket } = makeSocket({ fetchEvents, maxFailures: 2 })
    socket.start()
    FakeSocket.instances[0].serverClose()
    expect(socket.state.value).toBe(CONN_STATES.RECONNECTING)
    await vi.advanceTimersByTimeAsync(200)
    expect(FakeSocket.instances.length).toBeGreaterThanOrEqual(2)
    FakeSocket.instances[1].serverClose()
    await vi.advanceTimersByTimeAsync(10)
    expect(socket.mode.value).toBe('polling')
    expect(socket.state.value).toBe(CONN_STATES.BACKFILLING)
    expect(fetchEvents).toHaveBeenCalled()
  })

  it('服务端以关闭原因断开时进入终态 closed，不再重连', () => {
    const { socket } = makeSocket()
    socket.start()
    FakeSocket.instances[0].serverClose('房间已关闭')
    expect(socket.state.value).toBe(CONN_STATES.CLOSED)
    const count = FakeSocket.instances.length
    vi.advanceTimersByTime(5000)
    expect(FakeSocket.instances.length).toBe(count)
  })

  it('连接关闭后不再重连，定时器被清理', () => {
    const { socket } = makeSocket()
    socket.start()
    socket.close('主动退出')
    expect(socket.state.value).toBe(CONN_STATES.CLOSED)
    const count = FakeSocket.instances.length
    vi.advanceTimersByTime(5000)
    expect(FakeSocket.instances.length).toBe(count)
  })
})

describe('useCollabSocket: 上行发送', () => {
  it('连接未就绪时 send 返回 false；就绪后带 v/type/seq/from', () => {
    const { socket } = makeSocket()
    socket.start()
    const ws = FakeSocket.instances[0]
    expect(socket.send('CURSOR', { x: 1, y: 2 })).toBe(false)
    ws.open()
    expect(socket.send('CURSOR', { x: 1, y: 2 })).toBe(true)
    const sent = ws.sent[ws.sent.length - 1]
    expect(sent).toMatchObject({ v: 1, type: 'CURSOR', seq: 0, from: 'client-0001' })
    expect(sent.payload).toEqual({ x: 1, y: 2 })
  })

  it('心跳超时触发断线重连', async () => {
    const { socket } = makeSocket({ heartbeatMs: 100, heartbeatTimeoutMs: 50 })
    socket.start()
    FakeSocket.instances[0].open()
    FakeSocket.instances[0].emit({ type: 'ROOM_STATE', seq: 0, payload: { maxSeq: 0 } })
    await flush()
    expect(socket.state.value).toBe(CONN_STATES.CONNECTED)
    // 静默超过超时阈值：心跳失败 → 重连等待 → 退避到期重新握手（connecting）
    await vi.advanceTimersByTimeAsync(120)
    expect(socket.state.value).toBe(CONN_STATES.RECONNECTING)
    // 退避 100ms 后重新握手
    await vi.advanceTimersByTimeAsync(150)
    expect(FakeSocket.instances.length).toBeGreaterThan(1)
  })
})

describe('dispatch 消息分发（表 7-4）', () => {
  function makeStores() {
    const room = {
      applied: [],
      notices: [],
      applyRoomState(p) { this.applied.push(['state', p]) },
      pushNotice(t) { this.notices.push(t) },
      setPerm(p) { this.perm = p },
      close(reason) { this.closed = reason }
    }
    const plot = {
      calls: [],
      upsert(p) { this.calls.push(['upsert', p.plotId]) },
      patch(id, patch, v) { this.calls.push(['patch', id, patch, v]) },
      remove(id) { this.calls.push(['remove', id]) },
      setVisible(id, v) { this.calls.push(['visible', id, v]) },
      setLocked(id, v) { this.calls.push(['locked', id, v]) },
      setZindex(items) { this.calls.push(['zindex', items.length]) },
      setActions(id, list) { this.calls.push(['actions', id, list.length]) }
    }
    const member = {
      calls: [],
      cursors: {},
      upsert(m) { this.calls.push(['upsert', m.userId]) },
      markLeft(id) { this.calls.push(['left', id]) },
      updatePerm(id, p) { this.calls.push(['perm', id, p]) },
      setCursor(c) { this.cursors[c.userId] = c }
    }
    return { room, plot, member }
  }

  it('13 类消息各自落到正确的 store action', () => {
    const { room, plot, member } = makeStores()
    const { dispatch } = createDispatcher({ roomStore: room, plotStore: plot, memberStore: member })
    dispatch({ type: 'MEMBER_JOIN', payload: { userId: 1, userName: '张三' } })
    dispatch({ type: 'MEMBER_LEAVE', payload: { userId: 1 } })
    dispatch({ type: 'MEMBER_PERM', payload: { userId: 1, perm: 'EDIT', selfUserId: 1 } })
    dispatch({ type: 'PLOT_ADD', payload: { plot: { plotId: 'p1' } } })
    dispatch({ type: 'PLOT_UPDATE', payload: { plotId: 'p1', patch: { zindex: 2 }, versionNo: 3 } })
    dispatch({ type: 'PLOT_DELETE', payload: { plotId: 'p1' } })
    dispatch({ type: 'PLOT_VISIBLE', payload: { plotId: 'p1', visible: false } })
    dispatch({ type: 'PLOT_LOCK', payload: { plotId: 'p1', locked: true } })
    dispatch({ type: 'PLOT_ZINDEX', payload: { items: [{ plotId: 'p1', zindex: 9 }] } })
    dispatch({ type: 'PLOT_ACTION', payload: { plotId: 'p1', bindings: [{}] } })
    dispatch({ type: 'PLOT_CARD', payload: { plotId: 'p1', cardTplId: 8 } })
    dispatch({ type: 'CURSOR', payload: { userId: 2, x: 1, y: 2 } })
    dispatch({ type: 'ROOM_CLOSE', payload: { reason: '事件结束' } })

    expect(member.calls).toEqual([['upsert', 1], ['left', 1], ['perm', 1, 'EDIT']])
    expect(plot.calls).toContainEqual(['upsert', 'p1'])
    expect(plot.calls).toContainEqual(['patch', 'p1', { zindex: 2 }, 3])
    expect(plot.calls).toContainEqual(['visible', 'p1', false])
    expect(plot.calls).toContainEqual(['locked', 'p1', true])
    expect(plot.calls).toContainEqual(['zindex', 1])
    expect(room.notices).toHaveLength(2)
    expect(member.cursors[2]).toMatchObject({ x: 1, y: 2 })
    expect(room.closed).toBe('事件结束')
  })

  it('未知类型被忽略并计数', () => {
    const { room, plot, member } = makeStores()
    const { dispatch, unknown } = createDispatcher({ roomStore: room, plotStore: plot, memberStore: member })
    expect(dispatch({ type: 'FUTURE_TYPE', payload: {} })).toBe('unknown')
    expect(unknown.count).toBe(1)
    expect(unknown.types.FUTURE_TYPE).toBe(1)
  })

  it('本人权限降级立即切换只读态', () => {
    const { room, plot, member } = makeStores()
    const { dispatch } = createDispatcher({ roomStore: room, plotStore: plot, memberStore: member })
    dispatch({ type: 'MEMBER_PERM', payload: { userId: 5, perm: 'VIEW', selfUserId: 5 } })
    expect(room.perm).toBe('VIEW')
  })
})