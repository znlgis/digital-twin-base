<template>
  <!--
    留痕时间轴与回放面板（表 7-2 右侧抽屉；§5.4 F7-03/F7-10）。

    两块内容共用一条时间轴：正常态是「历史回溯」（点击定位/巡览），
    回放态是「按序号重放」。切换用顶部的模式开关，而不并排放两列——
    并排会让 1280 宽的现场屏无法同时看到地图与详情。
  -->
  <div class="emg-timeline-panel">
    <div class="emg-timeline-panel__head">
      <span>留痕</span>
      <div class="emg-timeline-panel__head-actions">
        <el-button size="small" @click="emit('refresh')">刷新</el-button>
        <el-button link size="small" @click="emit('close')">收起</el-button>
      </div>
    </div>

    <el-form :model="filter" size="small" class="emg-timeline-panel__filter" label-width="64px">
      <el-form-item label="操作人">
        <el-select v-model="filter.operatorId" clearable placeholder="全部" style="width: 100%"
                   @change="(v) => emit('filterChange', { ...filter, operatorId: v })">
          <el-option v-for="member in members" :key="member.userId"
                     :label="member.userName" :value="member.userId" />
        </el-select>
      </el-form-item>
      <el-form-item label="类型">
        <el-select v-model="filter.opType" clearable placeholder="全部" style="width: 100%"
                   @change="(v) => emit('filterChange', { ...filter, opType: v })">
          <el-option v-for="item in opTypes" :key="item.value" :label="item.label" :value="item.value" />
        </el-select>
      </el-form-item>
    </el-form>

    <div class="emg-timeline-panel__toolbar">
      <el-button size="small" :disabled="!canReplay || playing" @click="emit('play')">回放</el-button>
      <el-button size="small" :disabled="!playing" @click="emit('pause')">暂停</el-button>
      <el-button size="small" :disabled="playing" @click="emit('step')">单步</el-button>
      <el-select :model-value="speed" size="small" style="width: 86px"
                 @change="(v) => emit('speedChange', v)">
        <el-option label="1 倍速" :value="1" />
        <el-option label="2 倍速" :value="2" />
        <el-option label="4 倍速" :value="4" />
        <el-option label="8 倍速" :value="8" />
      </el-select>
      <el-button size="small" :disabled="!selectedIds.length" @click="emit('tour')">巡览选中</el-button>
    </div>

    <div v-if="replaying" class="emg-timeline-panel__replay-hint">
      回放中（{{ cursor }} / {{ timeline.length }}），地图只读
    </div>

    <el-scrollbar class="emg-timeline-panel__scroll">
      <el-timeline>
        <el-timeline-item
          v-for="(item, index) in items"
          :key="item.logId || item.seqNo || index"
          :timestamp="item.opTime"
          placement="top"
          :type="replaying && index + 1 <= cursor ? 'primary' : ''"
          :hollow="replaying && index + 1 > cursor"
        >
          <div class="emg-timeline-panel__item" @click="emit('locate', item)">
            <el-tag size="small" :type="opTypeTag(item.opType)">{{ opTypeLabel(item.opType) }}</el-tag>
            <span class="emg-timeline-panel__operator">{{ item.operatorName || '—' }}</span>
            <span class="emg-timeline-panel__seq">seq {{ item.seqNo ?? item.seq }}</span>
          </div>
          <div v-if="item.deleted" class="emg-timeline-panel__deleted">图形已删除（定位到删除前坐标）</div>
        </el-timeline-item>
      </el-timeline>
      <el-empty v-if="!items.length" description="暂无留痕" :image-size="56" />
    </el-scrollbar>
  </div>
</template>

<script setup name="EmgTimelinePanel">
import { computed, reactive } from 'vue'

const props = defineProps({
  /** 留痕行（E801/E802 合并后的展示数据） */
  logs: { type: Array, default: () => [] },
  /** 回放事件序列（E804） */
  timeline: { type: Array, default: () => [] },
  /** 成员列表（操作人筛选用） */
  members: { type: Array, default: () => [] },
  playing: { type: Boolean, default: false },
  replaying: { type: Boolean, default: false },
  speed: { type: Number, default: 1 },
  /** 回放游标（1 基） */
  cursor: { type: Number, default: 0 },
  /** 当前选中图形 id（巡览用） */
  selectedIds: { type: Array, default: () => [] }
})

const emit = defineEmits([
  'close', 'refresh', 'filterChange', 'play', 'pause', 'step',
  'speedChange', 'locate', 'tour'
])

/**
 * 筛选条件本地持有。
 *
 * <p>必须用 reactive：普通对象做 v-model 不会触发重渲染，表现为「下拉点不动」。
 * 真正的查询由父组件在 filterChange 里发起，面板不做业务判断。</p>
 */
const filter = reactive({ operatorId: undefined, opType: '' })

const opTypes = [
  { value: 'CREATE', label: '新增' },
  { value: 'UPDATE', label: '修改' },
  { value: 'DELETE', label: '删除' },
  { value: 'MOVE', label: '移动' },
  { value: 'HIDE', label: '隐藏' },
  { value: 'SHOW', label: '显示' },
  { value: 'LOCK', label: '锁定' },
  { value: 'UNLOCK', label: '解锁' },
  { value: 'ZINDEX', label: '层级' },
  { value: 'PERM', label: '授权' },
  { value: 'ACTION', label: '动作' }
]

/** 有回放数据才允许播放：空序列点播放没有任何反馈，用户会以为按钮坏了 */
const canReplay = computed(() => props.timeline.length > 0)

/** 回放态展示回放序列，否则展示留痕列表 */
const items = computed(() => (props.replaying ? props.timeline : props.logs))

function opTypeLabel(opType) {
  return opTypes.find((item) => item.value === opType)?.label || opType || '—'
}

function opTypeTag(opType) {
  return {
    CREATE: 'success', UPDATE: 'primary', DELETE: 'danger', MOVE: 'warning',
    HIDE: 'info', SHOW: 'info', LOCK: 'warning', UNLOCK: 'info',
    ZINDEX: 'primary', PERM: 'danger', ACTION: 'success'
  }[opType] || 'info'
}
</script>

<style lang="scss" scoped>
.emg-timeline-panel {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;

  &__head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    padding: 8px 12px;
    font-weight: 600;
    font-size: 13px;
    border-bottom: 1px solid var(--el-border-color-lighter);
  }

  &__head-actions {
    display: flex;
    align-items: center;
    gap: 6px;
  }

  &__filter {
    padding: 8px 10px 0;
  }

  &__toolbar {
    display: flex;
    align-items: center;
    gap: 6px;
    padding: 0 10px 8px;
    flex-wrap: wrap;
  }

  &__replay-hint {
    margin: 0 10px 8px;
    padding: 6px 8px;
    border-radius: 4px;
    background: var(--el-color-warning-light-9);
    color: #e6a23c;
    font-size: 12px;
  }

  &__scroll {
    flex: 1;
    min-height: 0;
    padding: 0 10px 10px;
  }

  &__item {
    display: flex;
    align-items: center;
    gap: 8px;
    cursor: pointer;
    font-size: 12px;

    &:hover {
      color: var(--el-color-primary);
    }
  }

  &__operator {
    flex: 1;
  }

  &__seq {
    color: #c0c4cc;
  }

  &__deleted {
    font-size: 11px;
    color: #f56c6c;
  }
}
</style>