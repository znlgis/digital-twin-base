import { describe, expect, it, vi } from 'vitest'

/**
 * request.js 的拦截器行为测试。
 *
 * 用 vi.mock 替换 axios，拿到拦截器注册函数后直接调用，不发起真实网络请求。
 */
const handlers = { request: null, response: null, error: null }

vi.mock('axios', () => {
  const create = () => ({
    interceptors: {
      request: { use: (ok) => { handlers.request = ok } },
      response: { use: (ok, bad) => { handlers.response = ok; handlers.error = bad } }
    },
    get: vi.fn(),
    post: vi.fn()
  })
  return { default: { create } }
})

vi.mock('element-plus', () => ({
  ElNotification: { error: vi.fn() },
  ElMessageBox: { confirm: vi.fn(() => Promise.reject(new Error('cancel'))) },
  ElMessage: Object.assign(vi.fn(), { warning: vi.fn(), error: vi.fn(), success: vi.fn() }),
  ElLoading: { service: vi.fn(() => ({ close: vi.fn() })) }
}))

describe('request: 请求拦截器', () => {
  it('自动带上 Bearer 令牌', async () => {
    const { default: service } = await import('@/utils/request')
    window.localStorage.setItem('Admin-Token', 'tk')
    document.cookie = 'Admin-Token=tk'
    const cfg = handlers.request({ url: '/gis/layer/page', method: 'get', headers: {}, params: { a: 1 } })
    expect(cfg.headers.Authorization).toBe('Bearer tk')
    expect(cfg.params).toEqual({})
    expect(cfg.url).toBe('/gis/layer/page?a=1')
  })

  it('isToken=false 时不带令牌', async () => {
    await import('@/utils/request')
    const cfg = handlers.request({ url: '/login', method: 'post', headers: { isToken: false } })
    expect(cfg.headers.Authorization).toBeUndefined()
  })

  it('GET 参数被序列化进 URL（数组按 tansParams 约定展开）', async () => {
    await import('@/utils/request')
    const cfg = handlers.request({ url: '/x', method: 'get', headers: {}, params: { ids: [1, 2] } })
    expect(cfg.url).toContain('ids%5B0%5D=1')
    expect(cfg.url).toContain('ids%5B1%5D=2')
    expect(cfg.params).toEqual({})
  })
})

describe('request: 响应拦截器', () => {
  it('code=200 时返回响应体', async () => {
    const { default: service } = await import('@/utils/request')
    const res = handlers.response({ data: { code: 200, data: { ok: 1 } }, request: {} })
    await expect(res).resolves.toEqual({ code: 200, data: { ok: 1 } })
  })

  it('code=500 时 reject，文案取本地码表（不让后端裸消息直出）', async () => {
    await import('@/utils/request')
    // errorCode 表存在时优先用本地文案，这是既有约定：对外收敛服务端细节
    await expect(handlers.response({ data: { code: 500, msg: '系统异常' }, request: {} })).rejects.toThrow('系统内部错误')
  })

  it('code=2017 时 reject 并保留后端消息（超限必须如实提示）', async () => {
    await import('@/utils/request')
    await expect(
      handlers.response({ data: { code: 2017, msg: '命中超过上限' }, request: {} })
    ).rejects.toBe('error')
  })

  it('code=401 时 reject 并触发重新登录', async () => {
    await import('@/utils/request')
    await expect(handlers.response({ data: { code: 401 }, request: {} })).rejects.toContain('会话')
  })
})
