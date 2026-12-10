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
        @featuresChanged="onFeaturesChanged"
        @error="onMapError"
      />
      <!-- 不订阅 selectionChanged：原先只用于底部状态栏显示"已选要素"，
           状态栏移除后无消费方。将来若要在地图外展示选中要素，在此恢复订阅。 -->

      <!--
        不设宿主页状态栏：GeoLibre 自带 StatusBar（底部已显示坐标、缩放、
        视点高度、方位角、俯仰角、边界框），再叠一行宿主状态栏属于重复信息。
      -->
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
const catalog = ref([])
const catalogEmpty = ref(true)

/**
 * 地图连接成功。
 *
 * 曾经在这里读取 getRenderer() / getViewport() 用于底部状态栏展示，
 * 状态栏移除后不再需要发起这两个请求 —— 少两次跨 iframe 通信，
 * 地图首屏也少一次等待。
 */
function onMapReady() {}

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

}
</style>
