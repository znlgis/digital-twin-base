import { computed, ref } from 'vue'

/**
 * 标绘绘制内核（§7.4 表 7-5 工具条规则）。
 *
 * <h3>职责边界</h3>
 * <p>只维护「当前工具 + 草图几何」，不碰地图、不碰 store、不发请求：
 * 落点坐标由调用方（工作台）用投影算好传进来，提交由调用方注入的 submit 完成。
 * 这样才能在 Node 里把「连续点击落点 / 双击结束 / Esc 取消 / 闭合成面」全部测完。</p>
 *
 * <h3>为什么草图与图形分离</h3>
 * <p>表 7-2 要求「绘制过程中只更新草图图层，提交成功后才写入业务图层」，
 * 否则半成品图形会通过协同广播发给全房间。草图因此只在本地存在。</p>
 */

/** 工具枚举（表 7-5 的八类工具） */
export const PLOT_TOOLS = Object.freeze({
  NONE: 'none',
  ICON: 'icon',
  LINE: 'line',
  POLY: 'polygon',
  TEXT: 'text',
  SELECT: 'select',
  MOVE: 'move',
  DELETE: 'delete',
  ACTION: 'action'
})

/** 需要连续落点的工具（双击结束） */
const MULTI_POINT_TOOLS = [PLOT_TOOLS.LINE, PLOT_TOOLS.POLY]

/**
 * 创建绘制内核。
 *
 * @param {object} options
 * @param {Function} options.nextPlotId () => uuid 形状的标识（测试可注入确定性生成器）
 * @param {Function} [options.onCommit] 提交成功后的回调（写日志/提示）
 * @returns {object} 控制器
 */
export function usePlotDraw({ nextPlotId = defaultPlotId, onCommit = () => {} } = {}) {
  /** 当前工具 */
  const tool = ref(PLOT_TOOLS.NONE)
  /** 草图点集（[lon, lat]） */
  const points = ref([])
  /** 草图样式（继承模板配色，用户修改仅本次生效） */
  const style = ref({ color: '#f56c6c', fill: 'rgba(245,108,108,0.25)' })
  /** 待落图的图标 */
  const icon = ref(null)
  /** 文本内容 */
  const text = ref('')
  /** 是否正在提交（防重复提交） */
  const submitting = ref(false)

  /** 草图是否为空 */
  const hasDraft = computed(() => {
    if (tool.value === PLOT_TOOLS.ICON || tool.value === PLOT_TOOLS.TEXT) return points.value.length > 0
    return points.value.length > 0
  })

  /** 当前工具的落点要求 */
  const multiPoint = computed(() => MULTI_POINT_TOOLS.includes(tool.value))

  /**
   * 切换工具。
   *
   * <p>表 7-5：「工具之间互斥，切换工具时自动提交或丢弃当前草图」。
   * 未完成的折线/多边形直接丢弃更安全——只画了一半的线提交上去
   * 就是一张错误的态势图，不值得「保留草稿」。这里返回被丢弃的点数，
   * 调用方据此提示用户。</p>
   *
   * @param {string} next 目标工具
   * @returns {number} 被丢弃的草图点数
   */
  function setTool(next) {
    const discarded = points.value.length
    points.value = []
    text.value = ''
    icon.value = null
    tool.value = next || PLOT_TOOLS.NONE
    return discarded
  }

  /**
   * 处理一次落点。
   *
   * @param {[number, number]} coordinate 经纬度
   * @param {object} [payload] 额外信息（icon）
   * @returns {{kind:string, geometry?:object}} 需要立即提交时返回 commit 指令
   */
  function addPoint(coordinate, payload = {}) {
    if (!Array.isArray(coordinate) || !Number.isFinite(coordinate[0]) || !Number.isFinite(coordinate[1])) {
      return { kind: 'rejected', reason: '坐标非法' }
    }
    if (payload.icon) icon.value = payload.icon
    if (tool.value === PLOT_TOOLS.TEXT) {
      points.value = [coordinate]
      return { kind: 'draft' }
    }
    points.value = [...points.value, coordinate]
    // 图标放置：松手即提交（单点工具）
    if (tool.value === PLOT_TOOLS.ICON) {
      return { kind: 'commit', geometry: { type: 'Point', coordinates: coordinate } }
    }
    return { kind: 'draft' }
  }

  /**
   * 结束多点多线（双击或回车）。
   *
   * @param {boolean} [close] 是否闭合为面
   * @returns {{kind:string, geometry?:object}} 提交指令
   */
  function finish(close = false) {
    if (!multiPoint.value) {
      return { kind: 'rejected', reason: '当前工具不需要结束操作' }
    }
    // 双击结束会先触发两次落点：若最后两点重合，去掉重复点再做几何校验，
    // 否则折线会多出一个零长度线段、多边形会出现退化环（服务端 6115 几何无效）。
    const list = points.value.slice()
    if (list.length >= 2) {
      const last = list[list.length - 1]
      const prev = list[list.length - 2]
      if (last[0] === prev[0] && last[1] === prev[1]) {
        list.pop()
        points.value = list
      }
    }
    if (points.value.length < 2) {
      return { kind: 'rejected', reason: '至少需要两个落点' }
    }
    if (tool.value === PLOT_TOOLS.POLY || close) {
      if (points.value.length < 3) {
        return { kind: 'rejected', reason: '多边形至少需要三个落点' }
      }
      const ring = [...points.value, points.value[0]]
      return { kind: 'commit', geometry: { type: 'Polygon', coordinates: [ring] } }
    }
    return { kind: 'commit', geometry: { type: 'LineString', coordinates: [...points.value] } }
  }

  /**
   * 撤销上一个落点（多边形右键 / Esc）。
   *
   * @returns {boolean} 是否撤销
   */
  function undoPoint() {
    if (!points.value.length) return false
    points.value = points.value.slice(0, -1)
    return true
  }

  /** 取消当前草图（Esc 在无点时等同于退出工具） */
  function cancel() {
    const had = points.value.length > 0
    points.value = []
    text.value = ''
    if (!had) tool.value = PLOT_TOOLS.NONE
    return had
  }

  /**
   * 构造提交载荷（E302）。
   *
   * <p>plotId 前端生成：重复提交由服务端 6104 挡住，不会落两张图，
   * 因此网络抖动时可以直接重试同一份载荷。</p>
   *
   * @param {object} geometry GeoJSON geometry
   * @param {object} [extra] 额外字段（textId / cardTplId）
   * @returns {object} E302 入参
   */
  function buildPayload(geometry, extra = {}) {
    return {
      plotId: nextPlotId(),
      plotType: plotTypeOf(tool.value),
      geom: { ...geometry, srid: 4490 },
      style: { ...style.value },
      iconId: icon.value?.iconId,
      zindex: 100,
      ...extra
    }
  }

  /**
   * 提交草图。
   *
   * <p>submitting 防重复：双击结束的时序里，dblclick 之前可能已经触发过一次
   * 单次落点，若不拦截会提交两条一模一样的记录。</p>
   *
   * @param {Function} submit 提交函数（入参为 E302 载荷）
   * @param {object} geometry GeoJSON
   * @param {object} [extra] 额外字段
   * @returns {Promise<object|null>} 提交结果；失败返回 null
   */
  async function commit(submit, geometry, extra = {}) {
    if (submitting.value || !geometry) return null
    submitting.value = true
    try {
      const payload = buildPayload(geometry, extra)
      const result = await submit(payload)
      onCommit(payload, result)
      points.value = []
      text.value = ''
      icon.value = null
      return result || payload
    } catch (e) {
      // 草图保留：§5.8「提交失败保留本地草稿并允许重试」
      return null
    } finally {
      submitting.value = false
    }
  }

  return {
    tool,
    points,
    style,
    icon,
    text,
    submitting,
    hasDraft,
    multiPoint,
    setTool,
    addPoint,
    finish,
    undoPoint,
    cancel,
    buildPayload,
    commit
  }
}

/** 工具 → 图形类型（E302 的 plotType） */
function plotTypeOf(tool) {
  if (tool === PLOT_TOOLS.ICON) return 'ICON'
  if (tool === PLOT_TOOLS.LINE) return 'LINE'
  if (tool === PLOT_TOOLS.POLY) return 'AREA'
  if (tool === PLOT_TOOLS.TEXT) return 'TEXT'
  return 'ICON'
}

/**
 * 生成 plotId。
 *
 * <p>优先用 crypto.randomUUID（浏览器与 Node 20 都有）；缺失时退化为时间戳 + 随机串。
 * 不引入 uuid 依赖：业务前端只差这一个函数，多一个包就多一份体积与升级负担。</p>
 */
function defaultPlotId() {
  const globalCrypto = typeof globalThis !== 'undefined' ? globalThis.crypto : undefined
  if (globalCrypto && typeof globalCrypto.randomUUID === 'function') {
    return globalCrypto.randomUUID()
  }
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (c) => {
    const r = (Math.random() * 16) | 0
    const v = c === 'x' ? r : (r & 0x3) | 0x8
    return v.toString(16)
  })
}