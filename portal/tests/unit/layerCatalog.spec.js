import { describe, expect, it } from 'vitest'
import { pickServiceUrl } from '@/utils/layerCatalog'

describe('layerCatalog: pickServiceUrl', () => {
  it('取数组里第一个非空字符串', () => {
    expect(pickServiceUrl(['', '  ', '/tilejson/a.json'])).toBe('/tilejson/a.json')
  })

  it('兼容 { urls: [...] } 结构', () => {
    expect(pickServiceUrl({ urls: ['/x'] })).toBe('/x')
  })

  it('没有可用地址返回空串', () => {
    expect(pickServiceUrl([])).toBe('')
    expect(pickServiceUrl(null)).toBe('')
    expect(pickServiceUrl({})).toBe('')
    expect(pickServiceUrl([1, null])).toBe('')
  })

  it('保留 {z}/{x}/{y} 模板原文（编码由上层负责，这里不能动）', () => {
    expect(pickServiceUrl(['/tilejson/x/{z}/{x}/{y}.pbf'])).toBe('/tilejson/x/{z}/{x}/{y}.pbf')
  })
})
