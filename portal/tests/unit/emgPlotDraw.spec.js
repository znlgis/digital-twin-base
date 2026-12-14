import { describe, expect, it, vi } from 'vitest'
import { usePlotDraw, PLOT_TOOLS } from '@/composables/emg/usePlotDraw'

/**
 * 标绘绘制内核契约（§7.4 表 7-5）。
 *
 * <p>工具互斥、连续落点、双击结束、Esc 撤销是验收项 ACB-19（三步内完成）的操作基础；
 * 这些规则写错时，界面上表现为「画到一半线突然没了」，很难复现。纯函数化后可以逐条测。</p>
 */

describe('usePlotDraw: 工具切换', () => {
  it('切换工具会丢弃未完成草图并返回丢弃点数', () => {
    const draw = usePlotDraw()
    draw.setTool(PLOT_TOOLS.LINE)
    draw.addPoint([113.1, 23.0])
    draw.addPoint([113.2, 23.1])
    expect(draw.hasDraft.value).toBe(true)
    const discarded = draw.setTool(PLOT_TOOLS.ICON)
    expect(discarded).toBe(2)
    expect(draw.hasDraft.value).toBe(false)
    expect(draw.tool.value).toBe(PLOT_TOOLS.ICON)
  })
})

describe('usePlotDraw: 落点规则', () => {
  it('图标工具单点即提交', () => {
    const draw = usePlotDraw()
    draw.setTool(PLOT_TOOLS.ICON)
    const result = draw.addPoint([113.1, 23.0], { icon: { iconId: 9 } })
    expect(result.kind).toBe('commit')
    expect(result.geometry).toEqual({ type: 'Point', coordinates: [113.1, 23.0] })
  })

  it('折线工具多点累积，finish 生成 LineString', () => {
    const draw = usePlotDraw()
    draw.setTool(PLOT_TOOLS.LINE)
    draw.addPoint([113.1, 23.0])
    draw.addPoint([113.2, 23.1])
    const result = draw.finish()
    expect(result.kind).toBe('commit')
    expect(result.geometry.type).toBe('LineString')
    expect(result.geometry.coordinates).toHaveLength(2)
  })

  it('多边形工具闭合成环，点数不足时拒绝', () => {
    const draw = usePlotDraw()
    draw.setTool(PLOT_TOOLS.POLY)
    draw.addPoint([113.1, 23.0])
    draw.addPoint([113.2, 23.1])
    expect(draw.finish().kind).toBe('rejected')
    draw.addPoint([113.3, 23.0])
    const result = draw.finish()
    expect(result.geometry.type).toBe('Polygon')
    // 首点重复出现一次，形成闭合环
    expect(result.geometry.coordinates[0]).toHaveLength(4)
    expect(result.geometry.coordinates[0][0]).toEqual(result.geometry.coordinates[0][3])
  })

  it('非法坐标被拒绝（NaN / 非数组）', () => {
    const draw = usePlotDraw()
    draw.setTool(PLOT_TOOLS.ICON)
    expect(draw.addPoint([NaN, 23]).kind).toBe('rejected')
    expect(draw.addPoint('113,23').kind).toBe('rejected')
  })

  it('双击结束：重复的末点被去掉，避免零长度线段与退化环', () => {
    const draw = usePlotDraw()
    draw.setTool(PLOT_TOOLS.LINE)
    draw.addPoint([113.1, 23.0])
    draw.addPoint([113.2, 23.1])
    // 模拟双击：同一个点被点了两次
    draw.addPoint([113.2, 23.1])
    const result = draw.finish()
    expect(result.geometry.type).toBe('LineString')
    expect(result.geometry.coordinates).toHaveLength(2)
  })

  it('undoPoint 撤销最后一点，cancel 清空草图', () => {
    const draw = usePlotDraw()
    draw.setTool(PLOT_TOOLS.LINE)
    draw.addPoint([113.1, 23.0])
    draw.addPoint([113.2, 23.0])
    expect(draw.undoPoint()).toBe(true)
    expect(draw.points.value).toHaveLength(1)
    expect(draw.cancel()).toBe(true)
    expect(draw.points.value).toHaveLength(0)
    expect(draw.tool.value).toBe(PLOT_TOOLS.LINE)
  })
})

describe('usePlotDraw: 提交载荷', () => {
  it('plotId 由前端生成、geom 带 4490、plotType 与工具对应', () => {
    const draw = usePlotDraw({ nextPlotId: () => 'fixed-uuid' })
    draw.setTool(PLOT_TOOLS.POLY)
    const payload = draw.buildPayload({ type: 'Point', coordinates: [113, 23] })
    expect(payload.plotId).toBe('fixed-uuid')
    expect(payload.plotType).toBe('AREA')
    expect(payload.geom.srid).toBe(4490)
    expect(payload.zindex).toBe(100)
  })

  it('提交成功后清空草图；失败保留草图以便重试', async () => {
    const draw = usePlotDraw({ nextPlotId: () => 'p-1' })
    draw.setTool(PLOT_TOOLS.ICON)
    draw.addPoint([113, 23])
    const geometry = { type: 'Point', coordinates: [113, 23] }

    await draw.commit(async () => { throw new Error('网络失败') }, geometry)
    expect(draw.points.value).toHaveLength(1)

    const ok = await draw.commit(async () => ({ data: { plotId: 'p-1' } }), geometry)
    expect(ok).toEqual({ data: { plotId: 'p-1' } })
    expect(draw.points.value).toHaveLength(0)
  })

  it('提交中重复调用被拦截（防双击重复落图）', async () => {
    const draw = usePlotDraw({ nextPlotId: () => 'p-2' })
    const submit = vi.fn(() => new Promise((resolve) => setTimeout(() => resolve({ ok: true }), 5)))
    const geometry = { type: 'Point', coordinates: [113, 23] }
    const first = draw.commit(submit, geometry)
    const second = draw.commit(submit, geometry)
    expect(await second).toBeNull()
    expect(await first).toEqual({ ok: true })
    expect(submit).toHaveBeenCalledTimes(1)
  })
})