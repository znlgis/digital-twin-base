<template>
  <!--
    方案详情与回放（§7.5 表 7-6 的门户侧；§5.6 F7-07）。

    与管理端版本抽屉的差异：门户面向「复盘观看」，管理端面向「版本管理」。
    因此这里把版本切换放在左侧时间线、把回放控件放在底部，地图占满中间——
    观看时不应该让表格抢走视线。
  -->
  <div class="emg-scheme-view">
    <header class="emg-scheme-view__header">
      <div class="emg-scheme-view__title">
        <span>{{ detail?.schemeName || '标绘方案' }}</span>
        <el-tag v-if="detail?.eventType" size="small">{{ detail.eventType }}</el-tag>
        <el-tag size="small" type="info">v{{ versionNo || '—' }}</el-tag>
      </div>
      <div class="emg-scheme-view__actions">
        <span v-if="replaying" class="emg-scheme-view__replay-tag">回放中（只读）</span>
        <el-button size="small" @click="back">返回</el-button>
      </div>
    </header>

    <div class="emg-scheme-view__body">
      <aside class="emg-scheme-view__versions">
        <div class="emg-scheme-view__section-head">版本</div>
        <div
          v-for="item in versions"
          :key="item.versionNo"
          class="emg-scheme-view__version"
          :class="{ 'is-active': item.versionNo === versionNo }"
          @click="selectVersion(item)"
        >
          <span>v{{ item.versionNo }}</span>
          <span class="emg-scheme-view__muted">{{ item.plotCount ?? 0 }} 图形</span>
        </div>
        <el-empty v-if="!versions.length" description="暂无版本" :image-size="48" />
      </aside>

      <section class="emg-scheme-view__map" ref="mapBoxRef">
        <MapFrame
          ref="mapFrameRef"
          :src="MAP_SRC"
          :origin="MAP_ORIGIN"
          :initial-view="DEFAULT_VIEW"
          @ready="onMapReady"
        />
        <div v-if="overlayReady" class="emg-scheme-view__overlay">
          <EmgPlotLayer
            :plots="plots"
            :selected-ids="selectedIds"
            :size="viewport.size.value"
            :project="projectCoord"
            @select="onSelect"
          />
        </div>

        <div class="emg-scheme-view__controls">
          <el-button size="small" :disabled="playing" @click="startPlay">播放</el-button>
          <el-button size="small" :disabled="!playing" @click="pause">暂停</el-button>
          <el-button size="small" :disabled="playing" @click="step">单步</el-button>
          <el-select :model-value="speed" size="small" style="width: 86px"
                     @change="(v) => (replay.speed.value = v)">
            <el-option label="1 倍速" :value="1" />
            <el-option label="2 倍速" :value="2" />
            <el-option label="4 倍速" :value="4" />
            <el-option label="8 倍速" :value="8" />
          </el-select>
          <span class="emg-scheme-view__counter">{{ replay.cursor.value }} / {{ replay.queue.value.length }}</span>
        </div>
      </section>

      <aside class="emg-scheme-view__events">
        <div class="emg-scheme-view__section-head">
          回放事件（{{ replay.queue.value.length }}）
        </div>
        <el-scrollbar class="emg-scheme-view__event-scroll">
          <div
            v-for="(item, index) in replay.queue.value"
            :key="item.seq || index"
            class="emg-scheme-view__event"
            :class="{ 'is-applied': index + 1 <= replay.cursor.value }"
            @click="seekTo(index + 1)"
          >
            <el-tag size="small" type="info">{{ opTypeLabel(item) }}</el-tag>
            <span class="emg-scheme-view__muted">seq {{ item.seq }}</span>
          </div>
          <el-empty v-if="!replay.queue.value.length" description="暂无回放数据" :image-size="48" />
        </el-scrollbar>
      </aside>
    </div>
  </div>
</template>

<script setup name="EmgSchemeView">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import MapFrame from '@/components/map/MapFrame.vue'
import EmgPlotLayer from '@/components/emg/EmgPlotLayer.vue'
import { MAP_SRC, MAP_ORIGIN, DEFAULT_VIEW } from '@/config'
import { listSchemeVersion, getSchemeVersion, getSchemeReplay } from '@/api/emg/scheme'
import { useEmgViewport } from '@/composables/emg/useEmgViewport'
import { useReplay } from '@/composables/emg/useReplay'

const route = useRoute()
const router = useRouter()

const schemeId = route.params.schemeId
const versions = ref([])
const versionNo = ref(null)
const detail = ref(null)
const plots = ref([])
const selectedIds = ref([])
const viewport = useEmgViewport()
const mapReady = ref(false)
const mapBoxRef = ref(null)
const mapFrameRef = ref(null)

/**
 * 回放的状态迁移：方案回放不需要房间 store，直接改本地 plots 数组。
 *
 * <p>与实时同步共用「迁移语义」（add/update/delete），但存储不同：
 * 回放是只读视图，写进房间 store 会污染实时数据。</p>
 */
const replay = useReplay({
  dispatch: (envelope) => applyEnvelope(envelope)
})

const playing = computed(() => replay.playing.value)
const replaying = computed(() => replay.cursor.value > 0)
const overlayReady = computed(() => mapReady.value && viewport.supported.value && viewport.size.value.width > 0)

function projectCoord(coordinate) {
  return viewport.projectCoord(coordinate)
}

/** 应用一条回放事件到本地图形数组 */
function applyEnvelope(envelope) {
  const payload = envelope?.payload || {}
  if (envelope?.type === 'PLOT_ADD' && payload.plot) {
    const exists = plots.value.some((p) => p.plotId === payload.plot.plotId)
    if (!exists) plots.value = [...plots.value, payload.plot]
    return
  }
  if (envelope?.type === 'PLOT_UPDATE' && payload.plotId) {
    plots.value = plots.value.map((p) => (p.plotId === payload.plotId ? { ...p, ...(payload.patch || {}) } : p))
    return
  }
  if (envelope?.type === 'PLOT_DELETE' && payload.plotId) {
    plots.value = plots.value.filter((p) => p.plotId !== payload.plotId)
  }
}

/** 版本快照首帧（重置回放时还原） */
const basePlots = ref([])

/**
 * 从版本快照提取图形数组。
 *
 * <p>snapshot 是后端 JsonNode，可能是数组、{plots:[...]} 或 FeatureCollection；
 * 三种形态都兼容，避免「快照存在但地图空白」这种最难排查的情况。</p>
 */
function plotsOf(snapshot) {
  if (!snapshot) return []
  if (Array.isArray(snapshot)) return snapshot
  if (Array.isArray(snapshot.plots)) return snapshot.plots
  if (snapshot.type === 'FeatureCollection' && Array.isArray(snapshot.features)) {
    return snapshot.features.map((feature) => ({
      plotId: feature.id || feature.properties?.plotId,
      plotType: feature.properties?.plotType || 'ICON',
      geom: feature.geometry,
      style: feature.properties?.style || {},
      zindex: feature.properties?.zindex ?? 100,
      visible: true
    }))
  }
  return []
}

/** 重置到首帧（版本快照） */
function resetToBase() {
  plots.value = basePlots.value.map((plot) => ({ ...plot }))
}

async function loadVersions() {
  try {
    const res = await listSchemeVersion(schemeId)
    versions.value = res.data || []
    const latest = versions.value.reduce((a, b) => ((b.versionNo || 0) > (a.versionNo || 0) ? b : a), {})
    if (latest && latest.versionNo) await selectVersion(latest)
  } catch (e) {
    ElMessage.warning('版本列表加载失败')
  }
}

/** 选版本：拉详情（首帧）与回放数据，然后重置回放 */
async function selectVersion(item) {
  replay.pause()
  versionNo.value = item.versionNo
  selectedIds.value = []
  try {
    const [detailRes, replayRes] = await Promise.all([
      getSchemeVersion(schemeId, item.versionNo),
      // 后端重放只支持游标（afterSeq/pageSize）；版本首帧在 E703 的 snapshot 里
      getSchemeReplay(schemeId, { pageSize: 500 })
    ])
    detail.value = detailRes.data?.scheme || detailRes.data || null
    basePlots.value = plotsOf(detailRes.data?.snapshot)
    resetToBase()
    replay.load(replayRes.data?.events || [])
  } catch (e) {
    // 6025/6114 由 request 拦截器统一提示
    plots.value = []
  }
}

function startPlay() {
  replay.play()
}

function pause() {
  replay.pause()
}

function step() {
  replay.step()
}

function seekTo(index) {
  replay.seek(index, resetToBase)
}

function onSelect(plotId) {
  selectedIds.value = [plotId]
}

function opTypeLabel(envelope) {
  const payload = envelope?.payload || {}
  const type = payload.opType || envelope?.type || ''
  return {
    CREATE: '新增', UPDATE: '修改', DELETE: '删除', MOVE: '移动',
    HIDE: '隐藏', SHOW: '显示', LOCK: '锁定', UNLOCK: '解锁',
    ZINDEX: '层级', PERM: '授权', ACTION: '动作',
    ROOM_STATE: '房间状态', PLOT_ADD: '新增', PLOT_UPDATE: '修改', PLOT_DELETE: '删除'
  }[type] || type || '—'
}

function back() {
  router.back()
}

async function onMapReady(instance) {
  mapReady.value = true
  await viewport.attach(instance)
  viewport.bindElement(mapBoxRef.value)
}

onMounted(loadVersions)
onBeforeUnmount(() => {
  replay.pause()
})
</script>

<style lang="scss" scoped>
.emg-scheme-view {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;

  &__header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    padding: 8px 14px;
    background: #0f2a4a;
    color: #e8f0fa;
  }

  &__title {
    display: flex;
    align-items: center;
    gap: 8px;
    font-weight: 600;
  }

  &__actions {
    display: flex;
    align-items: center;
    gap: 8px;
  }

  &__replay-tag {
    font-size: 12px;
    color: #e6a23c;
  }

  &__body {
    flex: 1;
    display: flex;
    min-height: 0;
  }

  &__versions {
    width: 176px;
    flex: 0 0 auto;
    border-right: 1px solid var(--el-border-color-lighter);
    padding: 8px;
    overflow-y: auto;
  }

  &__version {
    display: flex;
    justify-content: space-between;
    padding: 6px 8px;
    border-radius: 4px;
    cursor: pointer;
    font-size: 13px;

    &:hover {
      background: var(--el-fill-color-light);
    }

    &.is-active {
      background: var(--el-color-primary-light-9);
      color: var(--el-color-primary);
    }
  }

  &__map {
    position: relative;
    flex: 1;
    min-width: 0;
  }

  &__overlay {
    position: absolute;
    inset: 0;
    overflow: hidden;
  }

  &__controls {
    position: absolute;
    left: 50%;
    bottom: 16px;
    transform: translateX(-50%);
    display: flex;
    align-items: center;
    gap: 8px;
    padding: 8px 12px;
    background: rgba(15, 42, 74, 0.92);
    border-radius: 8px;
  }

  &__counter {
    color: #b7c9dd;
    font-size: 12px;
  }

  &__events {
    width: 260px;
    flex: 0 0 auto;
    border-left: 1px solid var(--el-border-color-lighter);
    display: flex;
    flex-direction: column;
    min-height: 0;
    padding: 8px;
  }

  &__event-scroll {
    flex: 1;
    min-height: 0;
  }

  &__event {
    display: flex;
    align-items: center;
    justify-content: space-between;
    padding: 4px 6px;
    font-size: 12px;
    cursor: pointer;
    border-radius: 4px;
    opacity: 0.55;

    &.is-applied {
      opacity: 1;
      background: var(--el-color-primary-light-9);
    }
  }

  &__section-head {
    font-weight: 600;
    font-size: 13px;
    margin-bottom: 6px;
  }

  &__muted {
    color: #909399;
    font-size: 12px;
  }
}
</style>