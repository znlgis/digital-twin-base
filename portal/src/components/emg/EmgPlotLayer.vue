<template>
  <!--
    业务图形渲染层（表 7-2 的中间层，最底层）。

    为什么用 SVG 而不是在 iframe 里加 GeoJSON 图层：embed 客户端只有 addLayer /
    setLayerVisibility / highlightFeature，没有 updateLayer 与 removeLayer。协同场景下
    图形每秒都在增删改，用「每次 addLayer 一个新版本图层」会在 iframe 里留下无法删除的
    幽灵图层；SVG 覆盖层可以按 plotId 精确重绘，且不依赖宿主插件能力。
  -->
  <svg class="emg-plot-layer" :width="size.width" :height="size.height">
    <g v-for="plot in visiblePlots" :key="plot.plotId"
       :class="['emg-plot-layer__item', { 'is-selected': selectedIds.includes(plot.plotId) }]">
      <!-- 点/图标：用圆形 + 首字占位；iconId 的真实符号由图标库组件叠在属性面板里展示 -->
      <template v-if="plotType(plot) === 'ICON'">
        <circle
          :cx="pointOf(plot).x"
          :cy="pointOf(plot).y"
          r="11"
          :fill="styleOf(plot).color || '#f56c6c'"
          :stroke="selectedIds.includes(plot.plotId) ? '#ffd666' : '#ffffff'"
          :stroke-width="selectedIds.includes(plot.plotId) ? 3 : 1.5"
          @click.stop="emit('select', plot.plotId, $event.shiftKey)"
        />
        <title>{{ labelOf(plot) }}</title>
      </template>

      <!-- 线/面 -->
      <polyline
        v-else-if="plotType(plot) === 'LINE'"
        :points="pointsAttr(plot)"
        fill="none"
        :stroke="styleOf(plot).color || '#409eff'"
        :stroke-width="selectedIds.includes(plot.plotId) ? 4 : 2.5"
        stroke-linecap="round"
        @click.stop="emit('select', plot.plotId, $event.shiftKey)"
      />
      <polygon
        v-else-if="plotType(plot) === 'AREA'"
        :points="pointsAttr(plot)"
        :fill="styleOf(plot).fill || 'rgba(64,158,255,0.25)'"
        :stroke="styleOf(plot).color || '#409eff'"
        :stroke-width="selectedIds.includes(plot.plotId) ? 4 : 2"
        @click.stop="emit('select', plot.plotId, $event.shiftKey)"
      />

      <!-- 文本 -->
      <text
        v-else-if="plotType(plot) === 'TEXT'"
        :x="pointOf(plot).x"
        :y="pointOf(plot).y"
        :fill="styleOf(plot).color || '#ffffff'"
        font-size="14"
        text-anchor="middle"
        @click.stop="emit('select', plot.plotId, $event.shiftKey)"
      >{{ textOf(plot) }}</text>
    </g>
  </svg>
</template>

<script setup name="EmgPlotLayer">
import { computed } from 'vue'
import { coordinatesOf } from '@/utils/emgProjection'

const props = defineProps({
  /** 图形数组（已过滤显隐） */
  plots: { type: Array, default: () => [] },
  /** 选中 id 集合 */
  selectedIds: { type: Array, default: () => [] },
  /** 画布尺寸 */
  size: { type: Object, default: () => ({ width: 0, height: 0 }) },
  /** 投影函数 (coordinate) => {x,y} */
  project: { type: Function, required: true },
  /** 本地分组过滤：plotType → 是否显示 */
  groupVisible: { type: Object, default: () => ({}) }
})

const emit = defineEmits(['select'])

/** 本地分组过滤后的图形（分组显隐只影响本人视图，不改服务端状态） */
const visiblePlots = computed(() => props.plots.filter((plot) => {
  const type = plotType(plot)
  return props.groupVisible[type] !== false
}))

function plotType(plot) {
  return String(plot?.plotType || 'ICON').toUpperCase()
}

function styleOf(plot) {
  return plot?.style || {}
}

function labelOf(plot) {
  return styleOf(plot).label || plot?.plotId || ''
}

function textOf(plot) {
  return styleOf(plot).text || styleOf(plot).label || ''
}

/** 首个坐标点（图标/文本用） */
function pointOf(plot) {
  const points = coordinatesOf(plot?.geom)
  return points.length ? props.project(points[0]) : { x: -99, y: -99 }
}

/** 折线/多边形的 points 属性 */
function pointsAttr(plot) {
  return coordinatesOf(plot?.geom)
    .map((coordinate) => {
      const point = props.project(coordinate)
      return point.x.toFixed(1) + ',' + point.y.toFixed(1)
    })
    .join(' ')
}
</script>

<style lang="scss" scoped>
.emg-plot-layer {
  position: absolute;
  inset: 0;
  /* SVG 本身不吃事件：否则覆盖层会挡住 iframe 的平移缩放；
     只有图形元素单独开启 pointer-events（.emg-plot-layer__item 的 circle/polyline/polygon 继承 auto） */
  pointer-events: none;

  &__item {
    pointer-events: visiblePainted;
    cursor: pointer;
  }
}
</style>