<template>
  <!--
    地图工作台（门户核心页）。

    版式：整页地图 + 右下角书签抽屉。图层显隐/透明度/排序全部交给 GeoLibre 自带图层面板，
    门户不再放第二棵树（原先左下角浮层与 GeoLibre 左侧树重复、互相遮挡）。

    门户职责收敛为两件地图外壳的事：
      1. 握手完成后把当前用户可见的图层自动 addData 上图（GeoLibre 面板里就能看到并操作）；
      2. 书签保存/恢复（个人视图记录）。

    可见图层范围由后端按当前用户过滤（§7.3.2），前端不做二次裁剪。
  -->
  <div class="map-page">
    <MapFrame
      ref="mapRef"
      :src="MAP_SRC"
      :origin="MAP_ORIGIN"
      :initial-view="DEFAULT_VIEW"
      @ready="onMapReady"
      @error="onMapError"
    />

    <!-- 图层加载状态：只提示，不占版面 -->
    <div v-if="layerLoadHint" class="map-page__layer-hint">
      <el-icon v-if="layerLoading" class="is-loading"><loading /></el-icon>
      <span>{{ layerLoadHint }}</span>
    </div>

    <!-- 书签：右下角抽屉，不与 GeoLibre 的面板抢位置 -->
    <div class="map-page__bookmark">
      <el-button class="map-page__bookmark-toggle" type="primary" @click="bookmarkOpen = !bookmarkOpen">
        <el-icon><collection /></el-icon>
        <span>书签</span>
      </el-button>
      <transition name="el-fade-in-linear">
        <div v-if="bookmarkOpen" class="map-page__bookmark-panel">
          <div class="map-page__bookmark-close">
            <el-button link size="small" @click="bookmarkOpen = false">收起</el-button>
          </div>
          <BookmarkPanel v-if="mapReady" :embed-client="embedClient" />
          <div v-else class="map-page__hint">地图加载完成后可用</div>
        </div>
      </transition>
    </div>

    <div v-if="mapError" class="map-page__error">
      <el-icon><warning-filled /></el-icon>
      <span>{{ mapError }}</span>
      <el-button size="small" type="primary" @click="retryMap">重试</el-button>
    </div>
  </div>
</template>

<script setup name="PortalMap">
import { computed, ref, shallowRef } from 'vue'
import { ElMessage } from 'element-plus'
import { Collection, Loading, WarningFilled } from '@element-plus/icons-vue'
import MapFrame from '@/components/map/MapFrame.vue'
import BookmarkPanel from '@/components/gis/BookmarkPanel.vue'
import { useLayerAutoLoad } from '@/composables/useLayerAutoLoad'
import { MAP_SRC, MAP_ORIGIN, DEFAULT_VIEW } from '@/config'

const mapRef = ref(null)
const embedClient = shallowRef(null)
const mapReady = ref(false)
const mapError = ref('')
const bookmarkOpen = ref(false)

const layerAutoLoad = useLayerAutoLoad({
  getClient: () => embedClient.value,
  getOrigin: () => MAP_ORIGIN
})
const layerLoading = layerAutoLoad.loading
/** 图层加载提示文案：加载中 / 完成数 / 失败数，三元都给出明确数字 */
const layerLoadHint = computed(() => {
  if (!mapReady.value) return ''
  if (layerLoading.value) return '正在加载可见图层…'
  const loaded = layerAutoLoad.loadedLayerIds.value.length
  const failed = layerAutoLoad.failures.value.length
  const noData = layerAutoLoad.noDataLayers.value.length
  const notPublished = layerAutoLoad.notPublishedLayers.value.length
  if (loaded === 0 && failed === 0 && noData === 0 && notPublished === 0) return ''
  const parts = []
  if (loaded) parts.push('已加载 ' + loaded + ' 个图层')
  if (noData) parts.push(noData + ' 个当前视图无数据（未按 3857 发布）')
  if (notPublished) parts.push(notPublished + ' 个未发布服务')
  if (failed) parts.push(failed + ' 个加载失败')
  return parts.join('，') + (loaded ? '，可在左侧图层面板切换' : '')
})

/**
 * 地图连接成功：接管客户端，自动上图，并执行跨页带来的视图指令。
 *
 * @param {object} client @geolibre/embed 客户端实例
 */
async function onMapReady(client) {
  embedClient.value = client || (mapRef.value && mapRef.value.getClient ? mapRef.value.getClient() : null)
  mapReady.value = true
  mapError.value = ''
  // 图层自动上图与视图指令并行：定位不该等全部图层加载完
  void layerAutoLoad.loadAll()
  await applyPendingCommand(embedClient.value)
}

/**
 * 执行检索页留下的一次性视图指令（sessionStorage，消费即删）。
 *
 * @param {object} client embed 客户端
 */
async function applyPendingCommand(client) {
  const raw = sessionStorage.getItem('portal-map-command')
  if (!raw || !client || typeof client.setView !== 'function') {
    return
  }
  sessionStorage.removeItem('portal-map-command')
  try {
    const cmd = JSON.parse(raw)
    if (!cmd || Date.now() - (cmd.ts || 0) > 30 * 1000) {
      return
    }
    const view = cmd.bbox ? { bbox: cmd.bbox } : { center: cmd.center, zoom: cmd.zoom }
    await client.setView(view)
    ElMessage.success('已定位到检索结果范围')
  } catch (e) {
    // 视图指令是增强体验，失败不影响地图本身
    console.warn('[portal] 执行地图定位指令失败', e)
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
  ElMessage.error('地图加载失败，可点击「重试」或在管理端确认地图服务状态')
}

/** 重试连接 */
function retryMap() {
  mapError.value = ''
  mapReady.value = false
  window.location.reload()
}
</script>

<style lang="scss" scoped>
.map-page {
  position: relative;
  height: 100%;
  background: #dde5ef;
}

.map-page__layer-hint {
  position: absolute;
  top: 14px;
  left: 14px;
  z-index: 5;
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 6px 12px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.94);
  border: 1px solid var(--portal-border);
  color: var(--portal-text-secondary);
  font-size: 12px;
  box-shadow: 0 4px 14px rgba(15, 34, 64, 0.1);

  /* 移动端窄屏时让开 GeoLibre 顶栏控件 */
  @media (max-width: 720px) {
    display: none;
  }
}

.map-page__bookmark {
  position: absolute;
  right: 16px;
  bottom: 52px;
  z-index: 10;
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 10px;
}

.map-page__bookmark-toggle {
  border-radius: 999px;
  padding: 10px 16px;
}

.map-page__bookmark-panel {
  width: 320px;
  max-height: 420px;
  display: flex;
  flex-direction: column;
  padding: 10px;
  background: rgba(255, 255, 255, 0.97);
  border: 1px solid var(--portal-border);
  border-radius: 12px;
  box-shadow: 0 10px 30px rgba(15, 34, 64, 0.16);
  backdrop-filter: blur(4px);
}

.map-page__bookmark-close {
  display: flex;
  justify-content: flex-end;
}

.map-page__hint {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 14px 4px;
  color: var(--portal-text-secondary);
  font-size: 13px;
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
