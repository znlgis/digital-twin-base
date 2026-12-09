import { onBeforeUnmount, ref } from 'vue'
import { getTask } from '@/api/gis/task'

/**
 * 任务轮询（详细设计 §7.3.3）。
 *
 * 依据：异步任务统一走本 composable，规则：
 *  - 2 秒起轮询，连续 5 次进度不变退避到 5 秒；
 *  - 页面隐藏时暂停请求，恢复可见立即补一次（避免后台标签页空转）；
 *  - 最长轮询 2 小时（与后端任务超时一致）；
 *  - 到达终态回调 onDone / onFail；
 *  - 失败时读 errorCode，按 §7.9 映射文案。
 *
 * @param {object} options 回调配置
 * @param {Function} [options.onProgress] 每次轮询回调（含 PENDING/RUNNING）
 * @param {Function} [options.onDone] 成功回调
 * @param {Function} [options.onFail] 失败或取消回调
 * @returns {object} { task, polling, start, stop }
 */
export function useTaskPoller(options = {}) {
  const task = ref(null)
  const polling = ref(false)

  let timer = 0
  let currentId = ''
  let startedAt = 0
  let unchanged = 0
  let lastProgress = -1
  /** 页面隐藏期间的挂起标记 */
  let suspended = false

  const BASE_INTERVAL = 2000
  const MAX_INTERVAL = 5000
  const MAX_DURATION = 2 * 60 * 60 * 1000
  /** 连续无进度次数达到该值后退避 */
  const BACKOFF_AFTER = 5
  /** 连续网络失败次数上限 */
  const MAX_ERRORS = 10

  /**
   * 错误码 → 文案（§7.9 与 §14.1）
   *
   * @param {number} code 业务错误码
   * @returns {string} 提示文案
   */
  function messageOf(code) {
    const map = {
      1002: '不支持该文件格式',
      1003: '文件过大，请压缩后重试',
      2001: '数据解析失败，请检查文件',
      2002: '坐标系无法识别，请手动指定',
      2003: '处理失败，请查看任务日志',
      2004: '几何数据存在问题',
      2013: '压缩包结构不正确',
      2014: '处理工具执行失败',
      2015: '转换结果异常',
      2016: '服务发布失败',
      2017: '结果过多，请缩小范围',
      2019: '文件校验失败',
      2020: '上传中断，请重新上传',
      2023: '排队超时，请稍后重试',
      2024: '处理超时，请缩小数据范围后重试',
      5002: '依赖服务不可用',
      5003: '处理超时，请稍后重试'
    }
    return map[code] || '处理失败，请稍后重试'
  }

  const stop = () => {
    polling.value = false
    window.clearTimeout(timer)
    timer = 0
  }

  const schedule = (delay) => {
    window.clearTimeout(timer)
    timer = window.setTimeout(() => {
      void tick()
    }, delay)
  }

  /**
   * 单次轮询。
   */
  const tick = async () => {
    if (!polling.value || !currentId) return
    // 页面隐藏：挂起，恢复可见时由 visibilitychange 立即补一次
    if (document.visibilityState === 'hidden') {
      suspended = true
      return
    }
    if (Date.now() - startedAt > MAX_DURATION) {
      stop()
      options.onFail?.({
        taskId: currentId,
        status: 'FAILED',
        progress: task.value?.progress || 0,
        currentStep: 'timeout',
        errorCode: 5003,
        message: '轮询超时（超过 2 小时）'
      })
      return
    }
    try {
      const res = await getTask(currentId)
      const vo = res.data || res
      task.value = vo
      options.onProgress?.(vo)

      if (vo.status === 'SUCCESS') {
        stop()
        options.onDone?.(vo)
        return
      }
      if (vo.status === 'FAILED' || vo.status === 'CANCELED') {
        stop()
        options.onFail?.({
          ...vo,
          message: vo.message || messageOf(vo.errorCode)
        })
        return
      }
      // 进度未变化则累计，达到阈值后退避
      unchanged = vo.progress === lastProgress ? unchanged + 1 : 0
      lastProgress = vo.progress
      schedule(unchanged >= BACKOFF_AFTER ? MAX_INTERVAL : BASE_INTERVAL)
    } catch (e) {
      unchanged += 1
      if (unchanged >= MAX_ERRORS) {
        stop()
        options.onFail?.({
          taskId: currentId,
          status: 'FAILED',
          progress: 0,
          errorCode: 5001,
          message: '任务查询连续失败，已停止轮询'
        })
        return
      }
      schedule(MAX_INTERVAL)
    }
  }

  /**
   * 开始轮询。
   *
   * @param {string|number} taskId 任务 ID
   */
  const start = (taskId) => {
    stop()
    currentId = String(taskId)
    startedAt = Date.now()
    unchanged = 0
    lastProgress = -1
    suspended = false
    task.value = null
    polling.value = true
    schedule(0)
  }

  /** 页面恢复可见时立即补一次 */
  const onVisibilityChange = () => {
    if (document.visibilityState === 'visible' && polling.value && suspended) {
      suspended = false
      schedule(0)
    }
  }

  if (typeof document !== 'undefined') {
    document.addEventListener('visibilitychange', onVisibilityChange)
  }

  onBeforeUnmount(() => {
    stop()
    if (typeof document !== 'undefined') {
      document.removeEventListener('visibilitychange', onVisibilityChange)
    }
  })

  return { task, polling, start, stop, messageOf }
}

export default useTaskPoller
