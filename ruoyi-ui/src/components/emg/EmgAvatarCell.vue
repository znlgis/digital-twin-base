<template>
  <!--
    统一的人员单元格（成员表、留痕表、方案创建人列共用）。

    为什么单独抽一个：留痕表要显示「操作人 + 部门」，成员表要显示「姓名 + 在线点」，
    两处的头像取首字与配色规则应当一致，否则同一人在两张表里长得不一样，
    复盘时容易把人看错。
  -->
  <span class="emg-avatar-cell">
    <span class="emg-avatar-cell__avatar" :style="{ background: color }">{{ initial }}</span>
    <span class="emg-avatar-cell__text">
      <span class="emg-avatar-cell__name">{{ name }}</span>
      <span v-if="deptName" class="emg-avatar-cell__dept">{{ deptName }}</span>
    </span>
  </span>
</template>

<script setup name="EmgAvatarCell">
import { computed } from 'vue'

const props = defineProps({
  name: { type: String, default: '' },
  deptName: { type: String, default: '' }
})

const initial = computed(() => (props.name || '?').slice(0, 1))

/**
 * 由姓名派生固定色。
 *
 * <p>不用随机色：同一人每次渲染颜色必须一致，否则表格滚动时头像会闪色。</p>
 */
const color = computed(() => {
  let hash = 0
  for (let i = 0; i < props.name.length; i++) {
    hash = (hash * 31 + props.name.charCodeAt(i)) % 360
  }
  return 'hsl(' + hash + ', 46%, 52%)'
})
</script>

<style lang="scss" scoped>
.emg-avatar-cell {
  display: inline-flex;
  align-items: center;
  gap: 8px;

  &__avatar {
    width: 24px;
    height: 24px;
    border-radius: 50%;
    color: #fff;
    font-size: 12px;
    display: inline-flex;
    align-items: center;
    justify-content: center;
    flex: 0 0 auto;
  }

  &__text {
    display: flex;
    flex-direction: column;
    line-height: 1.25;
    min-width: 0;
  }

  &__name {
    font-size: 13px;
  }

  &__dept {
    font-size: 11px;
    color: #909399;
  }
}
</style>
