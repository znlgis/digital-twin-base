import { defineStore } from 'pinia'

/**
 * 图形 store。
 *
 * <p>图形以 plotId 为键的扁平 Map 存放，而不是按分组嵌套：协同消息以图形为粒度
 * （§5.2「两笔操作互不覆盖，因为图形以 plot_id 为粒度增量同步」），
 * 嵌套结构会让一次 PLOT_UPDATE 变成「找到分组 → 找到图形」两次查找，
 * 还会在分组变更时产生整树重排。</p>
 */
export const useEmgPlotStore = defineStore('emg-plot', {
  state: () => ({
    /** plotId → 图形对象（E301 出参形状 + versionNo） */
    map: {},
    /** 有序 id 列表（按 zindex 升序，渲染顺序 = 数组顺序） */
    order: [],
    /** 选中集合 */
    selectedIds: [],
    /** 正在绘制的草图（不进入协同广播） */
    draft: null,
    /** 图形级动作绑定：plotId → 绑定数组 */
    actions: {},
    /** 上次全量加载时间（用于判断是否过期） */
    loadedAt: 0
  }),
  getters: {
    /** 全部图形（有序） */
    plots(state) {
      return state.order.map((id) => state.map[id]).filter(Boolean)
    },
    /** 可见图形（渲染层用） */
    visiblePlots(state) {
      return state.order.map((id) => state.map[id]).filter((p) => p && p.visible !== false)
    },
    /** 选中图形 */
    selected(state) {
      return state.selectedIds.map((id) => state.map[id]).filter(Boolean)
    },
    /** 图形数量（图形上限 5000 的提示依据） */
    count(state) {
      return state.order.length
    }
  },
  actions: {
    /** 全量替换（首次进入或补拉后重建） */
    replaceAll(plots) {
      const map = {}
      for (const plot of plots || []) {
        if (plot && plot.plotId) map[plot.plotId] = { ...plot }
      }
      this.map = map
      this.order = Object.keys(map).sort((a, b) => zindexOf(map[a]) - zindexOf(map[b]))
      this.selectedIds = this.selectedIds.filter((id) => map[id])
      this.loadedAt = Date.now()
    },
    /** 插入或整体替换一个图形（PLOT_ADD） */
    upsert(plot) {
      if (!plot || !plot.plotId) return
      this.map[plot.plotId] = { ...plot, _stamp: Date.now() }
      if (!this.order.includes(plot.plotId)) {
        this.order.push(plot.plotId)
        this.sortOrder()
      }
    },
    /**
     * 应用补丁（PLOT_UPDATE）。
     *
     * <p>版本号校验：服务端广播的 versionNo 若小于本地已知版本，说明是乱序到达的
     * 旧消息，直接丢弃；否则合并补丁并更新版本。没有这一步，一次补拉与实时流交错
     * 就会把图形状态回退到更早的样子（§7.3 序号处理规则的延伸）。</p>
     */
    patch(plotId, patch, versionNo) {
      const current = this.map[plotId]
      if (!current) return false
      if (versionNo != null && current.versionNo != null && Number(versionNo) < Number(current.versionNo)) {
        return false
      }
      this.map[plotId] = {
        ...current,
        ...(patch || {}),
        versionNo: versionNo != null ? Number(versionNo) : current.versionNo,
        _stamp: Date.now()
      }
      if (patch && patch.zindex != null) this.sortOrder()
      return true
    },
    /** 删除（PLOT_DELETE）：同时清理选中态与动作缓存 */
    remove(plotId) {
      if (!this.map[plotId]) return
      delete this.map[plotId]
      delete this.actions[plotId]
      this.order = this.order.filter((id) => id !== plotId)
      this.selectedIds = this.selectedIds.filter((id) => id !== plotId)
    },
    /** 显隐（PLOT_VISIBLE）：仅影响本地视图，不递增版本号 */
    setVisible(plotId, visible) {
      const current = this.map[plotId]
      if (!current) return
      current.visible = !!visible
    },
    /** 锁定（PLOT_LOCK） */
    setLocked(plotId, locked) {
      const current = this.map[plotId]
      if (!current) return
      current.locked = !!locked
    },
    /** 批量层级（PLOT_ZINDEX）：一次重排 */
    setZindex(items) {
      for (const item of items || []) {
        const current = this.map[item.plotId]
        if (current && item.zindex != null) current.zindex = Number(item.zindex)
      }
      this.sortOrder()
    },
    /** 动作绑定（PLOT_ACTION）：替代而不是合并 */
    setActions(plotId, bindings) {
      this.actions[plotId] = bindings || []
    },
    select(plotId, additive) {
      if (!plotId) {
        this.selectedIds = []
        return
      }
      if (additive) {
        this.selectedIds = this.selectedIds.includes(plotId)
          ? this.selectedIds.filter((id) => id !== plotId)
          : [...this.selectedIds, plotId]
      } else {
        this.selectedIds = [plotId]
      }
    },
    clearSelection() {
      this.selectedIds = []
    },
    setDraft(draft) {
      this.draft = draft
    },
    /** 按 zindex 升序重排；同层按 plotId 稳定排序，避免每次重排都跳动 */
    sortOrder() {
      this.order = [...this.order].sort((a, b) => {
        const diff = zindexOf(this.map[a]) - zindexOf(this.map[b])
        return diff !== 0 ? diff : String(a).localeCompare(String(b))
      })
    },
    reset() {
      this.map = {}
      this.order = []
      this.selectedIds = []
      this.draft = null
      this.actions = {}
      this.loadedAt = 0
    }
  }
})

/** 层号缺省 100（与 E302 服务端默认一致） */
function zindexOf(plot) {
  const value = Number(plot?.zindex)
  return Number.isFinite(value) ? value : 100
}

export default useEmgPlotStore
