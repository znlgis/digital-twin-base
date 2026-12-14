<template>
  <!--
    成员面板（表 7-2：成员列表与权限管理）。

    §5.3 要求「左列在线、右列离线」的视觉分组；这里用两个折叠块实现，
    而不是加一列状态列——现场 50 人要一屏看清谁在线，分组比排序直观。
  -->
  <div class="emg-member-panel">
    <div class="emg-member-panel__head">
      <span>成员</span>
      <span class="emg-member-panel__count">在线 {{ onlineMembers.length }} / {{ members.length }}</span>
    </div>

    <el-scrollbar class="emg-member-panel__scroll">
      <div class="emg-member-panel__group">在线</div>
      <div v-for="member in onlineMembers" :key="member.userId" class="emg-member-panel__row">
        <EmgAvatarCell :name="member.userName" :dept-name="member.deptName" />
        <div class="emg-member-panel__tags">
          <el-tag size="small" :type="permType(member.perm)">{{ permLabel(member.perm) }}</el-tag>
          <el-tag v-if="member.leaveReason" size="small" type="warning">离线</el-tag>
        </div>
      </div>
      <div v-if="!onlineMembers.length" class="emg-member-panel__empty">暂无在线成员</div>

      <div class="emg-member-panel__group">离线</div>
      <div v-for="member in offlineMembers" :key="member.userId" class="emg-member-panel__row is-offline">
        <EmgAvatarCell :name="member.userName" :dept-name="member.deptName" />
        <div class="emg-member-panel__tags">
          <el-tag size="small" type="info">{{ permLabel(member.perm) }}</el-tag>
        </div>
      </div>
      <div v-if="!offlineMembers.length" class="emg-member-panel__empty">暂无离线成员</div>
    </el-scrollbar>
  </div>
</template>

<script setup name="EmgMemberPanel">
import { computed } from 'vue'
import EmgAvatarCell from './EmgAvatarCell.vue'

const props = defineProps({
  /** 成员数组（E201 + WS 增量） */
  members: { type: Array, default: () => [] }
})

const onlineMembers = computed(() => props.members.filter((m) => m.online))
const offlineMembers = computed(() => props.members.filter((m) => !m.online))

function permLabel(perm) {
  return { VIEW: '只读', PLOT: '标绘', EDIT: '编辑' }[perm] || perm || '—'
}

function permType(perm) {
  return { VIEW: 'info', PLOT: 'primary', EDIT: 'success' }[perm] || 'info'
}
</script>

<style lang="scss" scoped>
.emg-member-panel {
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

  &__count {
    color: #909399;
    font-weight: 400;
    font-size: 12px;
  }

  &__scroll {
    flex: 1;
    min-height: 0;
    padding: 6px 8px;
  }

  &__group {
    font-size: 12px;
    color: #909399;
    margin: 8px 4px 4px;
  }

  &__row {
    display: flex;
    align-items: center;
    justify-content: space-between;
    padding: 5px 4px;
    border-radius: 4px;

    &.is-offline {
      opacity: 0.55;
    }
  }

  &__tags {
    display: flex;
    gap: 4px;
  }

  &__empty {
    font-size: 12px;
    color: #c0c4cc;
    padding: 4px 8px;
  }
}
</style>
