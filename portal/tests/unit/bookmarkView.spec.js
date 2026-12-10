import { describe, expect, it } from 'vitest'
import {
  hasUsableView,
  parseViewState,
  scopeTagType,
  scopeText,
  toViewStatePayload
} from '@/utils/bookmarkView'

describe('bookmarkView: parseViewState', () => {
  it('解析 JSON 字符串', () => {
    expect(parseViewState('{"center":[113,23],"zoom":10}')).toEqual({ center: [113, 23], zoom: 10 })
  })

  it('对象原样返回', () => {
    const obj = { zoom: 3 }
    expect(parseViewState(obj)).toBe(obj)
  })

  it('空值与非法 JSON 返回空对象', () => {
    expect(parseViewState(null)).toEqual({})
    expect(parseViewState('')).toEqual({})
    expect(parseViewState('not-json')).toEqual({})
    expect(parseViewState('null')).toEqual({})
    expect(parseViewState(123)).toEqual({})
  })
})

describe('bookmarkView: hasUsableView', () => {
  it('有 center 或 bbox 才可恢复', () => {
    expect(hasUsableView({ center: [1, 2] })).toBe(true)
    expect(hasUsableView({ bbox: [0, 0, 1, 1] })).toBe(true)
    expect(hasUsableView({ zoom: 5 })).toBe(false)
    expect(hasUsableView({ center: [1] })).toBe(false)
    expect(hasUsableView(null)).toBe(false)
  })
})

describe('bookmarkView: toViewStatePayload', () => {
  it('只保留工程文件需要的字段', () => {
    const payload = toViewStatePayload({
      center: [113, 23], zoom: 12, bearing: 30, pitch: 45, bbox: [1, 2, 3, 4], extra: 'drop'
    })
    expect(payload).toEqual({ center: [113, 23], zoom: 12, bearing: 30, pitch: 45, bbox: [1, 2, 3, 4] })
    expect(payload.extra).toBeUndefined()
  })

  it('空视口返回空对象', () => {
    expect(toViewStatePayload(null)).toEqual({})
    expect(toViewStatePayload('x')).toEqual({})
  })

  it('类型不对的字段被忽略', () => {
    expect(toViewStatePayload({ center: 'x', zoom: '1' })).toEqual({})
  })
})

describe('bookmarkView: 可见性文案', () => {
  it('三种可见性', () => {
    expect(scopeText('0')).toBe('私有')
    expect(scopeText('1')).toBe('部门可见')
    expect(scopeText('2')).toBe('公开')
    expect(scopeText('9')).toBe('私有')
  })

  it('标签类型', () => {
    expect(scopeTagType('0')).toBe('info')
    expect(scopeTagType('1')).toBe('warning')
    expect(scopeTagType('2')).toBe('success')
    expect(scopeTagType(null)).toBe('info')
  })
})
