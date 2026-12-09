<template>
  <!--
    GIS 地图主页面（宿主页）。

    依据：详细设计 §7.3（宿主业务界面设计）。
    职责：宿主页只负责业务界面与通信，地图渲染全部交给 iframe 内的 GeoLibre；
          本页不引入任何地图渲染库。
    当前状态：P0 骨架 —— 地图容器 + 图层树占位 + 视图状态栏；
              图层树、检索面板、任务中心在 P1/P3 阶段接入后端接口。
  -->
  <div class="gis-map-page">
    <!-- 左侧：图层树（P1 接入 API-101 后替换为真实数据） -->
    <aside class="gis-map-page__side">
      <div class="gis-map-page__side-header">
        <span>图层目录</span>
        <el-button link type="primary" size="small" @click="loadCatalog">刷新</el-button>
      </div>
      <el-empty v-if="catalogEmpty" description="暂无图层" :image-size="60" />
      <el-tree
        v-else
        :data="catalog"
        :props="{ label: 'catalogName', children: 'children' }"
        default-expand-all
        node-key="catalogId"
      />
    </aside>

    <!-- 右侧：地图 -->
    <section class="gis-map-page__main">
      <MapFrame
        ref="mapRef"
        :src="mapSrc"
        :origin="mapOrigin"
        :initial-view="initialView"
        @ready="onMapReady"
        @selectionChanged="onSelectionChanged"
        @featuresChanged="onFeaturesChanged"
        @error="onMapError"
      />

      <!-- 底部状态栏：渲染引擎与视口，用于联调时快速确认通信是否正常 -->
      <footer class="gis-map-page__status">
        <span>引擎：{{ renderer || '连接中…' }}</span>
        <span v-if="viewport">中心：[{{ fmt(viewport.center?.[0]) }}, {{ fmt(viewport.center?.[1]) }}]　缩放：{{ fmt(viewport.zoom, 2) }}</span>
        <span v-if="selection">已选要素：{{ selection.featureIds?.length || 0 }}</span>
      </footer>
    </section>
  </div>
</template>

<script setup name="GisMap">
import { ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import MapFrame from '@/components/map/MapFrame'
import { listCatalogTree } from '@/api/gis/catalog'

/** GeoLibre 应用地址与源，生产环境由 Nginx 反代并改为同源 */
const mapSrc = import.meta.env.VITE_GEOLIBRE_SRC || 'http://127.0.0.1:8081/'
const mapOrigin = import.meta.env.VITE_GEOLIBRE_ORIGIN || 'http://127.0.0.1:8081'

/** 默认视图：佛山市域范围 */
const initialView = { center: [113.12, 23.02], zoom: 10 }

const mapRef = ref(null)
const renderer = ref('')
const viewport = ref(null)
const selection = ref(null)
const catalog = ref([])
const catalogEmpty = ref(true)

/** 地图连接成功：读取引擎与视口，作为通信自检 */
async function onMapReady(client) {
  try {
    renderer.value = await client.getRenderer()
    viewport.value = await client.getViewport()
  } catch (e) {
    ElMessage.warning('地图通信异常：' + (e?.message || e))
  }
}

function onSelectionChanged(payload) {
  selection.value = payload
}

function onFeaturesChanged(payload) {
  // P3 阶段接入要素回写接口（API-501）
  console.info('[gis] 地图要素变化', payload)
}

function onMapError(err) {
  ElMessage.error('地图加载失败，可点击"单独打开地图"降级使用')
  console.error('[gis] 地图错误', err)
}

/** 加载图层目录树（后端接口未接入前保持空态） */
async function loadCatalog() {
  try {
    const res = await listCatalogTree()
    catalog.value = res?.data || []
    catalogEmpty.value = catalog.value.length === 0
  } catch (e) {
    // P0 阶段后端接口尚未实现，静默降级为空态，不打断页面
    catalogEmpty.value = true
  }
}

function fmt(v, digits = 4) {
  return typeof v === 'number' ? v.toFixed(digits) : '—'
}

onMounted(() => {
  loadCatalog()
})
</script>

<style lang="scss" scoped>
.gis-map-page {
  display: flex;
  height: calc(100vh - 84px);
  min-height: 480px;

  &__side {
    width: 260px;
    flex: 0 0 260px;
    border-right: 1px solid #e4e7ed;
    background: #fff;
    overflow: auto;
  }

  &__side-header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    padding: 10px 12px;
    font-weight: 600;
    border-bottom: 1px solid #f0f2f5;
  }

  &__main {
    flex: 1;
    display: flex;
    flex-direction: column;
    min-width: 0;
  }

  &__status {
    display: flex;
    gap: 18px;
    padding: 6px 12px;
    font-size: 12px;
    color: #909399;
    border-top: 1px solid #e4e7ed;
    background: #fafafa;
  }
}
</style>
