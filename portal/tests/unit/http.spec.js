import { describe, expect, it } from 'vitest'
import { authHeaders, isDuplicateSubmit, isUnauthorized, toQueryString } from '@/utils/http'

describe('http: 授权与重复提交', () => {
  it('isUnauthorized 只认 401', () => {
    expect(isUnauthorized(401)).toBe(true)
    expect(isUnauthorized(403)).toBe(false)
    expect(isUnauthorized(200)).toBe(false)
    expect(isUnauthorized(undefined)).toBe(false)
  })

  it('authHeaders 带令牌时生成 Bearer', () => {
    expect(authHeaders('abc')).toEqual({ Authorization: 'Bearer abc' })
  })

  it('authHeaders 无令牌或显式关闭时不带', () => {
    expect(authHeaders(undefined)).toEqual({})
    expect(authHeaders('abc', false)).toEqual({})
  })

  it('相同请求间隔小于阈值 → 判为重复', () => {
    const prev = { url: '/gis/search/place', data: '{"a":1}', time: 1000 }
    const cur = { url: '/gis/search/place', data: '{"a":1}', time: 1500 }
    expect(isDuplicateSubmit(prev, cur, 1000)).toBe(true)
  })

  it('间隔超过阈值 → 不算重复', () => {
    const prev = { url: '/gis/search/place', data: '{"a":1}', time: 1000 }
    const cur = { url: '/gis/search/place', data: '{"a":1}', time: 2500 }
    expect(isDuplicateSubmit(prev, cur, 1000)).toBe(false)
  })

  it('URL 或数据不同 → 不算重复', () => {
    const prev = { url: '/a', data: '1', time: 1000 }
    expect(isDuplicateSubmit(prev, { url: '/b', data: '1', time: 1100 })).toBe(false)
    expect(isDuplicateSubmit(prev, { url: '/a', data: '2', time: 1100 })).toBe(false)
  })

  it('缺少任一侧记录 → 不算重复', () => {
    expect(isDuplicateSubmit(null, { url: '/a', data: '1', time: 1 })).toBe(false)
  })

  it('toQueryString 跳过空值并编码', () => {
    expect(toQueryString({ a: 1, b: '', c: null, d: undefined, e: '中 文' })).toBe('a=1&e=%E4%B8%AD%20%E6%96%87')
  })

  it('toQueryString 展开数组与对象', () => {
    expect(toQueryString({ ids: [1, 2], p: { x: 1 } })).toBe('ids=1&ids=2&p%5Bx%5D=1')
    expect(toQueryString(null)).toBe('')
  })
})
