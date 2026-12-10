import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { listLayer, listLayerServices } from '@/api/gis/layer'
import { pickServiceUrl } from '@/utils/layerCatalog'
import { toAbsoluteTileUrl } from '@/utils/geoEmbed'

/**
 * 地图就绪后自动上图。
 *
 * 为什么不再用门户自己的图层树：GeoLibre 左侧已有图层面板（显隐、透明度、排序都在里面），
 * 门户再放一棵树会和它重叠，而且同一份图层要维护两处状态。改为：
 *   1. 地图握手完成 → 拉当前用户可见图层（后端已按权限过滤）；
 *   2. 逐个取服务地址 → addData 上图（embedded 客户端返回地图内部图层 id）；
 *   3. 之后的显隐/透明度全部在 GeoLibre 自带面板里操作。
 *
 * 失败策略：单个图层失败不阻断其余图层（4490 图层被 3857 地图请求时会报 HTTP 404 空瓦片，
 * 这是发布链路问题，不是门户缺陷），最后只按成功/失败数量给一条提示，避免逐个弹窗。
 *
 * @param {object} options 依赖注入
 * @param {Function} options.getClient 返回 embed 客户端
 * @param {Function} [options.getOrigin] 返回当前源
 * @param {Function} [options.toast] 提示函数
 * @returns {object} 状态与动作
 */
export function useLayerAutoLoad({ getClient, getOrigin, toast = ElMessage }) {
  const loading = ref(false)
  /** 已上图的后端图层 id */
  const loadedLayerIds = ref([])
  /** 真实失败（服务不可达、未发布等） */
  const failures = ref([])
  /** 服务可达但当前视图没有瓦片（典型：图层按 4490 入库、地图按 3857 请求） */
  const noDataLayers = ref([])
  /** 未发布服务地址（三维图层、还没发布成瓦片的矢量层）：不是故障，只是当前不可上图 */
  const notPublishedLayers = ref([])

  /**
   * 取单层服务地址并 addData。
   *
   * @param {object} client embed 客户端
   * @param {object} layer 图层
   * @returns {Promise<string[]>} 地图内部图层 id
   */
  async function loadOne(client, layer) {
    const res = await listLayerServices(layer.layerId)
    const raw = pickServiceUrl(res.data)
    if (!raw) {
      throw new Error('未发布服务地址')
    }
    const origin = getOrigin ? getOrigin() : window.location.origin
    const ids = await client.addData(toAbsoluteTileUrl(raw, origin), { fit: false })
    return Array.isArray(ids) ? ids.map(String) : []
  }

  /**
   * 把所有可见图层注入地图。
   *
   * @returns {Promise<{total: number, loaded: number, failed: number}>} 汇总
   */
  async function loadAll() {
    const client = getClient()
    if (!client || typeof client.addData !== 'function') {
      return { total: 0, loaded: 0, failed: 0 }
    }
    loading.value = true
    failures.value = []
    const loaded = []
    try {
      const res = await listLayer({})
      const layers = res.data || []
      for (const layer of layers) {
        try {
          const ids = await loadOne(client, layer)
          if (ids.length) {
            loaded.push(layer.layerId)
          } else {
            failures.value.push({ layerName: layer.layerName, reason: '地图未返回图层标识' })
          }
        } catch (e) {
          // 404 = 服务可达但当前视图无瓦片（4490 图层被 3857 地图请求），单独归类，
          // 不混进「失败」里——否则用户会以为门户坏了，而实际是发布链路没按 3857 出图。
          const message = e?.message || (e && e.response && e.response.data && e.response.data.msg) || '未知原因'
          if (/未发布服务地址/.test(message)) {
            notPublishedLayers.value.push({ layerName: layer.layerName, reason: '未发布服务地址' })
          } else if (/HTTP 404|empty|no data/i.test(message)) {
            noDataLayers.value.push({ layerName: layer.layerName, reason: message })
          } else {
            failures.value.push({ layerName: layer.layerName, reason: message })
          }
        }
      }
      loadedLayerIds.value = loaded
      // 提示策略：只有「真故障」才 error；未发布/无数据是现状说明，用 info 或不打扰。
      if (failures.value.length) {
        toast.error('图层加载失败：' + failures.value.length + ' 个（详情见控制台）')
      } else if (loaded.length > 0) {
        toast.success('已加载 ' + loaded.length + ' 个图层，可在左侧图层面板切换')
      } else if (noDataLayers.value.length || notPublishedLayers.value.length) {
        toast.info('暂无图层可显示：' + noDataLayers.value.length + ' 个无数据、' + notPublishedLayers.value.length + ' 个未发布服务')
      }
      if (failures.value.length || noDataLayers.value.length || notPublishedLayers.value.length) {
        console.warn('[portal] 图层加载情况', {
          failures: failures.value,
          noData: noDataLayers.value,
          notPublished: notPublishedLayers.value
        })
      }
      return {
        total: layers.length,
        loaded: loaded.length,
        failed: failures.value.length,
        noData: noDataLayers.value.length,
        notPublished: notPublishedLayers.value.length
      }
    } finally {
      loading.value = false
    }
  }

  /** 是否全部加载完成 */
  const isLayerLoaded = (layerId) => loadedLayerIds.value.includes(layerId)

  return { loading, loadedLayerIds, failures, noDataLayers, notPublishedLayers, loadAll, isLayerLoaded }
}