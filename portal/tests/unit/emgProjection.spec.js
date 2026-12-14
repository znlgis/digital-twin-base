import { describe, expect, it } from 'vitest'
import {
  project, unproject, isOverlaySupported, coordinatesOf, boundsOf, worldOf
} from '@/utils/emgProjection'

/**
 * 业务图层投影契约。
 *
 * <p>这些函数决定「图形画在哪」。投影错了，地图上的图标会整体偏移，
 * 而这类错误在浏览器里看着像「数据不对」，排查成本极高；纯函数测试是唯一便宜的防线。</p>
 */
const viewport = { center: [113.12, 23.02], zoom: 10, bearing: 0, pitch: 0 }
const size = { width: 800, height: 600 }

describe('emgProjection: 投影与反投影', () => {
  it('视口中心投到画布正中', () => {
    const point = project(viewport.center, viewport, size)
    expect(point.x).toBeCloseTo(400, 6)
    expect(point.y).toBeCloseTo(300, 6)
  })

  it('project 与 unproject 互为逆运算', () => {
    const coordinate = [113.2, 23.1]
    const point = project(coordinate, viewport, size)
    const back = unproject(point, viewport, size)
    expect(back[0]).toBeCloseTo(coordinate[0], 8)
    expect(back[1]).toBeCloseTo(coordinate[1], 8)
  })

  it('东侧点 x 更大、北侧点 y 更小（屏幕坐标系 y 向下）', () => {
    const east = project([113.22, 23.02], viewport, size)
    const north = project([113.12, 23.12], viewport, size)
    expect(east.x).toBeGreaterThan(400)
    expect(north.y).toBeLessThan(300)
  })

  it('世界坐标尺寸随缩放变化（zoom+1 翻倍）', () => {
    const a = worldOf({ center: [0, 0], zoom: 10 })
    const b = worldOf({ center: [0, 0], zoom: 11 })
    expect(b.worldSize / a.worldSize).toBeCloseTo(2, 6)
  })
})

describe('emgProjection: 渲染条件', () => {
  it('bearing/pitch 为 0 时允许叠加层', () => {
    expect(isOverlaySupported(viewport)).toBe(true)
    expect(isOverlaySupported({ bearing: 0.2, pitch: 0 })).toBe(true)
  })

  it('旋转或倾斜时禁止叠加层（线性投影会错位）', () => {
    expect(isOverlaySupported({ bearing: 10, pitch: 0 })).toBe(false)
    expect(isOverlaySupported({ bearing: 0, pitch: 30 })).toBe(false)
  })
})

describe('emgProjection: 几何展开', () => {
  it('按几何类型展开坐标', () => {
    expect(coordinatesOf({ type: 'Point', coordinates: [1, 2] })).toEqual([[1, 2]])
    expect(coordinatesOf({ type: 'LineString', coordinates: [[1, 2], [3, 4]] })).toHaveLength(2)
    expect(coordinatesOf({ type: 'Polygon', coordinates: [[[1, 2], [3, 4], [5, 6], [1, 2]]] })).toHaveLength(4)
    expect(coordinatesOf({
      type: 'GeometryCollection',
      geometries: [{ type: 'Point', coordinates: [7, 8] }]
    })).toEqual([[7, 8]])
  })

  it('非法坐标被过滤，空集合返回 null 外包框', () => {
    expect(boundsOf([[1, 2], [null, 3], [5, 6]])).toEqual([1, 2, 5, 6])
    expect(boundsOf([])).toBeNull()
  })
})
