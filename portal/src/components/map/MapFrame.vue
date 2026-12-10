<template>
  <!--
    地图容器：iframe 承载 GeoLibre，宿主不引入任何地图渲染库。
    连接、等待、订阅全部收敛在 utils/geoEmbed.js，本组件只负责状态与降级 UI。
  -->
  <div class="map-frame" :class="{ 'is-loading': loading, 'is-error': !!error }">
    <iframe
      ref="frameRef"
      :src="src"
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
import { onBeforeUnmount, onMounted, ref, shallowRef } from 'vue'
import { Loading, WarningFilled } from '@element-plus/icons-vue'
import { connectMap, subscribe, waitForFrameLoad } from '@/utils/geoEmbed'

const props = defineProps({
  /** GeoLibre 应用地址（开发直连容器，生产走同源 /geo/） */
  src: { type: String, required: true },
  /** GeoLibre 的源，必须与 deployment.json 的 embedOrigins 一致 */
  origin: { type: String, required: true },
  /** 连接后自动应用的视图 */
  initialView: { type: Object, default: null }
})

const emit = defineEmits(['ready', 'selectionChanged', 'featuresChanged', 'error'])

const frameRef = ref(null)
const client = shallowRef(null)
const loading = ref(true)
const error = ref('')
/** 取消订阅函数集合 */
let unsubscribers = []

/**
 * 建立连接并应用初始视图。
 *
 * 先等 iframe load 再握手：GeoLibre 的 embed API 在渲染引擎就绪后才发 ready，
 * onMounted 时 iframe 还是 about:blank（实测冷启动 15–25 秒）。
 */
async function init() {
  loading.value = true
  error.value = ''
  try {
    await waitForFrameLoad(frameRef.value)
    // 握手偶发超时（iframe 已渲染但 ready 消息晚到）：自动重连一次再报错
    let instance
    try {
      instance = await connectMap(frameRef.value, props.origin)
    } catch (firstErr) {
      console.warn('[portal] 地图握手超时，重试一次', firstErr)
      instance = await connectMap(frameRef.value, props.origin)
    }
    client.value = instance
    unsubscribers = [
      subscribe(instance, 'selectionChanged', (p) => emit('selectionChanged', p)),
      subscribe(instance, 'featuresChanged', (p) => emit('featuresChanged', p)),
      subscribe(instance, 'rendererchange', (p) => emit('rendererchange', p))
    ]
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

/** 连接失败时降级为独立窗口 */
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
  for (const fn of unsubscribers) {
    try {
      fn()
    } catch (e) {
      // 重复释放忽略
    }
  }
  unsubscribers = []
  client.value = null
}

onMounted(init)
onBeforeUnmount(teardown)

defineExpose({
  getClient: () => client.value,
  retry,
  setView: (view) => client.value?.setView(view),
  addData: (url, opts) => client.value?.addData(url, opts),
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
