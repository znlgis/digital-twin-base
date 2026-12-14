<template>
  <!--
    任务中心（P112）

    依据：详细设计 §7.3.3（任务轮询）与 §6.8（任务接口）。
    职责：展示所有异步任务（上图/转换/发布）的状态与进度，支持取消与重试。

    设计取舍：
      1. 列表只显示最近 100 条，不提供复杂筛选（P3 阶段再扩展）；
      2. 未完成的任务自动轮询，完成后停止；
      3. 失败任务展示 errorCode 对应的中文文案（后端已映射）。
  -->
  <div class="task-center">
    <div class="task-center__toolbar">
      <el-button-group>
        <el-button :type="filter === '' ? 'primary' : ''" size="small" @click="setFilter('')">全部</el-button>
        <el-button :type="filter === 'RUNNING' ? 'primary' : ''" size="small" @click="setFilter('RUNNING')">执行中</el-button>
        <el-button :type="filter === 'FAILED' ? 'primary' : ''" size="small" @click="setFilter('FAILED')">失败</el-button>
      </el-button-group>
      <el-button size="small" @click="load" :loading="loading">刷新</el-button>
    </div>

    <el-table :data="filtered" v-loading="loading" size="small" border>
      <el-table-column prop="taskId" label="任务 ID" width="90" />
      <el-table-column prop="taskType" label="类型" width="140">
        <template #default="{ row }">{{ typeText(row.taskType) }}</template>
      </el-table-column>
      <el-table-column label="状态" width="100">
        <template #default="{ row }">
          <el-tag :type="statusType(row.status)" size="small">{{ statusText(row.status) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="进度" width="180">
        <template #default="{ row }">
          <el-progress
            :percentage="row.progress || 0"
            :status="row.status === 'FAILED' ? 'exception' : (row.status === 'SUCCESS' ? 'success' : undefined)"
            :stroke-width="8"
          />
        </template>
      </el-table-column>
      <el-table-column prop="currentStep" label="当前步骤" min-width="180" show-overflow-tooltip />
      <el-table-column label="错误" min-width="200" show-overflow-tooltip>
        <template #default="{ row }">
          <span v-if="row.message" class="task-error">{{ row.message }}</span>
          <span v-else>—</span>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="200" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" size="small" @click="openLog(row)">日志</el-button>
          <el-button
            v-if="row.status === 'PENDING' || row.status === 'RUNNING'"
            link type="danger" size="small" @click="onCancel(row)"
          >取消</el-button>
          <el-button
            v-if="row.status === 'FAILED' || row.status === 'CANCELED'"
            link type="primary" size="small" @click="onRetry(row)"
          >重试</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-empty v-if="!loading && !filtered.length" description="暂无任务" :image-size="80" />

    <!--
      日志抽屉（API-403）

      为什么是抽屉不是跳页：排查失败任务时用户要一边看进度一边看日志，
      跳页会丢掉列表上下文（尤其是刚点完重试要盯着进度）。
    -->
    <el-drawer v-model="logVisible" :title="'任务日志 #' + logTaskId" size="60%" destroy-on-close>
      <div class="log-toolbar">
        <el-tag size="small" type="info">显示最近 {{ logLimit }} 行（时间正序）</el-tag>
        <el-button size="small" :loading="logLoading" @click="loadLog">刷新</el-button>
      </div>
      <el-empty v-if="!logLoading && !logRows.length" description="暂无日志（任务可能尚未开始）" :image-size="60" />
      <div v-else class="log-body">
        <div v-for="row in logRows" :key="row.logId" class="log-line" :class="'log-line--' + (row.logLevel || 'INFO').toLowerCase()">
          <span class="log-time">{{ formatTime(row.logTime) }}</span>
          <span class="log-level">[{{ row.logLevel || 'INFO' }}]</span>
          <span v-if="row.step" class="log-step">{{ row.step }}</span>
          <span class="log-content">{{ row.content }}</span>
        </div>
      </div>
    </el-drawer>
  </div>
</template>

<script setup name="GisTaskCenter">
import { ref, computed, onMounted, onBeforeUnmount } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getTask, cancelTask, retryTask, getTaskLog } from '@/api/gis/task'

import { listTaskPage } from '@/api/gis/task'

/** 任务列表 */
const tasks = ref([])
const loading = ref(false)
const filter = ref('')

/** 轮询定时器：仅在有未完成任务时启用 */
let pollTimer = 0

const filtered = computed(() => {
  if (!filter.value) return tasks.value
  return tasks.value.filter((t) => t.status === filter.value)
})

const typeTextMap = {
  SHP_IMPORT: 'SHP 入库', CAD_IMPORT: 'CAD 配准', RASTER_PROCESS: '影像处理',
  OSGB_CONVERT: '倾斜摄影转换', BIM_CONVERT: 'BIM 转换', TERRAIN_BUILD: '地形生成',
  MVT_PUBLISH: 'MVT 发布', FEATURE_EXPORT: '要素导出', SEARCH_EXPORT: '检索导出'
}

function typeText(t) { return typeTextMap[t] || t }

function statusType(s) {
  return { PENDING: 'info', RUNNING: 'warning', SUCCESS: 'success', FAILED: 'danger', CANCELED: 'info' }[s] || 'info'
}

function statusText(s) {
  return { PENDING: '排队中', RUNNING: '执行中', SUCCESS: '成功', FAILED: '失败', CANCELED: '已取消' }[s] || s
}

function setFilter(f) {
  filter.value = f
  void load()
}

/**
 * 加载任务列表。
 *
 * 当前后端未提供任务分页接口（API-402 待实现），
 * 先用图层的 featureCount 与最近任务号做已知任务探测；
 * P2 阶段接入 API-402 后替换为分页查询。
 */
async function load() {
  loading.value = true
  try {
    const res = await listTaskPage({ pageNum: 1, pageSize: 100, status: filter.value || undefined })
    const data = res.data || res
    tasks.value = data.rows || []
  } catch (e) {
    ElMessage.error('任务列表加载失败：' + (e?.response?.data?.msg || e?.message || ''))
    tasks.value = []
  } finally {
    loading.value = false
  }
  schedulePoll()
}

/** 有未完成任务时每 3 秒刷新 */
function schedulePoll() {
  window.clearTimeout(pollTimer)
  const hasActive = tasks.value.some((t) => t.status === 'PENDING' || t.status === 'RUNNING')
  if (!hasActive) return
  pollTimer = window.setTimeout(() => { void refreshActive() }, 3000)
}

/** 只刷新未完成任务（避免全量探测） */
async function refreshActive() {
  const active = tasks.value.filter((t) => t.status === 'PENDING' || t.status === 'RUNNING')
  for (const t of active) {
    try {
      const res = await getTask(t.taskId)
      const vo = res.data || res
      if (vo && vo.taskId) Object.assign(t, vo)
    } catch (e) {
      // 忽略单条失败
    }
  }
  schedulePoll()
}

/** 取消任务 */
async function onCancel(row) {
  try {
    await ElMessageBox.confirm(`确认取消任务 ${row.taskId}？`, '取消任务', { type: 'warning' })
    await cancelTask(row.taskId)
    ElMessage.success('已请求取消，任务将在下一个检查点停止')
    await load()
  } catch (e) {
    if (e !== 'cancel') ElMessage.error(e?.response?.data?.msg || '取消失败')
  }
}

/** 重试任务 */
async function onRetry(row) {
  try {
    await retryTask(row.taskId)
    ElMessage.success('已重置为排队状态')
    await load()
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '重试失败（可能已超过 3 次重试上限）')
  }
}

/* ------------------------------------------------------------ 日志抽屉 */

/** 抽屉是否可见 */
const logVisible = ref(false)
/** 当前查看的任务 ID */
const logTaskId = ref(null)
/** 日志行（时间正序） */
const logRows = ref([])
/** 拉取中 */
const logLoading = ref(false)
/** 尾部行数 */
const logLimit = ref(200)

/**
 * 打开某任务的日志抽屉并加载。
 *
 * @param {object} row 任务行
 */
async function openLog(row) {
  logTaskId.value = row.taskId
  logRows.value = []
  logVisible.value = true
  await loadLog()
}

/**
 * 拉取日志尾部。
 *
 * 失败时不清空已有内容：网络抖动不该让用户丢掉刚看到的错误行。
 */
async function loadLog() {
  if (!logTaskId.value) return
  logLoading.value = true
  try {
    const res = await getTaskLog(logTaskId.value, logLimit.value)
    const data = res.data || res
    logRows.value = Array.isArray(data) ? data : []
  } catch (e) {
    ElMessage.error('日志加载失败：' + (e?.response?.data?.msg || e?.message || ''))
  } finally {
    logLoading.value = false
  }
}

/**
 * 格式化时间（后端返回 Date 序列化后的字符串或时间戳）。
 *
 * @param {string|number} v 时间值
 * @returns {string} 展示文本
 */
function formatTime(v) {
  if (!v) return '--:--:--'
  const d = new Date(v)
  if (Number.isNaN(d.getTime())) return String(v)
  return d.toLocaleTimeString('zh-CN', { hour12: false })
}

onMounted(() => { void load() })
onBeforeUnmount(() => window.clearTimeout(pollTimer))
</script>

<style lang="scss" scoped>
.task-center {
  padding: 16px;

  &__toolbar {
    display: flex;
    justify-content: space-between;
    margin-bottom: 12px;
  }
}

.task-error {
  color: #f56c6c;
  font-size: 12px;
}

.log-toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 8px;
}

.log-body {
  background: #1e1e1e;
  color: #d4d4d4;
  border-radius: 4px;
  padding: 12px;
  font-family: "Cascadia Mono", Consolas, monospace;
  font-size: 12px;
  line-height: 1.7;
  max-height: calc(100vh - 220px);
  overflow: auto;
}

.log-line {
  white-space: pre-wrap;
  word-break: break-all;

  &--warn { color: #e6c07b; }
  &--error { color: #ff7875; }
}

.log-time { color: #8c8c8c; margin-right: 8px; }
.log-level { margin-right: 8px; }
.log-step { color: #7fd1ff; margin-right: 8px; }
</style>