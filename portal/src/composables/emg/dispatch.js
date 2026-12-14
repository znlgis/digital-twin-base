import { useEmgRoomStore } from '@/stores/emg/room'
import { useEmgPlotStore } from '@/stores/emg/plot'
import { useEmgMemberStore } from '@/stores/emg/member'

/**
 * 实时消息分发器（§7.3 表 7-4）。
 *
 * <p>消息 → store action 的映射集中在这个纯函数里，而不是散落在各组件：
 * 表 7-4 一共 13 类消息，每一类都要同时更新 store 与本地副作用
 * （顶部提示、清理游标、重启动画队列）；分散写会让「同一消息在 A 组件与 B 组件
 * 处理不一致」成为必然。</p>
 *
 * <p>函数只依赖传入的 stores，不自己 create，这样单测里可以用普通对象替换。</p>
 */

export function createDispatcher({
  roomStore = useEmgRoomStore(),
  plotStore = useEmgPlotStore(),
  memberStore = useEmgMemberStore()
} = {}) {
  /** 未知类型计数（§14.4「旧客户端收到未知类型时忽略并计数」） */
  const unknown = { count: 0, types: {} }

  /**
   * 分发一条信封。
   *
   * @param {object} envelope { type, seq, ts, payload }
   * @returns {string} 处理结果：applied / ignored / unknown
   */
  function dispatch(envelope) {
    if (!envelope || !envelope.type) return 'ignored'
    const payload = envelope.payload || {}
    switch (envelope.type) {
      case 'ROOM_STATE':
        roomStore.applyRoomState(payload)
        if (payload.onlineCount != null && memberStore) {
          memberStore.onlineCount = Number(payload.onlineCount)
        }
        return 'applied'

      case 'MEMBER_JOIN':
        memberStore.upsert({ ...payload, online: true })
        roomStore.pushNotice((payload.userName || '成员') + ' 加入了房间')
        return 'applied'

      case 'MEMBER_LEAVE':
        memberStore.markLeft(payload.userId, payload.reason)
        roomStore.pushNotice((payload.userName || '成员') + ' 离开了房间')
        return 'applied'

      case 'MEMBER_PERM':
        memberStore.updatePerm(payload.userId, payload.perm)
        // 权限变更若是本人，立即切换只读态（§5.3「降级立即生效」）
        if (String(payload.userId) === String(payload.selfUserId)) {
          roomStore.setPerm(payload.perm)
        }
        return 'applied'

      case 'PLOT_ADD':
        plotStore.upsert(payload.plot)
        return 'applied'

      case 'PLOT_UPDATE':
        plotStore.patch(payload.plotId, payload.patch, payload.versionNo)
        return 'applied'

      case 'PLOT_DELETE':
        plotStore.remove(payload.plotId)
        return 'applied'

      case 'PLOT_VISIBLE':
        plotStore.setVisible(payload.plotId, payload.visible)
        return 'applied'

      case 'PLOT_LOCK':
        plotStore.setLocked(payload.plotId, payload.locked)
        return 'applied'

      case 'PLOT_ZINDEX':
        plotStore.setZindex(payload.items)
        return 'applied'

      case 'PLOT_ACTION':
        plotStore.setActions(payload.plotId, payload.bindings)
        return 'applied'

      case 'PLOT_CARD':
        // 卡片模板变更：只更新图形的 cardTplId，卡片内容由 E310 实时取
        plotStore.patch(payload.plotId, { cardTplId: payload.cardTplId })
        return 'applied'

      case 'LOG_APPEND':
        // 留痕是只增流水，不进图形 store；调用方（工作台）通过事件回调订阅
        return 'applied'

      case 'CURSOR':
        memberStore.setCursor(payload)
        return 'applied'

      case 'PONG':
        return 'ignored'

      case 'ROOM_CLOSE':
        roomStore.close(payload.reason)
        return 'applied'

      default:
        unknown.count += 1
        unknown.types[envelope.type] = (unknown.types[envelope.type] || 0) + 1
        return 'unknown'
    }
  }

  return { dispatch, unknown }
}
