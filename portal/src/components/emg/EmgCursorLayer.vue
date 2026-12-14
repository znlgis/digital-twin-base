<template>
  <!--
    他人游标层（表 7-2：最上层）。

    游标是高频瞬时消息，不能触发父组件整体重渲染：这个组件只依赖 cursors 一个 prop，
    投影也在组件内完成，父级 store 变化时 Vue 只会 patch 这一个子树。
  -->
  <svg class="emg-cursor-layer" :width="size.width" :height="size.height">
    <g v-for="cursor in list" :key="cursor.userId">
      <path
        :d="arrowPath(cursor.point.x, cursor.point.y)"
        :fill="cursor.color"
      />
      <text
        :x="cursor.point.x + 12"
        :y="cursor.point.y + 4"
        font-size="12"
        :fill="cursor.color"
        class="emg-cursor-layer__label"
      >{{ cursor.userName }}</text>
    </g>
  </svg>
</template>

<script setup name="EmgCursorLayer">
import { computed } from 'vue'

const props = defineProps({
  /** userId → {x,y,userName} */
  cursors: { type: Object, default: () => ({}) },
  /** 当前用户 id（不画自己） */
  selfUserId: { type: [String, Number], default: null },
  /** 画布尺寸 */
  size: { type: Object, default: () => ({ width: 0, height: 0 }) },
  /** 投影函数 */
  project: { type: Function, required: true }
})

const list = computed(() => Object.entries(props.cursors || {})
  .filter(([userId, cursor]) => String(userId) !== String(props.selfUserId) && Number.isFinite(Number(cursor?.x)) && Number.isFinite(Number(cursor?.y)))
  .map(([userId, cursor]) => ({
    userId,
    userName: cursor.userName || ('席位' + userId),
    color: colorOf(userId),
    point: props.project([Number(cursor.x), Number(cursor.y)])
  })))

/** 箭头指针：用固定路径，避免引入图标字体 */
function arrowPath(x, y) {
  return 'M' + x + ',' + y + ' l0,14 l4,-4 l3,7 l3,-1.5 l-3,-7 l5,0 z'
}

/** 由 userId 派生稳定颜色 */
function colorOf(userId) {
  let hash = 0
  const text = String(userId)
  for (let i = 0; i < text.length; i++) hash = (hash * 31 + text.charCodeAt(i)) % 360
  return 'hsl(' + hash + ', 70%, 50%)'
}
</script>

<style lang="scss" scoped>
.emg-cursor-layer {
  position: absolute;
  inset: 0;
  pointer-events: none;

  &__label {
    paint-order: stroke;
    stroke: rgba(0, 0, 0, 0.55);
    stroke-width: 3px;
    stroke-linejoin: round;
  }
}
</style>
