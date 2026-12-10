<template>
  <!--
    地图工作台（门户核心页）。

    版式：整页地图 + 左侧浮层（图层 / 书签两个页签）。
    地图渲染全部交给 iframe 内的 GeoLibre，本页不引入任何地图渲染库；
    图层目录、书签恢复都通过 embed 客户端与后端接口完成。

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

    <div class="portal-float-panel map-page__panel">
      <el-tabs v-model="activeTab" class="portal-float-panel__tabs">
        <el-tab-pane label="图层" name="layers">
          <div class="portal-float-panel__body">
            <div v-if="!mapReady" class="map-page__hint">
              <el-icon class="is-loading"><loading /></el-icon>
              地图加载中，图层列表稍后可用
            </div>
            <LayerTree v-else :embed-client="embedClient" />
          </div>
        </el-tab-pane>
        <el-tab-pane label="书签" name="bookmarks">
          <div class="portal-float-panel__body">
            <div v-if="!mapReady" class="map-page__hint">地图加载完成后可用</div>
            <BookmarkPanel v-else :embed-client="embedClient" />
          </div>
        </el-tab-pane>
      </el-tabs>
    </div>

    <div v-if="mapError" class="map-page__error">
      <el-icon><warning-filled /></el-icon>
      <span>{{ mapError }}</span>
      <el-button size="small" type="primary" @click="retryMap">重试</el-button>
    </div>
  </div>
</template>

<script setup name="PortalMap">
import { ref, shallowRef } from 'vue'
import { ElMessage } from 'element-plus'
import { Loading, WarningFilled } from '@element-plus/icons-vue'
import MapFrame from '@/components/map/MapFrame.vue'
import LayerTree from '@/components/gis/LayerTree.vue'
import BookmarkPanel from '@/components/gis/BookmarkPanel.vue'
import { MAP_SRC, MAP_ORIGIN, DEFAULT_VIEW } from '@/config'

const mapRef = ref(null)
const embedClient = shallowRef(null)
const mapReady = ref(false)
const mapError = ref('')
const activeTab = ref('layers')

/**
 * 地图连接成功：把 embed 客户端交给图层树与书签面板，并执行跨页带来的视图指令。
 *
 * @param {object} client @geolibre/embed 客户端实例
 */
function onMapReady(client) {
  embedClient.value = client || (mapRef.value && mapRef.value.getClient ? mapRef.value.getClient() : null)
  mapReady.value = true
  mapError.value = ''
  applyPendingCommand(embedClient.value)
}

/**
 * 执行检索页留下的「一次性视图指令」。
 *
 * 检索页与地图页是两个路由，iframe 会随路由卸载重建，因此跨页定位不用全局变量，
 * 而是把 { bbox } 或 { center, zoom } 写进 sessionStorage，地图就绪后消费即删。
 * 只消费 30 秒内的指令，避免用户刷新页面后被一条旧定位「拽走」。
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
 * 地图连接失败：只提示，不阻断页面（可点重试或单独打开地图降级）。
 *
 * @param {Error} err 错误
 */
function onMapError(err) {
  mapReady.value = false
  mapError.value = '地图应用连接失败：' + ((err && err.message) || '未知原因')
  ElMessage.error('地图加载失败，可点击「重试」或在管理端确认地图服务状态')
}

/**
 * 重试连接。
 */
function retryMap() {
  mapError.value = ''
  mapReady.value = false
  // MapFrame 内部保留重试入口，重新挂载由它自己的错误面板处理；此处只刷新页面级状态
  window.location.reload()
}
</script>

<style lang="scss" scoped>
.map-page {
  position: relative;
  height: 100%;
  background: #dde5ef;
}

.map-page__panel {
  top: 14px;
  left: 14px;
  width: 320px;
  max-height: calc(100% - 28px);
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
