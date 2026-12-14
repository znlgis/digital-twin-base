import { computed, ref } from 'vue'

/**
 * 回放内核（§8.3 与表 5-5）。
 *
 * <h3>为什么与实时同步是两套代码路径</h3>
 * <p>§8.3 明确「回放不重放真实网络消息，而是重放状态变更序列」。实时消息要处理
 * 乱序、补拉、心跳；回放数据是有序数组，只需要游标与定时器。两者共用的是
 * 「状态迁移函数」——也就是 dispatcher，本组合式函数只负责节奏与折叠。</p>
 *
 * <h3>空档折叠</h3>
 * <p>相邻记录间隔超过 3 秒时压缩为 0.3 秒，使 1 万条留痕在 30 秒内可概览（§8.3）。
 * 折叠在 tick 里计算而不是预处理：用户切换速度时折叠结果随之变化，预处理会失真。</p>
 */

/** 空档阈值与压缩值（毫秒） */
const GAP_THRESHOLD_MS = 3000
const GAP_COLLAPSED_MS = 300

/**
 * 创建回放控制器。
 *
 * @param {object} options
 * @param {Function} options.dispatch (envelope) => void 状态迁移
 * @param {Array} [options.events] 初始事件序列
 * @param {number} [options.baseIntervalMs] 1 倍速下单条基准间隔
 * @returns {object} 控制器
 */
export function useReplay({ dispatch = () => {}, events = [], baseIntervalMs = 900 } = {}) {
  const queue = ref([...events])
  const cursor = ref(0)
  const playing = ref(false)
  const speed = ref(1)
  /** 已折叠的空档次数（界面明示用） */
  const collapsed = ref(0)
  /** 回放态标记：地图据此进入只读 */
  const replaying = computed(() => cursor.value > 0 || playing.value)

  let timer = 0

  /** 清定时器 */
  function stopTimer() {
    clearTimeout(timer)
    timer = 0
  }

  /** 装载事件序列（切换版本/房间时） */
  function load(list) {
    stopTimer()
    playing.value = false
    cursor.value = 0
    collapsed.value = 0
    queue.value = [...(list || [])]
  }

  /**
   * 计算下一条的等待时间。
   *
   * @param {number} index 当前游标（将要应用的不是它）
   * @returns {number} 毫秒
   */
  function delayFor(index) {
    const current = queue.value[index - 1]
    const next = queue.value[index]
    const t1 = timestampOf(current)
    const t2 = timestampOf(next)
    const gap = t1 && t2 ? t2 - t1 : 0
    const base = gap > GAP_THRESHOLD_MS ? GAP_COLLAPSED_MS : baseIntervalMs
    return base / Math.max(1, speed.value)
  }

  /** 应用下一条 */
  function step() {
    if (cursor.value >= queue.value.length) {
      playing.value = false
      return false
    }
    const envelope = queue.value[cursor.value]
    const t1 = timestampOf(queue.value[cursor.value - 1])
    const t2 = timestampOf(envelope)
    if (t1 && t2 && t2 - t1 > GAP_THRESHOLD_MS) collapsed.value += 1
    dispatch(envelope)
    cursor.value += 1
    return true
  }

  /** 播放（自动推进） */
  function play() {
    if (cursor.value >= queue.value.length) {
      // 播完后再点播放：从头开始，而不是卡在末尾
      cursor.value = 0
      collapsed.value = 0
    }
    playing.value = true
    schedule(delayFor(cursor.value))
  }

  /**
   * 单一定时器推进。
   *
   * <p>用「每次 tick 重新 setTimeout」而不是 setInterval：折叠后的间隔逐条不同，
   * （正常 900ms、空档 300ms、再除以倍速），setInterval 只能固定周期。</p>
   *
   * @param {number} delay 本次等待毫秒
   */
  function schedule(delay) {
    stopTimer()
    timer = setTimeout(() => {
      if (!playing.value) return
      if (!step()) {
        playing.value = false
        return
      }
      schedule(delayFor(cursor.value))
    }, Math.max(16, delay))
  }

  /** 暂停 */
  function pause() {
    playing.value = false
    stopTimer()
  }

  /**
   * 跳转到指定游标（1 基）：先重放到该序号。
   *
   * <p>为什么是「重放」而不是「直接取第 n 条」：状态迁移有前后依赖（先创建才能修改），
   * 跳到第 n 条必须先把前 n-1 条应用一遍，否则图形不存在，属性面板会空白。</p>
   *
   * @param {number} target 目标游标
   * @param {Function} [reset] 重置基线（首帧）的回调
   */
  function seek(target, reset = () => {}) {
    pause()
    const goal = Math.max(0, Math.min(queue.value.length, Number(target) || 0))
    reset()
    cursor.value = 0
    collapsed.value = 0
    while (cursor.value < goal) {
      step()
    }
  }

  /** 单步前进 */
  function stepForward() {
    pause()
    step()
  }

  // 组件卸载时由调用方调 pause() 释放定时器（组合式函数不注册生命周期钩子，理由同 useCollabSocket）

  return {
    queue,
    cursor,
    playing,
    speed,
    collapsed,
    replaying,
    load,
    play,
    pause,
    step: stepForward,
    seek
  }
}

/** 取事件时间戳（优先 payload.opTime，其次信封 ts） */
function timestampOf(envelope) {
  if (!envelope) return 0
  const payload = envelope.payload || {}
  if (payload.opTime) {
    const parsed = Date.parse(payload.opTime)
    if (!Number.isNaN(parsed)) return parsed
  }
  return Number(envelope.ts) || 0
}