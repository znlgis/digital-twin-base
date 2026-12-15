<template>
  <!--
    二三维一体化地图（门户唯一地图页）。

    版式：左侧门户图层树 + 右侧 GeoLibre 画布（隐藏其自带图层面板）。
    二维与三维图层在同一个 iframe、同一个图层栈里：右上角引擎按钮切换平面/三维，
    图层状态跨引擎保留（实测）。方案见 docs/design/二三维一体化与图层树改造方案.md。
  -->
  <div class="map-page">
    <aside class="map-page__tree">
      <LayerTree
        ref="treeRef"
        :layers="stack.layers.value"
        :loading-tree="loadingTree"
        :basemap-label="basemapLabel"
        :catalogs="catalogs"
        @toggle="onToggle"
        @batch="onBatch"
        @reorder="onReorder"
        @locate="onLocate"
        @refresh="reloadLayers"
      />
    </aside>

    <section class="map-page__canvas">
      <MapFrame
        ref="mapRef"
        :src="MAP_SRC"
        :origin="MAP_ORIGIN"
        :initial-view="DEFAULT_VIEW"
        @ready="onMapReady"
        @error="onMapError"
      />

      <!--
        引擎切换不放在门户里：GeoLibre 自带的「视图 → 渲染引擎」菜单就是权威入口，
        门户再放一个悬浮按钮会盖住它右上角的控件，也造成两处状态。
        图层栈在引擎切换时保持不变（实测 setRenderer 不重建图层）。
      -->

      <div v-if="layerHint" class="map-page__hint">{{ layerHint }}</div>

      <div v-if="mapError" class="map-page__error">
        <el-icon><warning-filled /></el-icon>
        <span>{{ mapError }}</span>
        <el-button size="small" type="primary" @click="retryMap">重试</el-button>
      </div>
    </section>
  </div>
</template>

<script setup name="PortalMap">
import { computed, onMounted, ref, shallowRef } from 'vue'
import { ElMessage } from 'element-plus'
import { WarningFilled } from '@element-plus/icons-vue'
import MapFrame from '@/components/map/MapFrame.vue'
import LayerTree from '@/components/gis/LayerTree.vue'
import { useLayerStack, normalizeLayer } from '@/composables/useLayerStack'
import { listCatalogTree, listLayer, listLayerServices } from '@/api/gis/layer'
import { list3DLayers, checkTileset } from '@/api/gis/threeD'
import { MAP_SRC, MAP_ORIGIN, DEFAULT_VIEW, MAP_BASEMAP_LABEL } from '@/config'

const mapRef = ref(null)
const treeRef = ref(null)
const embedClient = shallowRef(null)
const mapReady = ref(false)
const mapError = ref('')
const loadingTree = ref(false)
const layerHint = ref('')
const basemapLabel = MAP_BASEMAP_LABEL
/** 管理端维护的目录树：决定门户树的分组与分组顺序 */
const catalogs = ref([])

const stack = useLayerStack({
  getClient: () => embedClient.value,
  getOrigin: () => MAP_ORIGIN,
  onError: (err, item) => {
    console.warn('[portal] 图层操作失败', item && item.name, err)
  }
})

/** 解析「服务地址」：后端返回相对路径，交给 useLayerStack 补绝对地址 */
function pickService(res) {
  const data = res && res.data
  if (Array.isArray(data)) return data.find((u) => typeof u === 'string' && u.trim()) || ''
  if (data && Array.isArray(data.urls)) return data.urls.find((u) => typeof u === 'string' && u.trim()) || ''
  return typeof data === 'string' ? data : ''
}

/**
 * 拉取二三维图层清单并注册到图层栈（不自动显示，勾选才上图）。
 */
/** 清单加载的 in-flight 句柄：onMounted 与地图 ready 可能同时触发，重复加载会重置图层状态 */
let reloadPromise = null

async function reloadLayers() {
  if (reloadPromise) return reloadPromise
  loadingTree.value = true
  reloadPromise = (async () => {
    try {
      const [twoD, threeD, catalogRes] = await Promise.all([
        listLayer({ pageNum: 1, pageSize: 200 }).catch(() => ({ data: [] })),
        list3DLayers().catch(() => ({ data: [] })),
        // 目录树决定分组：拿不到就退化为「未分类」单组，不阻断地图
        listCatalogTree().catch(() => ({ data: [] }))
      ])
      catalogs.value = catalogRes?.data || catalogRes || []
      // 三维类图层在图层台账里也存在（OSGB/BIM/TILESET），若一并按二维上图会重复出现：
      // 二维分组只保留二维类型，三维统一走 /gis/3d/layers
      const THREE_D_TYPES = ['OSGB', 'BIM', 'TILESET', '3DTILES']
      const twoDItems = (twoD.data || twoD.rows || [])
        .filter((l) => !THREE_D_TYPES.includes(String(l.layerType || '').toUpperCase()))
        .map((l) => normalizeLayer(l, '2d'))
      const items = [
        ...twoDItems,
        ...((threeD.data || []).map((l) => normalizeLayer(l, '3d')))
      ]
      stack.register(items)
      layerHint.value = items.length ? '' : '当前账号暂无可用的二三维图层'
      // 只取服务地址并缓存，不在这里上图：地图 iframe 的握手是异步的（冷启动十几秒），
      // 早于 ready 调 addLayer 会得到「地图未就绪」，节点会被误标灰。
      for (const item of items) {
        const target = stack.layers.value.find((l) => l.id === item.id)
        try {
          if (item.dimension === '3d') {
            // 三维图层先过后端可用性检查（P212）：tileset 缺失/非法时直接标原因，
            // 不把坏图层丢给 GeoLibre —— 否则它会在右下角弹自己的红色错误提示，
            // 门户拦不住那个 UI，「原生错误提示 = 0」的验收就过不去。
            // 必须用 layerCode：后端按 {dataRoot}/3dtiles/{code} 找目录，
            // 传 layerId 会恒定返回「tileset.json 不存在」，节点被误标为不可用。
            const check = await checkTileset(item.layerCode)
            const info = check && check.data ? check.data : {}
            if (!info.available) {
              target.error = info.reason || '三维服务不可用'
              continue
            }
            stack.setServiceUrl(item.id, '/3dtiles/' + encodeURIComponent(item.layerCode || item.layerId) + '/tileset.json')
            continue
          }
          const res = await listLayerServices(item.layerId)
          const url = pickService(res)
          if (url) {
            // 必须写回图层栈里的那份对象（register 拷贝过），否则 attachPending 看不到地址
            stack.setServiceUrl(item.id, url)
          } else {
            target.error = '未发布服务地址'
          }
        } catch (e) {
          target.error = item.dimension === '3d' ? '三维服务不可用' : '服务地址获取失败'
        }
      }
      await attachPending()
    } finally {
      loadingTree.value = false
      reloadPromise = null
    }
  })()
  return reloadPromise
}

/**
 * 地图就绪：接管客户端；若图层已注册则重新上图（重连后恢复）。
 *
 * @param {object} client embed 客户端
 */
async function onMapReady(client) {
  embedClient.value = client || (mapRef.value && mapRef.value.getClient ? mapRef.value.getClient() : null)
  mapReady.value = true
  mapError.value = ''
  await applyPendingMapCommand(embedClient.value)
  if (!stack.layers.value.length) {
    await reloadLayers()
  } else {
    await attachPending()
  }
}

/**
 * 消费检索页写入的一次性视图指令（portal-map-command）。
 * 检索页与地图页是两个路由，iframe 在切换路由时会重建；地图就绪后执行并删除，
 * 避免刷新同一标签页时反复回到检索结果位置。
 */
async function applyPendingMapCommand(client) {
  if (!client || typeof client.setView !== 'function') return
  let command = null
  try {
    const raw = sessionStorage.getItem('portal-map-command')
    if (!raw) return
    sessionStorage.removeItem('portal-map-command')
    command = JSON.parse(raw)
  } catch (e) {
    return
  }
  if (!command || typeof command !== 'object') return
  // 超过十分钟的旧指令不再执行，防止旧标签页恢复后误跳
  if (command.ts && Date.now() - Number(command.ts) > 10 * 60 * 1000) return
  try {
    if (Array.isArray(command.center) && command.center.length === 2) {
      await client.setView({ center: command.center, zoom: Number(command.zoom) || 15 })
    } else if (Array.isArray(command.bbox) && command.bbox.length === 4) {
      const [minLon, minLat, maxLon, maxLat] = command.bbox.map(Number)
      const center = [(minLon + maxLon) / 2, (minLat + maxLat) / 2]
      const span = Math.max(maxLon - minLon, maxLat - minLat)
      const zoom = span > 0 ? Math.max(3, Math.min(18, Math.floor(Math.log2(360 / span)))) : 15
      await client.setView({ center, zoom })
    }
  } catch (e) {
    ElMessage.warning('视图定位失败：' + ((e && e.message) || '未知原因'))
  }
}

/**
 * 把「已知服务地址但还没上图」的图层逐个 attach。
 *
 * 清单加载与地图握手谁先完成都有可能，两边都调这个函数，重复调用无副作用
 * （loaded 的图层跳过）。
 */
async function attachPending() {
  if (!embedClient.value) return
  for (const item of stack.layers.value) {
    if (!item.serviceUrl || item.loaded) continue
    // 之前的「地图未就绪」是时序问题，不是图层缺陷：重试前清掉
    if (item.error === '地图未就绪') item.error = ''
    await stack.attach(item.id, item.serviceUrl)
  }
}

/** 单层勾选 → 显隐 */
async function onToggle(id, visible) {
  await stack.setVisible(id, visible)
}

/** 多选批量显隐 */
async function onBatch(ids, visible) {
  await stack.setVisibleBatch(ids, visible)
  ElMessage.success(visible ? '已显示所选图层' : '已隐藏所选图层')
}

/** 拖拽排序：重建图层栈 */
async function onReorder(from, to) {
  await stack.move(from, to)
}

/**
 * 定位：优先用已加载图层的范围，没有则退化为默认视图。
 *
 * @param {Array<string>} ids 图层 id
 */
async function onLocate(ids) {
  const client = embedClient.value
  if (!client) return
  const targets = stack.layers.value.filter((l) => ids.includes(l.id))
  if (!targets.length) return
  try {
    for (const item of targets) {
      if (!item.visible) {
        await client.setLayerVisibility(item.id, true)
      }
    }
    await client.setView({ center: DEFAULT_VIEW.center, zoom: DEFAULT_VIEW.zoom + 1 })
    ElMessage.success('已定位到图层范围')
  } catch (e) {
    ElMessage.warning('定位失败：' + ((e && e.message) || '未知原因'))
  }
}

/**
 * 地图连接失败：只提示，不阻断页面。
 *
 * @param {Error} err 错误
 */
function onMapError(err) {
  mapReady.value = false
  mapError.value = '地图应用连接失败：' + ((err && err.message) || '未知原因')
}

/** 重试连接 */
function retryMap() {
  mapError.value = ''
  mapReady.value = false
  window.location.reload()
}

onMounted(() => {
  // 清单与地图握手并行：谁先完成都调 attachPending，重复调用无副作用
  void reloadLayers()
})
</script>

<style lang="scss" scoped>
.map-page {
  display: flex;
  height: 100%;
  background: #dde5ef;
}

.map-page__tree {
  width: 300px;
  flex: 0 0 300px;
  min-height: 0;
}

.map-page__canvas {
  position: relative;
  flex: 1;
  min-width: 0;
}

.map-page__hint {
  position: absolute;
  left: 14px;
  bottom: 18px;
  z-index: 5;
  padding: 6px 12px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.94);
  border: 1px solid var(--portal-border);
  color: var(--portal-text-secondary);
  font-size: 12px;
}

.map-page__error {
  position: absolute;
  bottom: 18px;
  left: 50%;
  transform: translateX(-50%);
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 16px;
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.97);
  border: 1px solid #fbc4c4;
  color: #d63031;
  box-shadow: 0 6px 20px rgba(15, 34, 64, 0.12);
  font-size: 13px;
}
</style>
