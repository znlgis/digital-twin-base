<template>
  <!--
    人员单元格（成员面板、留痕面板共用）。

    与管理端同名组件保持一致的视觉规则（首字头像 + 由姓名派生固定色），
    理由是同一批人在两端的显示应当可辨识为同一个人。
  -->
  <span class="emg-portal-avatar">
    <span class="emg-portal-avatar__avatar" :style="{ background: color }">{{ initial }}</span>
    <span class="emg-portal-avatar__text">
      <span class="emg-portal-avatar__name">{{ name || '未知' }}</span>
      <span v-if="deptName" class="emg-portal-avatar__dept">{{ deptName }}</span>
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

const color = computed(() => {
  let hash = 0
  for (let i = 0; i < props.name.length; i++) hash = (hash * 31 + props.name.charCodeAt(i)) % 360
  return 'hsl(' + hash + ', 42%, 50%)'
})
</script>

<style lang="scss" scoped>
.emg-portal-avatar {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  min-width: 0;

  &__avatar {
    width: 22px;
    height: 22px;
    border-radius: 50%;
    color: #fff;
    font-size: 11px;
    display: inline-flex;
    align-items: center;
    justify-content: center;
    flex: 0 0 auto;
  }

  &__text {
    display: flex;
    flex-direction: column;
    line-height: 1.2;
    min-width: 0;
  }

  &__name {
    font-size: 12px;
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }

  &__dept {
    font-size: 11px;
    color: #909399;
  }
}
</style>
