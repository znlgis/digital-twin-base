import { describe, expect, it } from 'vitest'
import {
  SEARCH_OVERFLOW_CODE,
  buildColumns,
  classifySearchError,
  flattenFuzzyGroups,
  rowBbox,
  rowLonLat,
  unionBbox
} from '@/utils/searchResult'

describe('searchResult: flattenFuzzyGroups', () => {
  it('按 layers/features/assets 顺序拍平并标注 query_type', () => {
    const rows = flattenFuzzyGroups({
      layers: [{ layer_id: 1 }],
      features: [{ place_id: 2 }],
      assets: [{ asset_id: 3 }]
    })
    expect(rows.map((r) => r.query_type)).toEqual(['layers', 'features', 'assets'])
    expect(rows).toHaveLength(3)
  })

  it('空分组返回空数组', () => {
    expect(flattenFuzzyGroups({})).toEqual([])
    expect(flattenFuzzyGroups(null)).toEqual([])
  })
})

describe('searchResult: rowLonLat / rowBbox', () => {
  it('lon/lat 字段', () => {
    expect(rowLonLat({ lon: 113.1, lat: 23.0 })).toEqual({ lon: 113.1, lat: 23.0 })
  })

  it('lng/x 与 y 兼容', () => {
    expect(rowLonLat({ lng: '113.2', y: '23.1' })).toEqual({ lon: 113.2, lat: 23.1 })
    expect(rowLonLat({ x: 1, min_y: 2 })).toEqual({ lon: 1, lat: 2 })
  })

  it('非法数字返回 null', () => {
    expect(rowLonLat({ lon: 'abc', lat: 3 })).toBeNull()
    expect(rowLonLat({})).toBeNull()
    expect(rowLonLat(null)).toBeNull()
  })

  it('bbox 支持下划线与驼峰字段', () => {
    expect(rowBbox({ min_x: 1, min_y: 2, max_x: 3, max_y: 4 })).toEqual([1, 2, 3, 4])
    expect(rowBbox({ minX: 1, minY: 2, maxX: 3, maxY: 4 })).toEqual([1, 2, 3, 4])
  })

  it('bbox 缺字段返回 null', () => {
    expect(rowBbox({ minX: 1 })).toBeNull()
    expect(rowBbox(null)).toBeNull()
  })
})

describe('searchResult: unionBbox', () => {
  it('多行并集', () => {
    expect(unionBbox([{ minX: 0, minY: 0, maxX: 1, maxY: 1 }, { minX: 2, minY: 3, maxX: 4, maxY: 5 }]))
      .toEqual([0, 0, 4, 5])
  })

  it('全部没有 bbox 返回 null', () => {
    expect(unionBbox([{ name: 'a' }, { name: 'b' }])).toBeNull()
    expect(unionBbox([])).toBeNull()
  })
})

describe('searchResult: classifySearchError', () => {
  it('识别 2017 超限', () => {
    const r = classifySearchError({ response: { data: { code: SEARCH_OVERFLOW_CODE, msg: '命中超过上限' } } })
    expect(r).toEqual({ overflow: true, code: 2017, message: '命中超过上限' })
  })

  it('其它错误不判为超限', () => {
    const r = classifySearchError({ response: { data: { code: 500, msg: '系统异常' } } })
    expect(r.overflow).toBe(false)
    expect(r.message).toBe('系统异常')
  })

  it('只有 message 的普通异常', () => {
    const r = classifySearchError(new Error('网络错误'))
    expect(r.overflow).toBe(false)
    expect(r.message).toBe('网络错误')
    expect(r.code).toBe(0)
  })

  it('空错误对象不抛错', () => {
    expect(classifySearchError(null)).toEqual({ overflow: false, code: 0, message: '' })
  })
})

describe('searchResult: buildColumns', () => {
  it('按首行字段生成列并中文化', () => {
    const cols = buildColumns([{ name: 'a', lon: 1, feature_uuid: 'x', geom: '...' }])
    const props = cols.map((c) => c.prop)
    expect(props).toContain('name')
    expect(props).toContain('lon')
    expect(props).not.toContain('geom')
  })

  it('最多 7 列', () => {
    const row = Object.fromEntries(Array.from({ length: 20 }, (_, i) => ['f' + i, i]))
    expect(buildColumns([row])).toHaveLength(7)
  })

  it('空结果返回空列', () => {
    expect(buildColumns([])).toEqual([])
  })
})
