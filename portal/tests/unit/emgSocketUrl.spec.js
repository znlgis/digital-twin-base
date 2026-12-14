import { describe, expect, it } from 'vitest'
import { buildWsUrl } from '@/utils/emgSocketUrl'

/**
 * 实时地址拼装契约。
 *
 * <p>WebSocket 不能带自定义头，令牌只能进查询串；这条地址错了，
 * 表现是「房间页一直转圈」，而控制台只有一句 401，排查时容易先怀疑令牌。</p>
 */
describe('buildWsUrl', () => {
  it('相对路径拼当前源并带握手参数', () => {
    const url = buildWsUrl('/ws/emg/room/R001', {
      token: 't-1', clientId: 'c-1', lastSeq: 12, dev: false, origin: 'https://gis.example.com'
    })
    expect(url).toBe('wss://gis.example.com/ws/emg/room/R001?token=t-1&clientId=c-1&lastSeq=12')
  })

  it('开发期直连后端 8080（Vite 代理未开 ws）', () => {
    const url = buildWsUrl('/ws/emg/room/R001', { dev: true, clientId: 'c-1', lastSeq: 0 })
    expect(url.startsWith('ws://127.0.0.1:8080/ws/emg/room/R001?')).toBe(true)
    expect(url).toContain('lastSeq=0')
  })

  it('绝对 ws 地址原样使用，绝对 http 地址转 ws', () => {
    expect(buildWsUrl('wss://h/ws', { clientId: 'c' })).toContain('wss://h/ws?')
    expect(buildWsUrl('https://h/ws', { clientId: 'c' })).toContain('wss://h/ws?')
  })

  it('空路径返回空串（调用方据此报错而不是连到 about:blank）', () => {
    expect(buildWsUrl('', {})).toBe('')
  })

  it('令牌与 clientId 做 URL 编码', () => {
    const url = buildWsUrl('/ws', { token: 'a+b', clientId: 'c d', dev: false, origin: 'http://h' })
    expect(url).toContain('token=a%2Bb')
    expect(url).toContain('clientId=c%20d')
  })
})
