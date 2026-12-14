<template>
  <!--
    回放控制条（管理端版本详情与门户方案详情共用同一套交互规则）。

    组件是纯展示：所有数据由父组件拉取后传入，播放节奏由父组件定时器驱动。
    为什么把定时器留在父组件/组合式函数里：回放要作用于地图图层（请求地图定位、
    高亮），组件拿不到地图句柄；把状态机放在 composable 里才能被实时通道复用。
  -->
  <div class="emg-replay">
    <div class="emg-replay__controls">
      <el-button size="small" :disabled="!events.length || playing" @click="emit('play')">
        <el-icon><video-play /></el-icon> 播放
      </el-button>
      <el-button size="small" :disabled="!playing" @click="emit('pause')">
        <el-icon><video-pause /></el-icon> 暂停
      </el-button>
      <el-button size="small" :disabled="!events.length || playing" @click="emit('step')">单步</el-button>
      <el-select
        :model-value="speed"
        size="small"
        style="width: 92px"
        @change="(v) => emit('speedChange', v)"
      >
        <el-option label="1 倍速" :value="1" />
        <el-option label="2 倍速" :value="2" />
        <el-option label="4 倍速" :value="4" />
        <el-option label="8 倍速" :value="8" />
      </el-select>
      <span class="emg-replay__counter">{{ cursor }} / {{ events.length }}</span>
      <span v-if="collapsedCount > 0" class="emg-replay__badge">
        已折叠 {{ collapsedCount }} 处长时间空档
      </span>
    </div>

    <div class="emg-replay__track" ref="trackRef" @click="onTrackClick">
      <div class="emg-replay__bar" :style="{ width: percent + '%' }"></div>
      <div
        v-for="(item, index) in events"
        :key="(item.logId || item.seq) + '-' + index"
        class="emg-replay__tick"
        :class="{ 'is-active': index + 1 === cursor }"
        :style="{ left: ((index + 1) / events.length * 100) + '%' }"
        :title="tickTitle(item)"
      />
    </div>

    <div v-if="current" class="emg-replay__current">
      <el-tag size="small" type="info">{{ opTypeLabel(current.opType) }}</el-tag>
      <span>{{ current.operatorName || '—' }}</span>
      <span class="emg-replay__muted">{{ current.opTime }}</span>
      <span class="emg-replay__muted">seq {{ current.seq || current.seqNo }}</span>
    </div>
    <el-empty v-else description="暂无回放数据" :image-size="48" />
  </div>
</template>

<script setup name="ReplayTimeline">
import { computed, ref } from 'vue'
import { VideoPlay, VideoPause } from '@element-plus/icons-vue'

const props = defineProps({
  /** 回放事件序列（E712 / E804 返回的信封数组） */
  events: { type: Array, default: () => [] },
  /** 播放游标（已应用的事件条数，1 基） */
  cursor: { type: Number, default: 0 },
  playing: { type: Boolean, default: false },
  speed: { type: Number, default: 1 }
})

const emit = defineEmits(['play', 'pause', 'step', 'speedChange', 'seek'])

const trackRef = ref(null)

const percent = computed(() => {
  if (!props.events.length) return 0
  return Math.min(100, (props.cursor / props.events.length) * 100)
})

const current = computed(() => {
  if (props.cursor <= 0 || props.cursor > props.events.length) return null
  return infoOf(props.events[props.cursor - 1])
})

/**
 * 折叠空档计数。
 *
 * <p>§8.3 要求相邻记录间隔超过 3 秒折叠为 0.3 秒，并在界面明示。
 * 折叠本身由播放器实现；这里只统计发生过多少次折叠，让用户知道
 * 「播放比实际过程快」不是漏帧。</p>
 */
const collapsedCount = computed(() => {
  let count = 0
  for (let i = 1; i < props.events.length; i++) {
    const prev = timestampOf(props.events[i - 1])
    const next = timestampOf(props.events[i])
    if (prev && next && next - prev > 3000) count++
  }
  return count
})

/** 取事件载荷：信封结构是 { type, seq, ts, payload } */
function payloadOf(envelope) {
  return (envelope && envelope.payload) || envelope || {}
}

function infoOf(envelope) {
  const payload = payloadOf(envelope)
  return {
    opType: payload.opType || envelope.type || '',
    operatorName: payload.operatorName || payload.userName || '',
    opTime: payload.opTime || (envelope.ts ? new Date(envelope.ts).toLocaleString() : ''),
    seq: envelope.seq
  }
}

function timestampOf(envelope) {
  const payload = payloadOf(envelope)
  if (payload.opTime) {
    const t = Date.parse(payload.opTime)
    if (!Number.isNaN(t)) return t
  }
  return envelope && envelope.ts ? Number(envelope.ts) : 0
}

function tickTitle(envelope) {
  const info = infoOf(envelope)
  return (info.opType || '') + ' · ' + (info.operatorName || '') + ' · ' + (info.seq || '')
}

/** 按位置跳转：序号输入框之外的主要跳转入口 */
function onTrackClick(event) {
  if (!props.events.length) return
  const rect = event.currentTarget.getBoundingClientRect()
  const ratio = Math.min(1, Math.max(0, (event.clientX - rect.left) / rect.width))
  emit('seek', Math.max(1, Math.round(ratio * props.events.length)))
}

/** 操作类型中文名（与 §5.4 表 5-4 一致） */
function opTypeLabel(opType) {
  return {
    CREATE: '新增', UPDATE: '修改', DELETE: '删除', MOVE: '移动',
    HIDE: '隐藏', SHOW: '显示', LOCK: '锁定', UNLOCK: '解锁',
    ZINDEX: '层级', PERM: '授权', ACTION: '动作'
  }[opType] || opType || '—'
}
</script>

<style lang="scss" scoped>
.emg-replay {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  padding: 10px 12px;

  &__controls {
    display: flex;
    align-items: center;
    gap: 8px;
    flex-wrap: wrap;
  }

  &__counter {
    font-size: 12px;
    color: #606266;
  }

  &__badge {
    font-size: 12px;
    color: #e6a23c;
  }

  &__track {
    position: relative;
    height: 10px;
    margin: 10px 0;
    background: var(--el-fill-color-light);
    border-radius: 999px;
    cursor: pointer;
  }

  &__bar {
    position: absolute;
    inset: 0 auto 0 0;
    background: var(--el-color-primary-light-5);
    border-radius: 999px;
  }

  &__tick {
    position: absolute;
    top: -2px;
    width: 2px;
    height: 14px;
    background: var(--el-color-primary);
    opacity: 0.5;

    &.is-active {
      width: 4px;
      opacity: 1;
    }
  }

  &__current {
    display: flex;
    align-items: center;
    gap: 8px;
    font-size: 12px;
  }

  &__muted {
    color: #909399;
  }
}
</style>
