<template>
  <!--
    动作库（§7.5 表 7-6 /emg/action；§5.9 F7-12）。

    四类动作（闪烁/放大/旋转/路径移动）参数差异大，但库表是同一张。
    页面用「列表 + 动态参数弹窗」而不是四个页签：动作库是字典，
    用户关心「有哪些动作、参数是什么」，不是「按类型分开管理」。
  -->
  <div class="emg-action-page">
    <el-card shadow="never">
      <template #header>
        <div class="emg-action-page__header">
          <span>动作库</span>
          <div>
            <el-button v-hasPermi="['emg:action:add']" size="small" type="primary"
                       @click="openCreate">新建动作</el-button>
            <el-button size="small" @click="load" :loading="loading">刷新</el-button>
          </div>
        </div>
      </template>

      <el-form :model="query" inline size="small" class="emg-action-page__filter">
        <el-form-item label="类型">
          <el-select v-model="query.actionType" clearable placeholder="全部" style="width: 150px">
            <el-option v-for="item in actionTypes" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="关键词">
          <el-input v-model="query.keyword" placeholder="动作名称" clearable @keyup.enter="search" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="search">查询</el-button>
          <el-button @click="resetQuery">重置</el-button>
        </el-form-item>
      </el-form>

      <el-table :data="rows" v-loading="loading" size="small" border>
        <el-table-column prop="actionName" label="动作名称" min-width="160" show-overflow-tooltip />
        <el-table-column label="类型" width="120">
          <template #default="{ row }">
            <el-tag size="small" :type="typeTag(row.type)">{{ typeLabel(row.type) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="参数摘要" min-width="220" show-overflow-tooltip>
          <template #default="{ row }">{{ paramSummary(row.params) }}</template>
        </el-table-column>
        <el-table-column label="内置" width="70">
          <template #default="{ row }">
            <el-tag size="small" :type="row.builtin ? 'warning' : 'info'">
              {{ row.builtin ? '内置' : '自定义' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="76">
          <template #default="{ row }">
            <el-tag size="small" :type="row.status === '0' ? 'success' : 'info'">
              {{ row.status === '0' ? '启用' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="150" fixed="right">
          <template #default="{ row }">
            <el-button v-hasPermi="['emg:action:edit']" link type="primary" size="small"
                       @click="openEdit(row)">编辑</el-button>
            <el-button v-hasPermi="['emg:action:remove']" link type="danger" size="small"
                       @click="remove(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <pagination
        v-show="total > 0"
        :total="total"
        v-model:page="query.pageNum"
        v-model:limit="query.pageSize"
        @pagination="load"
      />
    </el-card>

    <el-dialog v-model="dialogVisible" :title="form.id ? '编辑动作' : '新建动作'" width="520px">
      <el-form label-width="96px" size="small">
        <el-form-item label="动作名称" required>
          <el-input v-model="form.actionName" maxlength="60" />
        </el-form-item>
        <el-form-item label="状态">
          <el-radio-group v-model="form.status">
            <el-radio value="0">启用</el-radio>
            <el-radio value="1">停用</el-radio>
          </el-radio-group>
        </el-form-item>
      </el-form>
      <EmgParamEditor
        v-model:type="form.type"
        v-model="form.params"
      />
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="EmgAction">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { listAction, addAction, updateAction, delAction } from '@/api/emg/action'
import EmgParamEditor from '@/components/emg/EmgParamEditor.vue'

const loading = ref(false)
const saving = ref(false)
const rows = ref([])
const total = ref(0)
const query = reactive({ actionType: '', keyword: '', pageNum: 1, pageSize: 20 })

const dialogVisible = ref(false)
const form = reactive({ id: null, actionName: '', type: 'BLINK', status: '0', params: {} })

/** 动作类型固定四类，不允许扩展（§5.9 关键规则） */
const actionTypes = [
  { value: 'BLINK', label: '闪烁 BLINK' },
  { value: 'SCALE', label: '放大 SCALE' },
  { value: 'ROTATE', label: '旋转 ROTATE' },
  { value: 'PATH', label: '路径移动 PATH' }
]

function typeLabel(type) {
  const hit = actionTypes.find((item) => item.value === type)
  return hit ? hit.label : (type || '—')
}

function typeTag(type) {
  return { BLINK: 'danger', SCALE: 'success', ROTATE: 'warning', PATH: 'primary' }[type] || 'info'
}

/**
 * 参数摘要：列表里展示「时长 + 循环 + 关键参数」，让用户不用点开就能比较两个动作。
 */
function paramSummary(params) {
  const p = params || {}
  const parts = []
  if (p.duration) parts.push('时长 ' + p.duration + 'ms')
  if (p.loop != null) parts.push(p.loop === 0 ? '无限循环' : '循环 ' + p.loop + ' 次')
  if (p.frequency) parts.push('频率 ' + p.frequency + '/s')
  if (p.fromScale != null) parts.push('缩放 ' + p.fromScale + '→' + (p.toScale ?? ''))
  if (p.fromAngle != null) parts.push('角度 ' + p.fromAngle + '→' + (p.toAngle ?? ''))
  if (Array.isArray(p.waypoints)) parts.push('途经 ' + p.waypoints.length + ' 点')
  return parts.join('，') || '—'
}

async function load() {
  loading.value = true
  try {
    const res = await listAction(query)
    rows.value = res.data?.rows || []
    total.value = res.data?.total || 0
  } catch (e) {
    rows.value = []
  } finally {
    loading.value = false
  }
}

function search() {
  query.pageNum = 1
  load()
}

function resetQuery() {
  query.actionType = ''
  query.keyword = ''
  query.pageNum = 1
  load()
}

function openCreate() {
  Object.assign(form, {
    id: null,
    actionName: '',
    type: 'BLINK',
    status: '0',
    params: { duration: 2000, loop: 1, frequency: 2, color: '#f56c6c' }
  })
  dialogVisible.value = true
}

function openEdit(row) {
  Object.assign(form, {
    id: row.id || row.actionId,
    actionName: row.actionName,
    type: row.type,
    status: row.status || '0',
    params: { ...(row.params || {}) }
  })
  dialogVisible.value = true
}

/** 保存前做一次取值域校验，与 §5.9 表 5-15 对齐（服务端为准，前端先拦） */
function validate() {
  if (!form.actionName) {
    ElMessage.warning('请填写动作名称')
    return false
  }
  const p = form.params || {}
  if (p.duration != null && (p.duration < 500 || p.duration > 60000)) {
    ElMessage.warning('时长须在 500—60000 毫秒之间')
    return false
  }
  if (p.loop != null && (p.loop < 0 || p.loop > 99)) {
    ElMessage.warning('循环次数须在 0—99 之间')
    return false
  }
  if (p.loop === 0) {
    ElMessage.warning('0 表示无限循环，仅大屏模式允许；请填 1—99')
    return false
  }
  if (form.type === 'PATH' && Array.isArray(p.waypoints) && p.waypoints.length < 2) {
    ElMessage.warning('路径移动至少需要 2 个途经点')
    return false
  }
  return true
}

async function submit() {
  if (!validate()) return
  saving.value = true
  try {
    const payload = {
      actionName: form.actionName,
      type: form.type,
      status: form.status,
      params: form.params
    }
    if (form.id) {
      await updateAction(form.id, payload)
    } else {
      await addAction(payload)
    }
    ElMessage.success('已保存')
    dialogVisible.value = false
    await load()
  } catch (e) {
    // 6118（参数非法）/ 6101 由拦截器提示
  } finally {
    saving.value = false
  }
}

async function remove(row) {
  try {
    await ElMessageBox.confirm(
      '内置动作与已被绑定的动作不可删除（服务端返回 6118 时请改为停用）。确认删除？',
      '删除动作',
      { type: 'warning' }
    )
    await delAction(row.id || row.actionId)
    ElMessage.success('已删除')
    await load()
  } catch (e) {
    // 取消
  }
}

onMounted(load)
</script>

<style lang="scss" scoped>
.emg-action-page {
  padding: 12px;

  &__header {
    display: flex;
    align-items: center;
    justify-content: space-between;
  }

  &__filter {
    margin-bottom: 8px;
  }
}
</style>
