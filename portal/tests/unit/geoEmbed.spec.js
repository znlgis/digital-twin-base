import { describe, expect, it, vi } from 'vitest'
import { toAbsoluteTileUrl, waitForFrameLoad } from '@/utils/geoEmbed'

describe('geoEmbed: toAbsoluteTileUrl', () => {
  it('绝对 http(s) 地址原样返回', () => {
    expect(toAbsoluteTileUrl('http://x/tile.json', 'http://portal')).toBe('http://x/tile.json')
    expect(toAbsoluteTileUrl('https://x/tile.json', 'http://portal')).toBe('https://x/tile.json')
  })

  it('站内相对路径补成绝对地址', () => {
    expect(toAbsoluteTileUrl('/tilejson/public.lyr_x/{z}/{x}/{y}.pbf', 'http://127.0.0.1:3000'))
      .toBe('http://127.0.0.1:3000/tilejson/public.lyr_x/{z}/{x}/{y}.pbf')
  })

  it('不编码 MVT 模板占位符（曾经的 %7Bz%7D 事故）', () => {
    const url = toAbsoluteTileUrl('/tilejson/a/{z}/{x}/{y}.pbf', 'http://host')
    expect(url).toContain('{z}/{x}/{y}')
    expect(url).not.toContain('%7B')
    expect(url).not.toContain('%7D')
  })

  it('没有前导斜杠时补一个', () => {
    expect(toAbsoluteTileUrl('tilejson/a.pbf', 'http://host')).toBe('http://host/tilejson/a.pbf')
  })

  it('去掉 origin 末尾多余斜杠', () => {
    expect(toAbsoluteTileUrl('/a.pbf', 'http://host/')).toBe('http://host/a.pbf')
  })

  it('空值返回空串', () => {
    expect(toAbsoluteTileUrl('', 'http://host')).toBe('')
    expect(toAbsoluteTileUrl(null, 'http://host')).toBe('')
    expect(toAbsoluteTileUrl('   ', 'http://host')).toBe('')
  })

  it('非字符串返回空串', () => {
    expect(toAbsoluteTileUrl(123, 'http://host')).toBe('')
    expect(toAbsoluteTileUrl({}, 'http://host')).toBe('')
  })
})

describe('geoEmbed: waitForFrameLoad', () => {
  it('没有 iframe 时 reject', async () => {
    await expect(waitForFrameLoad(null)).rejects.toThrow('iframe 元素未就绪')
  })

  it('iframe 已加载（contentWindow 非 about:blank）时立即 resolve', async () => {
    const frame = { contentWindow: { location: { href: 'http://x/geo/' } }, addEventListener: vi.fn(), removeEventListener: vi.fn() }
    await expect(waitForFrameLoad(frame, 1000, null)).resolves.toBeUndefined()
  })

  it('等待 load 事件后 resolve', async () => {
    let handler = null
    const frame = {
      contentWindow: { location: { href: 'about:blank' } },
      addEventListener: (_t, fn) => { handler = fn },
      removeEventListener: vi.fn()
    }
    const p = waitForFrameLoad(frame, 1000, null)
    handler()
    await expect(p).resolves.toBeUndefined()
  })

  it('超时 reject 并带上中文原因', async () => {
    const frame = {
      contentWindow: { location: { href: 'about:blank' } },
      addEventListener: () => {},
      removeEventListener: vi.fn()
    }
    await expect(waitForFrameLoad(frame, 20, null)).rejects.toThrow('地图应用加载超时')
  })
})
