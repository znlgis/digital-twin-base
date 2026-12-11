import { computed, ref } from 'vue'

/**
 * 门户图层树的选择/显隐状态。
 *
 * <p>为什么单独抽：勾选既是「多选集合」又是「地图显隐」的唯一开关，
 * 目录三态、全选/反选/清空都围绕这一份集合运转。把这套状态机放在组件里，
 * 既撑爆组件行数预算（noDuplication 守卫），也没法不挂 DOM 单测。</p>
 *
 * <p>语义约定：selectedIds 里的图层 = 已上图显示。不存在「选中但未显示」的中间态，
 * 否则用户无法从界面上判断某个图层到底上没上图。</p>
 *
 * @param {Function} getLayers 返回图层数组（避免与 props 解耦，便于测试）
 * @returns {object} 选择状态与操作
 */
export function useLayerSelection(getLayers) {
  /** 已选（= 已显示）的图层 id */
  const selectedIds = ref([])

  /** 图层数组快照 */
  const layers = computed(() => getLayers() || [])

  /**
   * 是否禁止勾选。
   *
   * <p>加载失败且从未成功上图过的图层禁用：勾了也上不去，只会让用户反复试。
   * 已上图过的图层即使现在报错也允许取消勾选，否则用户关不掉它。</p>
   *
   * @param {object} layer 图层
   * @returns {boolean} 是否禁用
   */
  const isBlocked = (layer) => !!layer && !!layer.error && !layer.loaded

  /** 可选（未禁用）图层 id */
  const selectableIds = computed(() => layers.value.filter((l) => !isBlocked(l)).map((l) => l.id))

  /** 可选图层数 */
  const selectableCount = computed(() => selectableIds.value.length)

  /** 不可勾选图层数（加载失败且从未上图） */
  const blockedCount = computed(() => layers.value.length - selectableCount.value)

  /**
   * 不可用图层的解释文案。
   *
   * <p>「全选后还剩几个没选上」必须能解释，否则用户会以为全选坏了。</p>
   */
  const blockedText = computed(() =>
    blockedCount.value + ' 个图层加载失败且未上图，需先修复服务地址（管理端「可用性」列可查原因）'
  )

  /**
   * 单个图层勾选。
   *
   * @param {string} id 图层 id
   * @param {boolean} visible 是否显示
   */
  function setOne(id, visible) {
    if (visible) {
      // INV-1：已选集合必须是可选集合的子集。
      // UI 上勾选框已禁用，但状态机不能依赖 UI —— 属性测试就撞出过
      // 「直接调用把不可用图层塞进已选」的路径：树里显示已选，地图上却什么都没有。
      if (isBlocked(layers.value.find((l) => l.id === id))) return
      if (!selectedIds.value.includes(id)) selectedIds.value = [...selectedIds.value, id]
    } else {
      selectedIds.value = selectedIds.value.filter((x) => x !== id)
    }
  }

  /**
   * 批量设置（目录勾选、批量按钮、全选/反选/清空共用）。
   *
   * @param {Array<string>} ids 图层 id
   * @param {boolean} visible 是否显示
   */
  function setMany(ids, visible) {
    const set = new Set(ids)
    const current = new Set(selectedIds.value)
    if (visible) for (const id of set) current.add(id)
    else for (const id of set) current.delete(id)
    selectedIds.value = [...current]
  }

  /** 全选：返回「本次新增」的 id（只对这些调 setVisible(true)，幂等且省请求） */
  function selectAll() {
    const next = selectableIds.value
    const added = next.filter((id) => !selectedIds.value.includes(id))
    selectedIds.value = next.slice()
    return added
  }

  /** 反选：返回 { show, hide } 两组变化 */
  function invert() {
    const next = selectableIds.value.filter((id) => !selectedIds.value.includes(id))
    const hide = selectedIds.value.slice()
    selectedIds.value = next
    return { show: next, hide }
  }

  /** 清空：返回需要隐藏的 id */
  function clear() {
    const hide = selectedIds.value.slice()
    selectedIds.value = []
    return hide
  }

  /** 供父组件同步（如批量隐藏后回写） */
  function sync(ids) {
    // 同样收敛到可选集合：父组件回写的状态也必须是合法状态
    const selectable = new Set(selectableIds.value)
    selectedIds.value = (ids || []).filter((id) => selectable.has(id))
  }

  return {
    selectedIds, selectableIds, selectableCount, blockedCount, blockedText,
    isBlocked, setOne, setMany, selectAll, invert, clear, sync
  }
}
