<template>
  <!--
    地图容器：以 iframe 承载 GeoLibre 地图应用。

    设计依据：解决方案 §4.4.1、详细设计 §7.2.1 / §7.2.2。
    约束：
      1. GeoLibre 是独立应用而非组件库，只能 iframe 集成，不改造上游源码；
      2. 宿主页不引入地图渲染库（maplibre-gl / cesium 不进宿主 bundle）；
      3. 连接失败降级为独立窗口，不阻断宿主业务；
      4. 卸载时必须释放事件订阅，防止跨页监听泄漏（契约测试项之一）。
  -->
  <div class="map-frame" :class="{ 'is-loading': loading, 'is-error': !!error }">
    <iframe
      ref="frameRef"
      :src="frameSrc"
      class="map-frame__iframe"
      allow="fullscreen; clipboard-write"
      referrerpolicy="no-referrer"
      title="二三维地图"
    />

    <div v-if="loading" class="map-frame__mask">
      <el-icon class="is-loading"><Loading /></el-icon>
      <span>地图加载中…</span>
    </div>

    <div v-if="error" class="map-frame__mask map-frame__mask--error">
      <el-icon><WarningFilled /></el-icon>
      <span>{{ error }}</span>
      <div class="map-frame__actions">
        <el-button size="small" type="primary" @click="openStandalone">单独打开地图</el-button>
        <el-button size="small" @click="retry">重试</el-button>
      </div>
    </div>
  </div>
</template>

<script setup name="MapFrame">
import { ref, shallowRef, onMounted, onBeforeUnmount } from 'vue'
import { Loading, WarningFilled } from '@element-plus/icons-vue'
import { connect, subscribe } from './embedClient'

const props = defineProps({
  /** GeoLibre 应用地址。开发期可用 vite 的 /geo 代理，生产由 Nginx 反代 */
  src: { type: String, default: 'http://127.0.0.1:8081/' },
  /** GeoLibre 应用的确切源，必须与 deployment.json 的 embedOrigins 白名单一致 */
  origin: { type: String, default: 'http://127.0.0.1:8081' },
  /** 连接后自动跳转的视图 */
  initialView: { type: Object, default: null }
})

const emit = defineEmits(['ready', 'selectionChanged', 'featuresChanged', 'error'])

const frameRef = ref(null)
const client = shallowRef(null)
const loading = ref(true)
const error = ref('')
/** 取消订阅函数集合，卸载时统一调用 */
const unsubscribers = []

/** 建立连接、订阅事件、应用初始视图 */
async function init() {
  loading.value = true
  error.value = ''
  try {
    const instance = await connect(frameRef.value, props.origin)
    client.value = instance

    // 事件订阅：必须保存取消函数
    unsubscribers.push(
      subscribe(instance, 'selectionChanged', (payload) => emit('selectionChanged', payload)),
      subscribe(instance, 'featuresChanged', (payload) => emit('featuresChanged', payload)),
      subscribe(instance, 'rendererchange', (payload) => emit('rendererchange', payload))
    )

    if (props.initialView) {
      await instance.setView(props.initialView)
    }

    loading.value = false
    emit('ready', instance)
  } catch (err) {
    loading.value = false
    error.value = '地图应用连接失败：' + ((err && err.message) || '未知原因')
    emit('error', err)
  }
}

/** 降级：无法嵌入时用独立窗口打开 */
function openStandalone() {
  window.open(props.src, '_blank', 'noopener')
}

/** 重试连接 */
function retry() {
  teardown()
  init()
}

/** 释放订阅与客户端 */
function teardown() {
  unsubscribers.forEach((fn) => { try { fn() } catch (e) { /* 忽略重复释放 */ } })
  unsubscribers.length = 0
  client.value = null
}

onMounted(init)
onBeforeUnmount(teardown)

/* 对外暴露常用命令，父组件通过 ref 调用 */
defineExpose({
  getClient: () => client.value,
  setView: (view) => client.value?.setView(view),
  listLayers: () => client.value?.listLayers(),
  setLayerVisibility: (id, v) => client.value?.setLayerVisibility(id, v),
  addData: (url, opts) => client.value?.addData(url, opts),
  getRenderer: () => client.value?.getRenderer(),
  getViewport: () => client.value?.getViewport()
})
</script>

<style lang="scss" scoped>
.map-frame {
  position: relative;
  width: 100%;
  height: 100%;
  min-height: 320px;
  background: #f5f7fa;

  &__iframe {
    width: 100%;
    height: 100%;
    border: 0;
    display: block;
  }

  &__mask {
    position: absolute;
    inset: 0;
    display: flex;
    flex-direction: column;
    gap: 12px;
    align-items: center;
    justify-content: center;
    background: rgba(255, 255, 255, 0.94);
    color: #606266;

    &--error {
      color: #f56c6c;
    }
  }

  &__actions {
    display: flex;
    gap: 8px;
  }
}
</style>
