<template>
  <!--
    图形分组与显隐（表 7-2：groups、visibleMap）。

    分组是本地视图概念（图标/线/面/文本），不是服务端图层：§5.5 的可见性语义
    是「房间级共享状态」，因此单个图形的眼睛图标会发 E305 广播；
    而分组开关只过滤本地渲染，不发请求——否则一次「隐藏所有图标」会产生
    几百条广播。两者必须在 UI 上区分开，否则用户以为分组开关也同步给了别人。
  -->
  <div class="emg-plot-tree">
    <div class="emg-plot-tree__head">
      <span>图形（{{ plots.length }}）</span>
      <el-button link size="small" @click="emit('refresh')">刷新</el-button>
    </div>

    <div v-for="group in groups" :key="group.key" class="emg-plot-tree__group">
      <div class="emg-plot-tree__group-head" @click="toggleGroup(group.key)">
        <el-icon class="emg-plot-tree__caret" :class="{ 'is-open': !collapsed[group.key] }">
          <arrow-right />
        </el-icon>
        <span class="emg-plot-tree__swatch" :style="{ background: group.color }" />
        <span class="emg-plot-tree__group-name">{{ group.label }}</span>
        <span class="emg-plot-tree__count">{{ group.items.length }}</span>
        <el-switch
          size="small"
          :model-value="groupVisible[group.key] !== false"
          @click.stop
          @update:model-value="(v) => emit('toggleGroup', group.key, v)"
        />
      </div>

      <div v-if="!collapsed[group.key]" class="emg-plot-tree__items">
        <div
          v-for="plot in group.items"
          :key="plot.plotId"
          class="emg-plot-tree__item"
          :class="{ 'is-selected': selectedIds.includes(plot.plotId) }"
          @click="emit('select', plot.plotId, $event.shiftKey)"
        >
          <span class="emg-plot-tree__name">{{ labelOf(plot) }}</span>
          <el-icon v-if="plot.locked" class="emg-plot-tree__lock"><lock /></el-icon>
          <el-button
            link
            size="small"
            :title="plot.visible === false ? '显示（房间共享）' : '隐藏（房间共享）'"
            @click.stop="emit('toggleVisible', plot)"
          >
            <!-- 图标显式分支而不是动态组件字符串：门户没有全局注册图标，字符串解析不到组件 -->
            <el-icon v-if="plot.visible === false"><Hide /></el-icon>
            <el-icon v-else><View /></el-icon>
          </el-button>
        </div>
        <div v-if="!group.items.length" class="emg-plot-tree__empty">无</div>
      </div>
    </div>
  </div>
</template>

<script setup name="EmgPlotLayerTree">
import { computed, reactive } from 'vue'
import { ArrowRight, Lock } from '@element-plus/icons-vue'
import { Hide, View } from '@element-plus/icons-vue'

const props = defineProps({
  /** 图形数组（含隐藏图形——隐藏不是删除，列表里要能看到） */
  plots: { type: Array, default: () => [] },
  /** 选中 id 集合 */
  selectedIds: { type: Array, default: () => [] },
  /** 分组显隐映射 */
  groupVisible: { type: Object, default: () => ({}) }
})

const emit = defineEmits(['select', 'toggleVisible', 'toggleGroup', 'refresh'])

/** 折叠状态（纯 UI，不需要持久化到服务端） */
const collapsed = reactive({})

/** 四类分组：与 E302 的 plotType 对应 */
const GROUPS = [
  { key: 'ICON', label: '图标', color: '#f56c6c' },
  { key: 'LINE', label: '折线', color: '#409eff' },
  { key: 'AREA', label: '多边形', color: '#67c23a' },
  { key: 'TEXT', label: '文本', color: '#e6a23c' }
]

const groups = computed(() => GROUPS.map((group) => ({
  ...group,
  items: props.plots.filter((plot) => String(plot.plotType || 'ICON').toUpperCase() === group.key)
})))

/** 名称：优先 style.label，其次 plotId 短码（协调现场靠名称叫人，不靠 UUID） */
function labelOf(plot) {
  return plot?.style?.label || plot?.style?.text || String(plot?.plotId || '').slice(0, 8)
}

function toggleGroup(key) {
  collapsed[key] = !collapsed[key]
}
</script>

<style lang="scss" scoped>
.emg-plot-tree {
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

  &__group {
    border-bottom: 1px dashed var(--el-border-color-lighter);
  }

  &__group-head {
    display: flex;
    align-items: center;
    gap: 6px;
    padding: 6px 10px;
    cursor: pointer;
    font-size: 13px;
  }

  &__caret {
    transition: transform 0.15s ease;
    font-size: 12px;

    &.is-open {
      transform: rotate(90deg);
    }
  }

  &__swatch {
    width: 10px;
    height: 10px;
    border-radius: 2px;
  }

  &__group-name {
    flex: 1;
  }

  &__count {
    color: #909399;
    font-size: 12px;
  }

  &__items {
    padding-bottom: 4px;
  }

  &__item {
    display: flex;
    align-items: center;
    gap: 6px;
    padding: 3px 10px 3px 26px;
    font-size: 12px;
    cursor: pointer;
    border-radius: 4px;

    &:hover {
      background: var(--el-fill-color-light);
    }

    &.is-selected {
      background: var(--el-color-primary-light-9);
      color: var(--el-color-primary);
    }
  }

  &__name {
    flex: 1;
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }

  &__lock {
    color: #e6a23c;
    font-size: 12px;
  }

  &__empty {
    font-size: 12px;
    color: #c0c4cc;
    padding: 2px 26px 6px;
  }
}
</style>