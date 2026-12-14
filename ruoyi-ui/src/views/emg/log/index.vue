<template>
  <!--
    留痕查询（§7.5 表 7-6 /emg/log；§5.4 F7-03、F7-10）。

    留痕是证据链，页面只读：没有编辑/删除按钮，也不做「批量操作」。
    三块内容：筛选区（人/类型/时间）、统计卡片（E806）、明细表格（E801）+ 详情抽屉。
    时间轴（E802）单独放在抽屉里，避免主表被两层滚动挤扁。
  -->
  <div class="emg-log-page">
    <el-card shadow="never">
      <template #header>
        <div class="emg-log-page__header">
          <span>操作留痕</span>
          <div>
            <el-button v-hasPermi="['emg:log:export']" size="small" @click="exportCsv">导出</el-button>
            <el-button size="small" @click="loadAll" :loading="loading">刷新</el-button>
          </div>
        </div>
      </template>

      <el-alert
        v-if="!roomNo"
        type="warning"
        :closable="false"
        show-icon
        title="留痕按房间查询：请从房间详情进入，或在地址栏补 ?roomNo=房间号"
        class="emg-log-page__alert"
      />

      <el-form :model="query" inline size="small" class="emg-log-page__filter">
        <el-form-item label="房间号">
          <el-input v-model="roomNo" placeholder="如 FIRE202612140001" clearable style="width: 200px" @keyup.enter="loadAll" />
        </el-form-item>
        <el-form-item label="操作人">
          <el-input-number v-model="query.operatorId" :min="1" :controls="false"
                           placeholder="用户 ID" style="width: 130px" />
        </el-form-item>
        <el-form-item label="操作类型">
          <el-select v-model="query.opType" clearable placeholder="全部" style="width: 120px">
            <el-option v-for="item in opTypes" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="时间范围">
          <el-date-picker
            v-model="timeRange"
            type="datetimerange"
            value-format="YYYY-MM-DDTHH:mm:ssZ"
            start-placeholder="开始"
            end-placeholder="结束"
            style="width: 300px"
          />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="search">查询</el-button>
          <el-button @click="resetQuery">重置</el-button>
        </el-form-item>
      </el-form>

      <el-row :gutter="8" class="emg-log-page__stats">
        <el-col :span="6">
          <el-statistic title="留痕总数" :value="stat.total || 0" />
        </el-col>
        <el-col :span="6">
          <el-statistic title="序号区间" :value="seqRangeText" />
        </el-col>
        <el-col :span="12">
          <div class="emg-log-page__stat-tags">
            <el-tag v-for="item in stat.byOpType || []" :key="item.key" size="small" class="emg-log-page__stat-tag">
              {{ opTypeLabel(item.key) }} {{ item.count }}
            </el-tag>
          </div>
        </el-col>
      </el-row>

      <el-table :data="rows" v-loading="loading" size="small" border @row-dblclick="openDetail">
        <el-table-column prop="logId" label="留痕号" width="96" />
        <el-table-column prop="seqNo" label="序号" width="82" />
        <el-table-column label="操作类型" width="100">
          <template #default="{ row }">
            <el-tag size="small" :type="opTypeTag(row.opType)">{{ opTypeLabel(row.opType) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作人" min-width="150">
          <template #default="{ row }">
            <EmgAvatarCell :name="row.operatorName" />
          </template>
        </el-table-column>
        <el-table-column prop="plotId" label="图形标识" width="260" show-overflow-tooltip />
        <el-table-column prop="opTime" label="操作时间" width="172" />
        <el-table-column prop="traceId" label="链路号" width="140" show-overflow-tooltip />
        <el-table-column label="操作" width="98" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openDetail(row)">详情</el-button>
          </template>
        </el-table-column>
      </el-table>

      <pagination
        v-show="total > 0"
        :total="total"
        v-model:page="query.pageNum"
        v-model:limit="query.pageSize"
        @pagination="loadPage"
      />
    </el-card>

    <el-drawer v-model="detailVisible" title="留痕详情" size="620px">
      <el-descriptions v-if="detail" :column="2" border size="small">
        <el-descriptions-item label="留痕号">{{ detail.logId }}</el-descriptions-item>
        <el-descriptions-item label="序号">{{ detail.seqNo }}</el-descriptions-item>
        <el-descriptions-item label="操作类型">{{ opTypeLabel(detail.opType) }}</el-descriptions-item>
        <el-descriptions-item label="操作人">{{ detail.operatorName }}</el-descriptions-item>
        <el-descriptions-item label="操作时间">{{ detail.opTime }}</el-descriptions-item>
        <el-descriptions-item label="图形标识">{{ detail.plotId || '—' }}</el-descriptions-item>
      </el-descriptions>
      <el-row :gutter="8" class="emg-log-page__diff">
        <el-col :span="12">
          <div class="emg-log-page__section-head">变更前</div>
          <pre class="emg-log-page__json">{{ pretty(detail?.before) }}</pre>
        </el-col>
        <el-col :span="12">
          <div class="emg-log-page__section-head">变更后</div>
          <pre class="emg-log-page__json">{{ pretty(detail?.after) }}</pre>
        </el-col>
      </el-row>

      <div class="emg-log-page__section-head">时间轴（E802）</div>
      <el-timeline class="emg-log-page__timeline">
        <el-timeline-item
          v-for="item in timeline"
          :key="item.logId || item.seqNo"
          :timestamp="item.opTime"
          placement="top"
        >
          <span class="emg-log-page__timeline-type">[{{ opTypeLabel(item.opType) }}]</span>
          {{ item.operatorName }} <span class="emg-log-page__muted">seq {{ item.seqNo }}</span>
        </el-timeline-item>
      </el-timeline>
      <el-empty v-if="!timeline.length" description="暂无时间轴数据" :image-size="56" />
    </el-drawer>
  </div>
</template>

<script setup name="EmgLog">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { saveAs } from 'file-saver'
import { listPlotLog, getPlotLog, getLogStat, listTimeline, exportLog } from '@/api/emg/log'
import EmgAvatarCell from '@/components/emg/EmgAvatarCell.vue'

const route = useRoute()

const roomNo = ref(String(route.query.roomNo || ''))
const loading = ref(false)
const rows = ref([])
const total = ref(0)
const stat = ref({ total: 0, minSeq: 0, maxSeq: 0, byOpType: [], byOperator: [] })
const timeRange = ref([])
const query = reactive({
  /** 操作人筛选按用户 ID：E801 只认 operatorId，传姓名会被忽略 */
  operatorId: undefined,
  opType: '',
  pageNum: 1,
  pageSize: 20
})

const detailVisible = ref(false)
const detail = ref(null)
const timeline = ref([])

/** 操作类型：与 §5.4 表 5-4 一一对应 */
const opTypes = [
  { value: 'CREATE', label: '新增' },
  { value: 'UPDATE', label: '修改' },
  { value: 'DELETE', label: '删除' },
  { value: 'MOVE', label: '移动' },
  { value: 'HIDE', label: '隐藏' },
  { value: 'SHOW', label: '显示' },
  { value: 'LOCK', label: '锁定' },
  { value: 'UNLOCK', label: '解锁' },
  { value: 'ZINDEX', label: '层级' },
  { value: 'PERM', label: '授权' },
  { value: 'ACTION', label: '动作' }
]

function opTypeLabel(value) {
  const hit = opTypes.find((item) => item.value === value)
  return hit ? hit.label : (value || '—')
}

function opTypeTag(value) {
  return {
    CREATE: 'success', UPDATE: 'primary', DELETE: 'danger', MOVE: 'warning',
    HIDE: 'info', SHOW: 'info', LOCK: 'warning', UNLOCK: 'info',
    ZINDEX: 'primary', PERM: 'danger', ACTION: 'success'
  }[value] || 'info'
}

const seqRangeText = computed(() => {
  if (!stat.value.total) return '—'
  return (stat.value.minSeq || 0) + ' — ' + (stat.value.maxSeq || 0)
})

function pretty(value) {
  if (value == null) return '（无）'
  try {
    return JSON.stringify(value, null, 2)
  } catch (e) {
    return String(value)
  }
}

/** 查询参数：时间范围拆成 beginTime/endTime，operatorId 为空时不传 */
function buildParams() {
  return {
    operatorId: query.operatorId || undefined,
    opType: query.opType || undefined,
    beginTime: timeRange.value?.[0] || undefined,
    endTime: timeRange.value?.[1] || undefined
  }
}

async function loadAll() {
  if (!roomNo.value) {
    rows.value = []
    total.value = 0
    return
  }
  await Promise.all([loadPage(), loadStat()])
}

async function loadPage() {
  loading.value = true
  try {
    const res = await listPlotLog(roomNo.value, {
      ...buildParams(),
      pageNum: query.pageNum,
      pageSize: query.pageSize
    })
    rows.value = res.data?.rows || []
    total.value = res.data?.total || 0
  } catch (e) {
    rows.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

async function loadStat() {
  try {
    const res = await getLogStat(roomNo.value, {
      beginTime: timeRange.value?.[0] || undefined,
      endTime: timeRange.value?.[1] || undefined
    })
    stat.value = res.data || stat.value
  } catch (e) {
    // 统计失败不影响明细
  }
}

function search() {
  query.pageNum = 1
  loadAll()
}

function resetQuery() {
  query.operatorId = undefined
  query.opType = ''
  query.pageNum = 1
  timeRange.value = []
  loadAll()
}

/** 详情 + 时间轴：打开抽屉时并行取，任一失败不阻断另一块 */
async function openDetail(row) {
  detailVisible.value = true
  detail.value = null
  timeline.value = []
  try {
    const res = await getPlotLog(roomNo.value, row.logId)
    detail.value = res.data || null
  } catch (e) {
    // 6114 由拦截器提示
  }
  try {
    const res = await listTimeline(roomNo.value, { afterSeq: row.seqNo ? row.seqNo - 5 : 0, pageSize: 20 })
    timeline.value = res.data?.rows || res.data || []
  } catch (e) {
    timeline.value = []
  }
}

/**
 * 导出。
 *
 * <p>接口可能返回任务号（异步）也可能直接返回流（后端按导出记录处理）；
 * 两种都兼容：有 blob 就保存，有 taskId 就提示到任务中心取。</p>
 */
async function exportCsv() {
  if (!roomNo.value) {
    ElMessage.warning('请先填写房间号')
    return
  }
  try {
    const res = await exportLog(roomNo.value, buildParams())
    if (res instanceof Blob) {
      saveAs(new Blob([res]), 'emg-log-' + roomNo.value + '.csv')
      return
    }
    const taskId = res?.data?.taskId || res?.data
    ElMessage.success(taskId ? '导出任务已提交：' + taskId : '导出已开始')
  } catch (e) {
    ElMessage.error('导出失败，请稍后重试')
  }
}

onMounted(loadAll)
</script>

<style lang="scss" scoped>
.emg-log-page {
  padding: 12px;

  &__header {
    display: flex;
    align-items: center;
    justify-content: space-between;
  }

  &__alert {
    margin-bottom: 8px;
  }

  &__filter {
    margin-bottom: 4px;
  }

  &__stats {
    margin: 8px 0 12px;
  }

  &__stat-tags {
    display: flex;
    flex-wrap: wrap;
    gap: 6px;
    align-items: center;
    min-height: 40px;
  }

  &__diff {
    margin-top: 12px;
  }

  &__section-head {
    font-weight: 600;
    margin: 12px 0 6px;
  }

  &__json {
    margin: 0;
    padding: 8px;
    background: var(--el-fill-color-light);
    border-radius: 4px;
    font-size: 12px;
    max-height: 260px;
    overflow: auto;
    white-space: pre-wrap;
    word-break: break-all;
  }

  &__timeline {
    padding-left: 4px;
    max-height: 320px;
    overflow: auto;
  }

  &__timeline-type {
    color: var(--el-color-primary);
  }

  &__muted {
    color: #909399;
    font-size: 12px;
  }
}
</style>