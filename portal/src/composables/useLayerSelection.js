import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { getLayer, listLayerServices } from '@/api/gis/layer'
import { pickServiceUrl } from '@/utils/layerCatalog'
import { toAbsoluteTileUrl } from '@/utils/geoEmbed'

/**
 * 图层勾选上图的地图侧逻辑。
 *
 * 从 LayerTree.vue 抽出：组件只管树渲染，这里的「取服务地址 → addData →
 * 记住地图内部 id → 显隐切换 → 定位」可以脱离 Vue 模板单独测试与复用。
 *
 * @param {object} options 依赖注入（组件传函数，测试传桩）
 * @param {Function} options.getClient 返回 embed 客户端
 * @param {Function} [options.getOrigin] 返回当前源
 * @param {Function} [options.toast] 提示函数
 * @returns {object} 状态与动作
 */
export function useLayerSelection({ getClient, getOrigin, toast = ElMessage }) {
  /** 正在上图/下图的图层 id（按图层禁用复选框） */
  const busyIds = ref([])
  /** 后端 layerId → 地图内部图层 id 列表 */
  const mapLayerIds = new Map()

  const isBusy = (layerId) => busyIds.value.includes(layerId)
  const isOnMap = (layerId) => mapLayerIds.has(layerId)

  /**
   * 取服务地址并上图。
   *
   * @param {object} node 图层节点
   * @returns {Promise<string[]>} 地图图层 id
   */
  async function addLayerToMap(node) {
    const client = getClient()
    if (!client || typeof client.addData !== 'function') {
      throw new Error('地图尚未就绪')
    }
    const res = await listLayerServices(node.layerId)
    const raw = pickServiceUrl(res.data)
    if (!raw) {
      throw new Error('该图层未发布服务地址')
    }
    const origin = getOrigin ? getOrigin() : window.location.origin
    const ids = await client.addData(toAbsoluteTileUrl(raw, origin), { fit: false })
    return Array.isArray(ids) ? ids.map(String) : []
  }

  /**
   * 显隐切换。
   *
   * 地图应用对「服务可达但当前视图取不到瓦片」也报 HTTP 404（4490 图层被 3857 地图请求），
   * 这种图层其实已挂上：保留勾选并提示数据不在当前视图；真正的失败才回滚。
   *
   * @param {object} node 图层节点
   * @param {boolean} visible 目标可见性
   * @returns {Promise<{ok: boolean, warning?: string, error?: string}>} 结果
   */
  async function toggleVisibility(node, visible) {
    const client = getClient()
    if (!client) {
      node.visible = false
      return { ok: false, error: '地图尚未就绪' }
    }
    busyIds.value = busyIds.value.concat(node.layerId)
    try {
      if (visible) {
        if (!mapLayerIds.has(node.layerId)) {
          const ids = await addLayerToMap(node)
          if (!ids.length) throw new Error('地图未返回图层标识')
          mapLayerIds.set(node.layerId, ids)
        }
        for (const id of mapLayerIds.get(node.layerId)) {
          await client.setLayerVisibility(id, true)
        }
      } else if (mapLayerIds.has(node.layerId)) {
        for (const id of mapLayerIds.get(node.layerId)) {
          await client.setLayerVisibility(id, false)
        }
      }
      return { ok: true }
    } catch (e) {
      const reason = e?.message || (e && e.response && e.response.data && e.response.data.msg) || '未知原因'
      if (/HTTP 404|empty/i.test(reason)) {
        const warning = '图层已加入地图，但当前视图没有该图层的数据（请确认图层已按 3857 发布）'
        toast.warning(warning)
        return { ok: true, warning }
      }
      node.visible = !visible
      const error = '图层加载失败：' + reason
      toast.error(error)
      return { ok: false, error }
    } finally {
      busyIds.value = busyIds.value.filter((id) => id !== node.layerId)
    }
  }

  /**
   * 定位到图层范围。
   *
   * @param {object} node 图层节点
   * @returns {Promise<{ok: boolean, reason?: string}>} 结果
   */
  async function locate(node) {
    const client = getClient()
    if (!client || typeof client.setView !== 'function') {
      return { ok: false, reason: '地图尚未就绪' }
    }
    try {
      const res = await getLayer(node.layerId)
      const layer = res.data || res
      const bbox = [layer.minX, layer.minY, layer.maxX, layer.maxY]
      if (bbox.some((v) => v == null)) {
        return { ok: false, reason: '该图层范围为空，无法定位' }
      }
      await client.setView({ bbox })
      return { ok: true }
    } catch (e) {
      return { ok: false, reason: e?.response?.data?.msg || e?.message || '定位失败' }
    }
  }

  /** 清空映射 */
  function reset() {
    mapLayerIds.clear()
    busyIds.value = []
  }

  return { busyIds, mapLayerIds, isBusy, isOnMap, addLayerToMap, toggleVisibility, locate, reset }
}
