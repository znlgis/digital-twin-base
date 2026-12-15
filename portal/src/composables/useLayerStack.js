import { ref } from 'vue'

/**
 * 二三维一体化图层栈。
 *
 * 设计要点（方案文档 §2.3，用户确认走 A 方案：重建式排序）：
 *   1. embed API 没有 reorder 命令，顺序变化只能「按新顺序删掉再重建」；
 *   2. 图层一律以 visible=false 加入，勾选是唯一的显隐开关（底图除外）；
 *   3. 二维服务走 vector-tiles（TileJSON/瓦片模板），三维服务走 3d-tiles；
 *   4. 单层失败不阻断其余层，失败原因分类（未发布 / 无数据 / 真失败）供 UI 标灰。
 *
 * 之所以把 embed 客户端作为参数注入而不是直接 import：单测里用伪客户端即可覆盖
 * 「默认全隐藏、勾选显示、重建顺序、失败分类」全部路径，不需要浏览器与 GeoLibre。
 */

/** 图层类型 → embed addLayer 的 spec.type */
const LAYER_TYPE_MAP = {
  VECTOR: 'vector-tiles',
  RASTER: 'xyz',
  OSGB: '3d-tiles',
  BIM: '3d-tiles',
  TILESET: '3d-tiles'
}

/**
 * 归一化图层描述。
 *
 * @param {object} layer 后端图层（gis_layer / 三维图层）
 * @param {'2d'|'3d'} dimension 维度
 * @returns {object} 统一结构
 */
export function normalizeLayer(layer, dimension) {
  const is3d = dimension === '3d'
  return {
    id: (is3d ? 't3d:' : '2d:') + layer.layerId,
    layerId: layer.layerId,
    // layerCode 必须保留：三维可用性检查、/3dtiles/{code}/tileset.json 都按它拼路径，
    // 丢了会退化成 {layerId}，后端恒定「tileset.json 不存在」，节点被误判不可用。
    layerCode: layer.layerCode || '',
    // catalogId 必须保留：门户图层树按管理端目录分组，丢了会让所有图层落进「未分类」，
    // 表现为「管理端建了目录但门户不显示分组」。
    catalogId: layer.catalogId == null ? null : Number(layer.catalogId),
    name: layer.layerName || layer.layerCode || ('图层' + layer.layerId),
    dimension,
    layerType: layer.layerType || (is3d ? '3D' : 'VECTOR'),
    specType: LAYER_TYPE_MAP[layer.layerType] || (is3d ? '3d-tiles' : 'vector-tiles'),
    visible: false,
    loaded: false,
    error: '',
    // 后端图层样式（JSON 字符串或对象）。未配置时由 GeoLibre 默认符号兜底。
    styleJson: layer.styleJson ?? layer.style_json ?? null
  }
}

/**
 * 把后端图层 + 服务地址转成 embed addLayer 的 spec。
 *
 * @param {object} item normalizeLayer 的结果
 * @param {string} url 服务地址（绝对 http(s) URL）
 * @param {string} [beforeId] 插到该图层之下
 * @returns {object} addLayer spec
 */
export function buildSpec(item, url, beforeId) {
  // 二维服务地址有两种形态，必须分别处理（实测踩过坑）：
  //   1. 瓦片模板 .../{z}/{x}/{y}.pbf → source.tiles（MapLibre 矢量瓦片源的标准写法）
  //   2. TileJSON .../xxx.json        → source.url
  // 把模板塞进 source.url 时 GeoLibre 会当文档去 fetch，瓦片永远出不来。
  const isTemplate = /\{z\}/i.test(url)
  const twoDSource = isTemplate
    ? { type: 'vector', tiles: [url], minzoom: 3, maxzoom: 18 }
    : { type: 'vector', url }
  // MVT 的每个源图层都必须声明 source-layer，否则 GeoLibre 只建 source、
  // 不建样式层（勾选后地图无任何变化）。模板/ TileJSON 两种地址都从
  // /tilejson/public.<table>(.json 或 /{z}/{x}/{y}.pbf) 中取同名源图层。
  let sourceLayers
  if (item.specType === 'vector-tiles') {
    const matched = String(url).match(/\/tilejson\/([^/?#]+?)(?:\.json)?(?:$|\/|[?#])/)
    if (matched) sourceLayers = [decodeURIComponent(matched[1])]
  }
  let style = {}
  if (item.styleJson) {
    try {
      const parsed = typeof item.styleJson === 'string' ? JSON.parse(item.styleJson) : item.styleJson
      if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) style = parsed
    } catch (e) {
      // 不阻断上图：样式配置损坏时退回默认符号
    }
  }
  const spec = {
    id: item.id,
    name: item.name,
    type: item.specType,
    visible: false,
    opacity: 1,
    source: item.specType === '3d-tiles'
      ? { type: '3d-tiles', url }
      : twoDSource,
    metadata: { gisLayerId: item.layerId, dimension: item.dimension, ...(sourceLayers ? { sourceLayers } : {}) },
    ...(Object.keys(style).length ? { style } : {})
  }
  if (beforeId) {
    spec.beforeId = beforeId
  }
  return spec
}

/**
 * 创建图层栈控制器。
 *
 * @param {object} options 依赖注入
 * @param {Function} options.getClient 返回 embed 客户端
 * @param {Function} options.getOrigin 返回当前源（把相对服务地址补成绝对）
 * @param {Function} [options.onError] 错误回调
 * @returns {object} 控制器
 */
export function useLayerStack({ getClient, getOrigin, onError = () => {} }) {
  /** 已注册图层（按显示顺序，数组顺序 = 底图之上到最顶） */
  const layers = ref([])
  /** 正在加载的图层 id 集合 */
  const loading = ref([])

  const client = () => getClient()

  /** 把相对地址补成绝对（embed 只接受 http(s)） */
  function absolute(url) {
    if (!url) return ''
    if (/^https?:/i.test(url)) return url
    const origin = getOrigin() || (typeof window !== 'undefined' ? window.location.origin : '')
    return origin.replace(/\/$/, '') + (url.startsWith('/') ? url : '/' + url)
  }

  /**
   * 按当前 layers 顺序重建地图图层栈（A 方案：先删后加）。
   *
   * 顺序语义（实测）：embed 的 `beforeId` 表示「插到该图层之下」，
   * 因此从数组末尾（最底层）往前逆序添加、每层把刚加过的层作为 beforeId，
   * 最终地图内顺序与数组顺序一致。二维与三维图层同栈，一起参与排序。
   */
  async function rebuild() {
    const c = client()
    if (!c) return
    const existed = await c.listLayers().catch(() => [])
    const own = new Set(layers.value.map((l) => l.id))
    for (const layer of existed || []) {
      if (own.has(layer.id)) {
        await c.removeLayer(layer.id).catch(() => {})
      }
    }
    const addable = layers.value.filter((item) => item.loaded && item.serviceUrl)
    let beforeId
    for (let i = addable.length - 1; i >= 0; i--) {
      const item = addable[i]
      try {
        await c.addLayer(buildSpec(item, item.serviceUrl, beforeId))
        beforeId = item.id
      } catch (e) {
        onError(e, item)
      }
    }
    // 重建后只有勾选中的图层显示
    for (const item of layers.value) {
      if (item.loaded && item.visible) {
        await c.setLayerVisibility(item.id, true).catch(() => {})
      }
    }
  }

  /**
   * 注册图层（不立即上图，等 serviceUrl 就绪）。
   *
   * @param {Array} items normalizeLayer 结果数组
   */
  function register(items) {
    layers.value = items.map((item) => ({ ...item, visible: false, loaded: false }))
  }

  /**
   * 记录服务地址（不上图）。
   *
   * register() 会把传入的数组拷贝成内部状态，外部对象上后来补的 serviceUrl 不会同步过来，
   * 因此「先加载清单、后取地址」的两段式流程必须用这个函数回写。
   *
   * @param {string} id 图层 id
   * @param {string} rawUrl 服务地址（相对或绝对）
   */
  function setServiceUrl(id, rawUrl) {
    const item = layers.value.find((l) => l.id === id)
    if (!item) return
    item.serviceUrl = absolute(rawUrl)
    if (!item.serviceUrl) item.error = '未发布服务地址'
  }

  /**
   * 给某个图层补服务地址，成功则上图。
   *
   * @param {string} id 图层 id
   * @param {string} rawUrl 服务地址
   * @returns {Promise<boolean>} 是否成功
   */
  async function attach(id, rawUrl) {
    const item = layers.value.find((l) => l.id === id)
    if (!item) return false
    const url = absolute(rawUrl)
    if (!url) {
      item.error = '未发布服务地址'
      return false
    }
    item.serviceUrl = url
    const c = client()
    if (!c) {
      item.error = '地图未就绪'
      return false
    }
    loading.value = [...loading.value, id]
    try {
      if (item.specType === '3d-tiles' && typeof c.addData === 'function') {
        // 三维瓦片必须走 GeoLibre 的 addData 通道（内部由插件注册 3D Tiles 控制器），
        // addLayer 只接受普通二维渲染层，传 type=3d-tiles 不会真正加载。
        const ids = await c.addData(url, { fit: true })
        item.remoteId = Array.isArray(ids) ? ids[0] : ids
      } else {
        await c.addLayer(buildSpec(item, url))
      }
      item.loaded = true
      item.error = ''
      return true
    } catch (e) {
      const message = (e && e.message) || '未知错误'
      item.error = /404|empty|no data/i.test(message) ? '当前视图无数据（未按 3857 发布）' : message
      return false
    } finally {
      loading.value = loading.value.filter((x) => x !== id)
    }
  }

  /**
   * 勾选/取消勾选：唯一显隐开关。
   *
   * @param {string} id 图层 id
   * @param {boolean} visible 是否显示
   * @returns {Promise<void>}
   */
  async function setVisible(id, visible) {
    const item = layers.value.find((l) => l.id === id)
    if (!item || !item.loaded) return
    item.visible = visible
    const c = client()
    if (!c) return
    try {
      await c.setLayerVisibility(item.remoteId || id, visible)
    } catch (e) {
      onError(e, item)
    }
  }

  /**
   * 批量显隐（多选）。
   *
   * @param {Array<string>} ids 图层 id
   * @param {boolean} visible 是否显示
   * @returns {Promise<void>}
   */
  async function setVisibleBatch(ids, visible) {
    for (const id of ids) {
      await setVisible(id, visible)
    }
  }

  /**
   * 调整顺序（拖拽后调用）：改数组顺序并重建。
   *
   * @param {number} from 原索引
   * @param {number} to 新索引
   * @returns {Promise<void>}
   */
  async function move(from, to) {
    if (from === to || from < 0 || to < 0 || from >= layers.value.length || to > layers.value.length) return
    const next = layers.value.slice()
    const [moved] = next.splice(from, 1)
    next.splice(to, 0, moved)
    layers.value = next
    await rebuild()
  }

  /** 已上图图层数 */
  const loadedCount = () => layers.value.filter((l) => l.loaded).length

  return { layers, loading, register, setServiceUrl, attach, setVisible, setVisibleBatch, move, rebuild, loadedCount }
}