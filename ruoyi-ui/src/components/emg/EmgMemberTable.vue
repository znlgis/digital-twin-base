<template>
  <!--
    房间成员表（管理端房间详情与门户成员面板共用同一份展示逻辑）。

    为什么把权限下拉直接放在行内：成员调整权限是高频操作，
    走弹窗会让「看一眼当前权限 → 改成另一个」多两次点击；
    变更前父组件会二次确认（本组件只发 change 事件，不自行确认）。
  -->
  <el-table :data="members" size="small" border v-loading="loading">
    <el-table-column prop="userName" label="姓名" min-width="96" />
    <el-table-column prop="deptName" label="部门" min-width="120" show-overflow-tooltip />
    <el-table-column label="权限" width="120">
      <template #default="{ row }">
        <el-select
          :model-value="row.perm"
          size="small"
          :disabled="disabled || row.status === 'REMOVED'"
          @change="(value) => emit('permChange', row, value)"
        >
          <el-option label="只读 VIEW" value="VIEW" />
          <el-option label="标绘 PLOT" value="PLOT" />
          <el-option label="编辑 EDIT" value="EDIT" />
        </el-select>
      </template>
    </el-table-column>
    <el-table-column label="在线" width="76">
      <template #default="{ row }">
        <el-tag size="small" :type="row.online ? 'success' : 'info'">
          {{ row.online ? '在线' : '离线' }}
        </el-tag>
      </template>
    </el-table-column>
    <el-table-column prop="lastActiveTime" label="最后活跃" width="164" />
    <el-table-column label="操作" width="132" fixed="right">
      <template #default="{ row }">
        <el-button v-if="row.online" link type="warning" size="small"
                   @click="emit('kick', row)">踢出</el-button>
        <el-button link type="danger" size="small" @click="emit('remove', row)">移除</el-button>
      </template>
    </el-table-column>
    <template #empty>
      <el-empty description="暂无成员" :image-size="64" />
    </template>
  </el-table>
</template>

<script setup name="EmgMemberTable">
defineProps({
  /** 成员数组（E201 出参） */
  members: { type: Array, default: () => [] },
  /** 只读态：VIEW 权限或非房主时禁用权限下拉 */
  disabled: { type: Boolean, default: false },
  loading: { type: Boolean, default: false }
})

const emit = defineEmits(['permChange', 'kick', 'remove'])
</script>
