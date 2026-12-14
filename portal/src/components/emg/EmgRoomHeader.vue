<template>
  <!--
    工作台顶栏（表 7-2：房间信息、在线数、连接状态）。

    状态文案必须直说「连接中/补拉中/已连接/重连中/已关闭」，而不是一个转圈图标：
    指挥现场网络抖动时，用户第一句话就是「掉线了没」，文案比动画有用。
  -->
  <header class="emg-room-header">
    <div class="emg-room-header__left">
      <span class="emg-room-header__title">{{ detail?.eventName || '协同房间' }}</span>
      <el-tag size="small" type="info">{{ detail?.roomNo || roomNo }}</el-tag>
      <el-tag v-if="detail?.eventType" size="small">{{ eventTypeLabel(detail.eventType) }}</el-tag>
    </div>

    <div class="emg-room-header__center">
      <span class="emg-room-header__status" :class="'is-' + status">
        <i class="emg-room-header__dot" />{{ statusLabel }}
      </span>
      <span v-if="mode === 'polling'" class="emg-room-header__hint">已降级为轮询补拉</span>
    </div>

    <div class="emg-room-header__right">
      <span class="emg-room-header__online">在线 {{ onlineCount }} 人</span>
      <el-tag size="small" :type="permType">{{ permLabel }}</el-tag>
      <el-button size="small" @click="emit('openTimeline')">留痕</el-button>
      <el-button size="small" @click="emit('exit')">退出</el-button>
    </div>
  </header>
</template>

<script setup name="EmgRoomHeader">
import { computed } from 'vue'

const props = defineProps({
  roomNo: { type: String, default: '' },
  /** 房间详情（E102） */
  detail: { type: Object, default: null },
  /** 连接状态（六态机） */
  status: { type: String, default: 'idle' },
  /** 传输模式 ws / polling */
  mode: { type: String, default: 'ws' },
  onlineCount: { type: Number, default: 0 },
  /** 我的权限档 */
  myPerm: { type: String, default: 'VIEW' }
})

const emit = defineEmits(['openTimeline', 'exit'])

const STATUS_LABELS = {
  idle: '未连接',
  connecting: '连接中',
  backfilling: '补拉中',
  connected: '已连接',
  reconnecting: '重连中',
  closed: '已关闭'
}

const statusLabel = computed(() => STATUS_LABELS[props.status] || props.status)

const permLabel = computed(() => ({
  VIEW: '只读', PLOT: '标绘', EDIT: '编辑'
}[props.myPerm] || props.myPerm))

const permType = computed(() => ({
  VIEW: 'info', PLOT: 'primary', EDIT: 'success'
}[props.myPerm] || 'info'))

function eventTypeLabel(value) {
  return {
    FIRE: '火灾', RESCUE: '救援', FLOOD: '防汛',
    ACCIDENT: '事故灾难', SECURITY: '安保维稳', DRILL: '演练'
  }[value] || value || ''
}
</script>

<style lang="scss" scoped>
.emg-room-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  height: 48px;
  padding: 0 14px;
  background: #0f2a4a;
  color: #e8f0fa;
  flex: 0 0 auto;

  &__left,
  &__right {
    display: flex;
    align-items: center;
    gap: 8px;
    min-width: 0;
  }

  &__title {
    font-size: 15px;
    font-weight: 600;
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
    max-width: 320px;
  }

  &__center {
    display: flex;
    align-items: center;
    gap: 8px;
  }

  &__status {
    display: inline-flex;
    align-items: center;
    gap: 6px;
    font-size: 12px;
    color: #b7c9dd;

    &.is-connected {
      color: #67c23a;
    }

    &.is-reconnecting,
    &.is-backfilling {
      color: #e6a23c;
    }

    &.is-closed {
      color: #f56c6c;
    }
  }

  &__dot {
    width: 8px;
    height: 8px;
    border-radius: 50%;
    background: currentColor;
  }

  &__hint {
    font-size: 12px;
    color: #e6a23c;
  }

  &__online {
    font-size: 13px;
    color: #b7c9dd;
  }
}
</style>
