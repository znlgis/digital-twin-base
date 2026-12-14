import { describe, expect, it, vi, beforeEach, afterEach } from 'vitest'
import { useReplay } from '@/composables/emg/useReplay'

/**
 * 回放内核契约（§8.3 表 5-5）。
 *
 * <p>回放要保证「播放顺序与留痕 seq 一致」并按倍数调速；用假定时器验证节奏，
 * 比在浏览器里点播放可靠得多。</p>
 */

/** 构造事件：间隔 1 秒的连续三条 */
function events(gapMs = 1000) {
  const base = Date.parse('2026-12-14T10:00:00Z')
  return [1, 2, 3].map((seq, index) => ({
    type: 'PLOT_ADD',
    seq,
    ts: base + index * gapMs,
    payload: { plot: { plotId: 'p' + seq } }
  }))
}

beforeEach(() => vi.useFakeTimers())
afterEach(() => vi.useRealTimers())

describe('useReplay', () => {
  it('单步按序应用，游标递增', () => {
    const applied = []
    const replay = useReplay({ dispatch: (e) => applied.push(e.seq), events: events() })
    replay.step()
    replay.step()
    expect(applied).toEqual([1, 2])
    expect(replay.cursor.value).toBe(2)
  })

  it('播放到末尾自动停止', async () => {
    const applied = []
    const replay = useReplay({ dispatch: (e) => applied.push(e.seq), events: events(), baseIntervalMs: 100 })
    replay.play()
    await vi.advanceTimersByTimeAsync(1000)
    expect(applied).toEqual([1, 2, 3])
    expect(replay.playing.value).toBe(false)
  })

  it('倍速缩短间隔（2 倍速下 100ms 基准变为 50ms）', async () => {
    const applied = []
    const replay = useReplay({ dispatch: (e) => applied.push(e.seq), events: events(), baseIntervalMs: 100 })
    replay.speed.value = 2
    replay.play()
    await vi.advanceTimersByTimeAsync(60)
    expect(applied).toEqual([1])
  })

  it('超过 3 秒的空档折叠为 0.3 秒并计数', async () => {
    const applied = []
    const list = events(10000)
    const replay = useReplay({ dispatch: (e) => applied.push(e.seq), events: list, baseIntervalMs: 900 })
    replay.play()
    await vi.advanceTimersByTimeAsync(400)
    // 首条按基准 900ms 后应用，这里不动；推进到 1000ms 时应已应用第一条
    await vi.advanceTimersByTimeAsync(600)
    expect(applied.length).toBe(1)
    // 第二条间隔被折叠成 300ms
    await vi.advanceTimersByTimeAsync(320)
    expect(applied.length).toBe(2)
    expect(replay.collapsed.value).toBe(1)
  })

  it('seek 先重置再重放到目标序号', () => {
    const applied = []
    const reset = vi.fn()
    const replay = useReplay({ dispatch: (e) => applied.push(e.seq), events: events() })
    replay.seek(3, reset)
    expect(reset).toHaveBeenCalled()
    expect(applied).toEqual([1, 2, 3])
    expect(replay.cursor.value).toBe(3)
  })

  it('暂停后定时器不再推进', async () => {
    const applied = []
    const replay = useReplay({ dispatch: (e) => applied.push(e.seq), events: events(), baseIntervalMs: 100 })
    replay.play()
    await vi.advanceTimersByTimeAsync(120)
    replay.pause()
    const count = applied.length
    await vi.advanceTimersByTimeAsync(1000)
    expect(applied.length).toBe(count)
    expect(replay.playing.value).toBe(false)
  })
})
