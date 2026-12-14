import { defineStore } from 'pinia'

/**
 * 房间 store（协同会话的单一数据源）。
 *
 * <p>只允许 useCollabSocket 的分发器与页面初始化调用 action；视图一律只读。
 * 这样做是为了让「状态为什么变成这样」可以追到一条消息或一次接口调用，
 * 而不是某个组件里随手写的赋值（§7.1 单向数据流）。</p>
 */
export const useEmgRoomStore = defineStore('emg-room', {
  state: () => ({
    /** 房间号 */
    roomNo: '',
    /** 房间详情（E102 出参） */
    detail: null,
    /** 当前用户在该房间的权限档：VIEW / PLOT / EDIT */
    myPerm: 'VIEW',
    /** 连接状态：idle / connecting / backfilling / connected / reconnecting / closed */
    connection: 'idle',
    /** 已应用的最后一个事件序号（补拉起点） */
    lastSeq: 0,
    /** 服务端当前最大序号（ROOM_STATE 下发） */
    maxSeq: 0,
    /** 关闭原因（收到 ROOM_CLOSE 后展示） */
    closedReason: '',
    /** 顶部提示（成员加入/离开等瞬态信息） */
    notices: []
  }),
  getters: {
    /** 是否可标绘（PLOT 及以上） */
    canPlot: (state) => state.myPerm === 'PLOT' || state.myPerm === 'EDIT',
    /** 是否可编辑他人图形（EDIT） */
    canEdit: (state) => state.myPerm === 'EDIT',
    /** 只读态：回放中或权限不足 */
    readOnly: (state) => state.myPerm === 'VIEW' || state.connection === 'closed'
  },
  actions: {
    /** 初始化房间基本信息（进入房间时调用一次） */
    initRoom({ roomNo, detail, myPerm }) {
      this.roomNo = roomNo
      this.detail = detail || null
      this.myPerm = myPerm || detail?.myPerm || 'VIEW'
      this.closedReason = ''
      this.notices = []
    },
    /**
     * 应用 ROOM_STATE。
     *
     * <p>为什么这里重置 lastSeq：ROOM_STATE 携带服务端真实 maxSeq，
     * 客户端此前记录的 lastSeq 可能来自旧连接（Redis 丢序号后服务端会回退），
     * 以服务端为准才不会出现「永远补拉」或「永远缺一段」。</p>
     */
    applyRoomState(payload) {
      const data = payload || {}
      if (data.permission || data.perm) this.myPerm = data.permission || data.perm
      if (data.onlineCount != null) this.onlineCount = data.onlineCount
      if (data.maxSeq != null) {
        this.maxSeq = Number(data.maxSeq)
        this.lastSeq = Number(data.maxSeq)
      }
      if (data.roomStatus) this.roomStatus = data.roomStatus
    },
    setConnection(connection) {
      this.connection = connection
    },
    setPerm(perm) {
      if (perm) this.myPerm = perm
    },
    /**
     * 推进 lastSeq。
     *
     * <p>只增不减：补拉与实时流可能交错到达同一个序号，
     * 用 Math.max 避免一次乱序把进度回退导致重复补拉。</p>
     */
    advanceSeq(seq) {
      const value = Number(seq)
      if (Number.isFinite(value) && value > this.lastSeq) {
        this.lastSeq = value
      }
    },
    setMaxSeq(seq) {
      const value = Number(seq)
      if (Number.isFinite(value)) this.maxSeq = Math.max(this.maxSeq, value)
    },
    pushNotice(text) {
      if (!text) return
      this.notices.push({ text, at: Date.now() })
      // 只保留最近 5 条：顶部 toast 是瞬态信息，攒多了会盖住地图
      if (this.notices.length > 5) this.notices.shift()
    },
    close(reason) {
      this.connection = 'closed'
      this.closedReason = reason || '房间已关闭'
    },
    reset() {
      this.roomNo = ''
      this.detail = null
      this.myPerm = 'VIEW'
      this.connection = 'idle'
      this.lastSeq = 0
      this.maxSeq = 0
      this.closedReason = ''
      this.notices = []
    }
  }
})

export default useEmgRoomStore
