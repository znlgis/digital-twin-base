/**
 * 经纬度 ↔ 屏幕像素投影（Web Mercator，纯函数）。
 *
 * <h3>为什么自己算投影</h3>
 * <p>门户地图是 iframe 里的 GeoLibre，宿主侧只有视口参数（center/zoom/bearing/pitch），
 * 没有 map.project / map.unproject。业务标绘图层要贴在画布上，就必须自己把 4490 坐标
 * 投到像素——这也是「业务前端不引入地图渲染库」约束下的唯一做法。</p>
 *
 * <h3>已知限制（写在这里避免被当成 bug）</h3>
 * <ul>
 *   <li>只支持 Web Mercator（GeoLibre 二维引擎的投影）；数据入库前已转 4490，
 *       这里先按 WGS84 ≈ 4490 处理（CGCS2000 与 WGS84 在本场景差值 &lt; 1m，
 *       对图标摆放的视觉误差可忽略，正式成果的精度由后端与平台负责）；</li>
 *   <li>bearing/pitch 非 0 时不补偿：倾斜与旋转下线性投影会错位，
 *       业务层的处理方式是「此时不渲染叠加层」而不是画错（见 isOverlaySupported）。</li>
 * </ul>
 */

/** 瓦片边长：MapLibre/Mapbox 系默认 512（GeoLibre 使用 512） */
const TILE_SIZE = 512

/** 最大纬度：Web Mercator 在 ±85.0511° 处趋于无穷 */
const MAX_LAT = 85.05112878

/**
 * 把视口参数换算成「世界像素坐标系」的中心。
 *
 * @param {object} viewport {center:[lon,lat], zoom:number}
 * @returns {{worldSize:number, centerX:number, centerY:number, zoom:number}} 世界坐标
 */
export function worldOf(viewport) {
  const zoom = Number(viewport?.zoom ?? 2)
  const center = viewport?.center || [0, 0]
  const worldSize = TILE_SIZE * Math.pow(2, zoom)
  const centerX = lonToWorldX(center[0], worldSize)
  const centerY = latToWorldY(center[1], worldSize)
  return { worldSize, centerX, centerY, zoom }
}

/** 经度 → 世界 X */
export function lonToWorldX(lon, worldSize) {
  return ((Number(lon) + 180) / 360) * worldSize
}

/** 纬度 → 世界 Y（Web Mercator） */
export function latToWorldY(lat, worldSize) {
  const clamped = Math.max(-MAX_LAT, Math.min(MAX_LAT, Number(lat)))
  const rad = (clamped * Math.PI) / 180
  const merc = Math.log(Math.tan(Math.PI / 4 + rad / 2))
  return ((1 - merc / Math.PI) / 2) * worldSize
}

/** 世界 X → 经度 */
export function worldXToLon(x, worldSize) {
  return (x / worldSize) * 360 - 180
}

/** 世界 Y → 纬度 */
export function worldYToLat(y, worldSize) {
  const merc = (1 - (2 * y) / worldSize) * Math.PI
  return (Math.atan(Math.sinh(merc)) * 180) / Math.PI
}

/**
 * 经纬度 → 画布像素。
 *
 * @param {[number, number]} coordinate [经度, 纬度]
 * @param {object} viewport 视口
 * @param {{width:number, height:number}} size 画布尺寸（CSS 像素）
 * @returns {{x:number, y:number}} 画布坐标
 */
export function project(coordinate, viewport, size) {
  const { worldSize, centerX, centerY } = worldOf(viewport)
  const x = lonToWorldX(coordinate[0], worldSize) - centerX + (size?.width || 0) / 2
  const y = latToWorldY(coordinate[1], worldSize) - centerY + (size?.height || 0) / 2
  return { x, y }
}

/**
 * 画布像素 → 经纬度（落点用）。
 *
 * @param {{x:number, y:number}} point 画布坐标
 * @param {object} viewport 视口
 * @param {{width:number, height:number}} size 画布尺寸
 * @returns {[number, number]} [经度, 纬度]
 */
export function unproject(point, viewport, size) {
  const { worldSize, centerX, centerY } = worldOf(viewport)
  const x = point.x - (size?.width || 0) / 2 + centerX
  const y = point.y - (size?.height || 0) / 2 + centerY
  return [worldXToLon(x, worldSize), worldYToLat(y, worldSize)]
}

/**
 * 叠加层是否可以安全渲染。
 *
 * <p>倾斜（pitch）与旋转（bearing）会破坏线性投影，此时隐藏业务图层比画错更诚实：
 * 用户看到地图在转、图形不动会立刻意识到「当前视角不支持标绘」，
 * 而错位的图形会被误当成数据错误报上来。</p>
 *
 * @param {object} viewport 视口
 * @returns {boolean} 是否支持
 */
export function isOverlaySupported(viewport) {
  const bearing = Math.abs(Number(viewport?.bearing ?? 0))
  const pitch = Math.abs(Number(viewport?.pitch ?? 0))
  return bearing < 0.5 && pitch < 1
}

/**
 * 取一组经纬度的外包框（视口自适应用）。
 *
 * @param {Array} coordinates [[lon,lat], ...]
 * @returns {[number, number, number, number]|null} [minLon,minLat,maxLon,maxLat]
 */
export function boundsOf(coordinates) {
  // null / '' / true 经 Number() 会变成 0 或 1，必须显式排除，否则空坐标会被当成 (0,0) 拉大外包框
  const valid = (coordinates || []).filter((c) => {
    if (!Array.isArray(c) || c.length !== 2) return false
    return c[0] != null && c[1] != null && c[0] !== '' && c[1] !== ''
      && Number.isFinite(Number(c[0])) && Number.isFinite(Number(c[1]))
  })
  if (!valid.length) return null
  let minLon = Infinity
  let minLat = Infinity
  let maxLon = -Infinity
  let maxLat = -Infinity
  for (const [lon, lat] of valid) {
    minLon = Math.min(minLon, lon)
    maxLon = Math.max(maxLon, lon)
    minLat = Math.min(minLat, lat)
    maxLat = Math.max(maxLat, lat)
  }
  return [minLon, minLat, maxLon, maxLat]
}

/**
 * 由 GeoJSON geometry 提取全部坐标点。
 *
 * <p>标绘图形的 geom 是 GeoJSON（Point/LineString/Polygon/Multi*），
 * 渲染与定位都要「按几何类型展开坐标」，这里统一成点数组，调用方不再写 switch。</p>
 *
 * @param {object} geometry GeoJSON geometry
 * @returns {Array<[number, number]>} 坐标点数组
 */
export function coordinatesOf(geometry) {
  if (!geometry) return []
  const { type, coordinates } = geometry
  if (type === 'Point') return [coordinates]
  if (type === 'MultiPoint' || type === 'LineString') return coordinates || []
  if (type === 'MultiLineString' || type === 'Polygon') {
    return (coordinates || []).flat()
  }
  if (type === 'MultiPolygon') {
    return (coordinates || []).flat(2)
  }
  if (type === 'GeometryCollection') {
    return (geometry.geometries || []).flatMap((g) => coordinatesOf(g))
  }
  return []
}