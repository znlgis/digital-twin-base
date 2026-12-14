<template>
  <!--
    绘制工具条（表 7-2 底部浮动；交互见 §7.4 表 7-5）。

    八类工具互斥，因此用单选按钮组而不是八个普通按钮：视觉上就告诉用户
    「同时只能用一个」。切换工具时草稿会被丢弃，由 usePlotDraw.setTool 处理，
    父组件负责提示丢弃数量。
  -->
  <div class="emg-plot-toolbar">
    <el-button-group>
      <el-tooltip v-for="item in tools" :key="item.key" :content="item.tip" placement="top">
        <el-button
          size="small"
          :type="tool === item.key ? 'primary' : 'default'"
          :disabled="disabled || item.needPlot"
          @click="emit('changeTool', item.key)"
        >
          {{ item.label }}
        </el-button>
      </el-tooltip>
    </el-button-group>

    <span class="emg-plot-toolbar__divider" />

    <el-button size="small" :disabled="!hasDraft" @click="emit('finish')">结束</el-button>
    <el-button size="small" :disabled="!hasDraft" @click="emit('undo')">撤销点</el-button>
    <el-button size="small" :disabled="!hasDraft" @click="emit('cancel')">取消</el-button>

    <span class="emg-plot-toolbar__divider" />

    <el-button size="small" :disabled="disabled || !selectedCount" @click="emit('deleteSelected')">
      删除选中{{ selectedCount ? '（' + selectedCount + '）' : '' }}
    </el-button>

    <span class="emg-plot-toolbar__hint">{{ hint }}</span>
  </div>
</template>

<script setup name="EmgPlotToolbar">
import { computed } from 'vue'

const props = defineProps({
  /** 当前工具 */
  tool: { type: String, default: 'none' },
  /** 只读态（VIEW 或回放中） */
  disabled: { type: Boolean, default: false },
  /** 是否存在草图 */
  hasDraft: { type: Boolean, default: false },
  /** 选中数量 */
  selectedCount: { type: Number, default: 0 }
})

const emit = defineEmits(['changeTool', 'finish', 'undo', 'cancel', 'deleteSelected'])

/** 工具清单：与 usePlotDraw 的 PLOT_TOOLS 一一对应 */
const tools = [
  { key: 'icon', label: '图标', tip: '点击或拖拽到画布，松手即提交' },
  { key: 'line', label: '折线', tip: '连续点击落点，双击或回车结束' },
  { key: 'polygon', label: '多边形', tip: '连续点击落点，双击闭合' },
  { key: 'text', label: '文本', tip: '点击定位后输入，失焦提交' },
  { key: 'select', label: '选择', tip: '点击或框选，Shift 多选' },
  { key: 'move', label: '移动', tip: '拖拽选中图形，松手提交' },
  { key: 'delete', label: '删除', tip: '选中后按删除键，二次确认' },
  { key: 'action', label: '动作', tip: '选中图形后打开绑定面板' }
]

/** 当前工具的操作提示：比 tooltip 更持久，画到一半时用户需要看它 */
const hint = computed(() => {
  const map = {
    icon: '图标：单击落点（落点后弹属性确认）',
    line: '折线：连续点击落点，双击结束',
    polygon: '多边形：连续点击落点，双击闭合',
    text: '文本：点击定位后输入（Ctrl+Enter 提交）',
    select: '选择：单击选中，Shift 多选',
    move: '移动：拖拽选中图形',
    delete: '删除：选中后点击「删除选中」',
    action: '动作：选中图形后打开动作面板'
  }
  return map[props.tool] || '选择工具开始标绘'
})
</script>

<style lang="scss" scoped>
.emg-plot-toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 12px;
  background: rgba(15, 42, 74, 0.92);
  border-radius: 8px;
  box-shadow: 0 4px 18px rgba(0, 0, 0, 0.3);
  flex-wrap: wrap;

  &__divider {
    width: 1px;
    height: 18px;
    background: rgba(255, 255, 255, 0.24);
  }

  &__hint {
    font-size: 12px;
    color: #b7c9dd;
    margin-left: auto;
  }
}
</style>
