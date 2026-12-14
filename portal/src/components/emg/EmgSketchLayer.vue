<template>
  <!--
    草图渲染层（表 7-2：在业务图层之上）。

    绘制中的图形只在这里出现，提交成功后才由工作台写入业务图层——
    否则半成品会通过协同广播发给全房间。
  -->
  <svg class="emg-sketch-layer" :width="size.width" :height="size.height">
    <!-- 连续落点的折线预览 -->
    <polyline
      v-if="points.length > 1"
      :points="pointsAttr"
      fill="none"
      :stroke="style.color || '#ffd666'"
      stroke-width="2.5"
      stroke-dasharray="6 4"
    />
    <!-- 已落点的小圆 -->
    <circle
      v-for="(point, index) in projectedPoints"
      :key="index"
      :cx="point.x"
      :cy="point.y"
      r="4"
      :fill="style.color || '#ffd666'"
    />
    <!-- 光标预览：图标工具下的悬停位置 -->
    <circle
      v-if="hover && tool === 'icon'"
      :cx="hover.x"
      :cy="hover.y"
      r="13"
      fill="rgba(255,214,102,0.18)"
      :stroke="style.color || '#ffd666'"
      stroke-width="1.5"
      stroke-dasharray="4 3"
    />
  </svg>
</template>

<script setup name="EmgSketchLayer">
import { computed } from 'vue'

const props = defineProps({
  /** 草图坐标点（经纬度） */
  points: { type: Array, default: () => [] },
  /** 当前工具 */
  tool: { type: String, default: 'none' },
  /** 草图样式 */
  style: { type: Object, default: () => ({}) },
  /** 悬停位置（画布像素） */
  hover: { type: Object, default: null },
  /** 画布尺寸 */
  size: { type: Object, default: () => ({ width: 0, height: 0 }) },
  /** 投影函数 */
  project: { type: Function, required: true }
})

const projectedPoints = computed(() => props.points.map((coordinate) => props.project(coordinate)))

const pointsAttr = computed(() =>
  projectedPoints.value.map((point) => point.x.toFixed(1) + ',' + point.y.toFixed(1)).join(' ')
)
</script>

<style lang="scss" scoped>
.emg-sketch-layer {
  position: absolute;
  inset: 0;
  pointer-events: none;
}
</style>
