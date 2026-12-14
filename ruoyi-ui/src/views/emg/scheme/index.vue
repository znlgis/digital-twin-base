<template>
  <!--
    方案管理（§7.5 表 7-6 /emg/scheme + /emg/scheme/version）。

    为什么把版本列表放进右抽屉而不是独立路由：§7.5 要求「详情页统一抽屉或独立路由」，
    而版本切换与图形预览必须同屏（切版本 → 看快照），独立路由会让用户在两页之间
    来回跳而丢失筛选条件。版本详情本身仍是只读快照，编辑须走「恢复为新版本」。
  -->
  <div class="emg-scheme-page">
    <el-card shadow="never">
      <template #header>
        <div class="emg-scheme-page__header">
          <span>标绘方案</span>
          <el-button size="small" @click="load" :loading="loading">刷新</el-button>
        </div>
      </template>

      <el-form :model="query" inline size="small" class="emg-scheme-page__filter">
        <el-form-item label="方案名称">
          <el-input v-model="query.schemeName" placeholder="模糊匹配" clearable @keyup.enter="search" />
        </el-form-item>
        <el-form-item label="事件类型">
          <el-select v-model="query.eventType" clearable placeholder="全部" style="width: 120px">
            <el-option v-for="item in eventTypes" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="query.status" clearable placeholder="全部" style="width: 120px">
            <el-option label="草稿" value="DRAFT" />
            <el-option label="已发布" value="PUBLISHED" />
            <el-option label="已共享" value="SHARED" />
            <el-option label="已归档" value="ARCHIVED" />
          </el-select>
        </el-form-item>
        <el-form-item label="行政区划">
          <el-input v-model="query.regionCode" placeholder="6/12 位" clearable />
        </el-form-item>
        <el-form-item label="仅看本人">
          <el-switch v-model="query.onlyMine" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="search">查询</el-button>
          <el-button @click="resetQuery">重置</el-button>
        </el-form-item>
      </el-form>

      <!--
        服务端禁止无条件全表扫描（§6.8 末段）。空条件时前端先拦一次，
        否则用户会看到 6103 而不知道为什么「查询」按钮不工作。
      -->
      <el-alert
        v-if="!hasCondition"
        type="info"
        :closable="false"
        show-icon
        title="请至少填写一个检索条件，或打开「仅看本人」"
        class="emg-scheme-page__alert"
      />

      <el-table :data="rows" v-loading="loading" size="small" border>
        <el-table-column prop="schemeId" label="编号" width="72" />
        <el-table-column prop="schemeName" label="方案名称" min-width="180" show-overflow-tooltip>
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openVersions(row)">{{ row.schemeName }}</el-button>
          </template>
        </el-table-column>
        <el-table-column prop="eventType" label="类型" width="96">
          <template #default="{ row }">{{ eventTypeLabel(row.eventType) }}</template>
        </el-table-column>
        <el-table-column prop="regionCode" label="区划" width="96" />
        <el-table-column prop="currentVersion" label="当前版本" width="86">
          <template #default="{ row }">v{{ row.currentVersion || 1 }}</template>
        </el-table-column>
        <el-table-column label="状态" width="92">
          <template #default="{ row }">
            <el-tag size="small" :type="statusType(row.status)">{{ statusLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="plotCount" label="图形数" width="72" />
        <el-table-column prop="createTime" label="创建时间" width="164" />
        <el-table-column label="操作" width="250" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openVersions(row)">版本</el-button>
            <el-button v-hasPermi="['emg:scheme:publish']" link type="primary" size="small"
                       :disabled="row.status === 'ARCHIVED'" @click="publish(row)">发布</el-button>
            <el-button v-hasPermi="['emg:scheme:share']" link type="primary" size="small"
                       :disabled="row.status !== 'PUBLISHED' && row.status !== 'SHARED'"
                       @click="openShare(row)">共享</el-button>
            <el-button v-hasPermi="['emg:scheme:export']" link type="primary" size="small"
                       @click="exportPackage(row)">导出</el-button>
            <el-button v-hasPermi="['emg:scheme:remove']" link type="danger" size="small"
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

    <el-drawer v-model="versionVisible" :title="current.schemeName || '方案版本'" size="860px">
      <el-row :gutter="12">
        <el-col :span="9">
          <div class="emg-scheme-page__section-head">版本链</div>
          <el-timeline>
            <el-timeline-item
              v-for="item in versions"
              :key="item.versionNo"
              :timestamp="item.createTime"
              placement="top"
              :type="selectedVersion === item.versionNo ? 'primary' : ''"
            >
              <div class="emg-scheme-page__version" @click="selectVersion(item)">
                <span>v{{ item.versionNo }}</span>
                <span class="emg-scheme-page__muted">{{ item.plotCount }} 图形</span>
                <el-tag v-if="item.versionNo === current.currentVersion" size="small" type="success">当前</el-tag>
                <el-tag v-if="item.published" size="small" type="warning">已发布</el-tag>
              </div>
              <div class="emg-scheme-page__muted">{{ item.changeNote || '无变更说明' }}</div>
            </el-timeline-item>
          </el-timeline>
          <el-empty v-if="!versions.length" description="暂无版本" :image-size="60" />
        </el-col>
        <el-col :span="15">
          <div class="emg-scheme-page__section-head">
            版本详情
            <el-button
              v-hasPermi="['emg:scheme:edit']"
              size="small"
              type="primary"
              :disabled="!selectedVersion"
              @click="restore"
            >恢复为新版本</el-button>
          </div>
          <el-descriptions v-if="versionDetail" :column="2" border size="small">
            <el-descriptions-item label="版本号">v{{ versionDetail.versionNo }}</el-descriptions-item>
            <el-descriptions-item label="图形数">{{ versionDetail.plotCount }}</el-descriptions-item>
            <el-descriptions-item label="动作数">{{ versionDetail.actionCount ?? '—' }}</el-descriptions-item>
            <el-descriptions-item label="快照摘要">{{ versionDetail.digest || '—' }}</el-descriptions-item>
            <el-descriptions-item label="变更说明" :span="2">{{ versionDetail.changeNote || '—' }}</el-descriptions-item>
          </el-descriptions>
          <el-empty v-else description="选择左侧版本查看详情" :image-size="60" />

          <div class="emg-scheme-page__section-head">重放</div>
          <ReplayTimeline
            v-if="selectedVersion"
            :events="replayEvents"
            :cursor="replayCursor"
            :playing="replayPlaying"
            :speed="replaySpeed"
            @play="startReplay"
            @pause="pauseReplay"
            @step="stepReplay"
            @speed-change="(v) => (replaySpeed = v)"
            @seek="seekReplay"
          />
        </el-col>
      </el-row>
    </el-drawer>

    <el-dialog v-model="shareVisible" title="共享方案" width="460px">
      <el-form label-width="96px" size="small">
        <el-form-item label="目标版本">
          <el-select v-model="share.versionNo" style="width: 100%">
            <el-option v-for="item in versions" :key="item.versionNo"
                       :label="'v' + item.versionNo" :value="item.versionNo" />
          </el-select>
        </el-form-item>
        <el-form-item label="目标单位">
          <el-input v-model="share.targetText" placeholder="部门 ID 或单位编码，多个用逗号分隔" />
        </el-form-item>
        <el-form-item label="到期时间">
          <el-date-picker v-model="share.expireAt" type="datetime" value-format="YYYY-MM-DDTHH:mm:ssZ"
                          placeholder="不填表示长期" style="width: 100%" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="shareVisible = false">取消</el-button>
        <el-button type="primary" @click="submitShare">共享</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="EmgScheme">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  listScheme, listSchemeVersion, getSchemeVersion, restoreSchemeVersion,
  publishScheme, shareScheme, delScheme, exportScheme, getSchemeReplay
} from '@/api/emg/scheme'
import ReplayTimeline from '@/components/emg/ReplayTimeline.vue'

const loading = ref(false)
const rows = ref([])
const total = ref(0)
const query = reactive({
  schemeName: '',
  eventType: '',
  status: '',
  regionCode: '',
  onlyMine: false,
  pageNum: 1,
  pageSize: 20
})

const versionVisible = ref(false)
const current = ref({})
const versions = ref([])
const selectedVersion = ref(null)
const versionDetail = ref(null)

/** 回放状态：事件序列、游标（1 基）、播放中标记与速度 */
const replayEvents = ref([])
const replayCursor = ref(0)
const replayPlaying = ref(false)
const replaySpeed = ref(1)
/** 定时器句柄：离开抽屉/切版本时必须清掉，否则会在后台继续推进游标 */
let replayTimer = 0

const shareVisible = ref(false)
const share = reactive({ versionNo: null, targetText: '', expireAt: '' })

const eventTypes = [
  { value: 'FIRE', label: '火灾' },
  { value: 'RESCUE', label: '救援' },
  { value: 'FLOOD', label: '防汛' },
  { value: 'ACCIDENT', label: '事故灾难' },
  { value: 'SECURITY', label: '安保维稳' },
  { value: 'DRILL', label: '演练' }
]

/** 服务端强制要求至少一个条件（§6.8「禁止无条件全表扫描」） */
const hasCondition = computed(() => {
  return !!(query.schemeName || query.eventType || query.status || query.regionCode || query.onlyMine)
})

function eventTypeLabel(value) {
  const hit = eventTypes.find((item) => item.value === value)
  return hit ? hit.label : (value || '—')
}

function statusLabel(status) {
  return { DRAFT: '草稿', PUBLISHED: '已发布', SHARED: '已共享', ARCHIVED: '已归档' }[status] || status || '—'
}

function statusType(status) {
  return { DRAFT: 'info', PUBLISHED: 'success', SHARED: 'warning', ARCHIVED: '' }[status] || 'info'
}

/** 查询：条件不足时不发请求（省一次 6103 的往返） */
function search() {
  if (!hasCondition.value) {
    ElMessage.warning('请至少填写一个检索条件，或打开「仅看本人」')
    return
  }
  query.pageNum = 1
  load()
}

async function load() {
  if (!hasCondition.value) {
    rows.value = []
    total.value = 0
    return
  }
  loading.value = true
  try {
    // 后端参数名：statuses（逗号分隔）与 mine；不是 status/onlyMine
    const params = {
      schemeName: query.schemeName || undefined,
      eventType: query.eventType || undefined,
      statuses: query.status || undefined,
      regionCode: query.regionCode || undefined,
      mine: query.onlyMine || undefined,
      pageNum: query.pageNum,
      pageSize: query.pageSize
    }
    const res = await listScheme(params)
    rows.value = res.data?.rows || []
    total.value = res.data?.total || 0
  } catch (e) {
    rows.value = []
  } finally {
    loading.value = false
  }
}

function resetQuery() {
  query.schemeName = ''
  query.eventType = ''
  query.status = ''
  query.regionCode = ''
  query.onlyMine = false
  query.pageNum = 1
  load()
}

/** 打开版本抽屉：版本链只增不改，选中最新版本作为默认 */
async function openVersions(row) {
  current.value = row
  versionVisible.value = true
  selectedVersion.value = null
  versionDetail.value = null
  try {
    const res = await listSchemeVersion(row.schemeId)
    versions.value = res.data || []
    const latest = versions.value.reduce((a, b) => ((b.versionNo || 0) > (a.versionNo || 0) ? b : a), {})
    if (latest && latest.versionNo) {
      selectVersion(latest)
    }
  } catch (e) {
    versions.value = []
  }
}

async function selectVersion(item) {
  pauseReplay()
  selectedVersion.value = item.versionNo
  replayEvents.value = []
  replayCursor.value = 0
  try {
    const [detailRes, replayRes] = await Promise.all([
      getSchemeVersion(current.value.schemeId, item.versionNo),
      // 后端重放只支持游标（afterSeq/pageSize）；版本首帧取自 E703 的 snapshot
      getSchemeReplay(current.value.schemeId, { pageSize: 500 })
    ])
    versionDetail.value = detailRes.data || null
    replayEvents.value = replayRes.data?.events || []
  } catch (e) {
    versionDetail.value = null
    replayEvents.value = []
  }
}

/**
 * 启动回放。
 *
 * <p>为什么用 900ms 基准间隔而不是真实时间差：§8.3 要求「相邻记录间隔超过 3 秒折叠为 0.3 秒」，
 * 统一固定步长 + 折叠规则更接近「概览播放」的语义；1 倍速下 900ms/条足以让人看清，
 * 8 倍速时压缩到约 110ms/条，1 万条仍能在 30 秒内走完。</p>
 */
function startReplay() {
  if (!replayEvents.value.length) return
  if (replayCursor.value >= replayEvents.value.length) {
    replayCursor.value = 0
  }
  replayPlaying.value = true
  tickReplay()
}

function tickReplay() {
  clearTimeout(replayTimer)
  const base = 900 / Math.max(1, replaySpeed.value)
  replayTimer = window.setTimeout(() => {
    if (!replayPlaying.value) return
    replayCursor.value += 1
    if (replayCursor.value >= replayEvents.value.length) {
      replayPlaying.value = false
      return
    }
    tickReplay()
  }, base)
}

function pauseReplay() {
  replayPlaying.value = false
  clearTimeout(replayTimer)
}

function stepReplay() {
  if (replayCursor.value < replayEvents.value.length) {
    replayCursor.value += 1
  }
}

function seekReplay(cursor) {
  pauseReplay()
  replayCursor.value = Math.min(replayEvents.value.length, Math.max(0, Number(cursor) || 0))
}

/** 恢复为新版本：已归档版本不可变，恢复只是基于旧快照再生成一版 */
async function restore() {
  try {
    const { value } = await ElMessageBox.prompt(
      '将基于 v' + selectedVersion.value + ' 生成一个新版本，原版本保持不变。请填写变更说明',
      '恢复为新版本',
      { inputPlaceholder: '如：按 v2 修正后重新归档' }
    )
    await restoreSchemeVersion(current.value.schemeId, selectedVersion.value, { changeNote: value })
    ElMessage.success('已生成新版本')
    await openVersions(current.value)
  } catch (e) {
    // 取消
  }
}

async function publish(row) {
  try {
    await ElMessageBox.confirm('发布后方案将出现在共享列表中，确认发布 ' + row.schemeName + '？', '发布方案', {
      type: 'warning'
    })
    await publishScheme(row.schemeId)
    ElMessage.success('已发布')
    await load()
  } catch (e) {
    // 取消
  }
}

function openShare(row) {
  current.value = row
  share.versionNo = row.currentVersion || null
  share.targetText = ''
  share.expireAt = ''
  shareVisible.value = true
  if (!versions.value.length) {
    listSchemeVersion(row.schemeId).then((res) => {
      versions.value = res.data || []
    }).catch(() => {})
  }
}

async function submitShare() {
  // 后端共享是「单目标」模型（targetType + targetId），一次一条记录；
  // 界面聚合多目标在服务端看是多次调用，这里逐个提交并汇总结果。
  const targets = String(share.targetText || '')
    .split(/[,，\s]+/)
    .filter(Boolean)
  if (!share.versionNo || !targets.length) {
    ElMessage.warning('请选择版本并填写至少一个共享目标')
    return
  }
  try {
    for (const targetId of targets) {
      await shareScheme(current.value.schemeId, {
        versionNo: share.versionNo,
        targetType: 'DEPT',
        targetId: Number(targetId) || targetId,
        expireAt: share.expireAt || undefined
      })
    }
    ElMessage.success('已共享')
    shareVisible.value = false
    await load()
  } catch (e) {
    // 拦截器提示
  }
}

/** 导出方案包：任务式返回，若同步返回 blob 由拦截器按 responseType 处理 */
async function exportPackage(row) {
  try {
    const res = await exportScheme(row.schemeId)
    const taskId = res.data?.taskId || res.data
    ElMessage.success(taskId ? '导出任务已提交：' + taskId : '导出已开始')
  } catch (e) {
    // 拦截器提示
  }
}

async function remove(row) {
  try {
    await ElMessageBox.confirm('删除为软删；已共享方案须先撤销共享。确认删除？', '删除方案', { type: 'warning' })
    await delScheme(row.schemeId)
    ElMessage.success('已删除')
    await load()
  } catch (e) {
    // 取消
  }
}

onMounted(() => {
  // 首屏给一个默认条件（仅看本人），避免用户面对空表与一条 6103
  query.onlyMine = true
  load()
})
</script>

<style lang="scss" scoped>
.emg-scheme-page {
  padding: 12px;

  &__header {
    display: flex;
    align-items: center;
    justify-content: space-between;
  }

  &__filter {
    margin-bottom: 8px;
  }

  &__alert {
    margin-bottom: 8px;
  }

  &__section-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    font-weight: 600;
    margin: 12px 0 8px;
  }

  &__version {
    display: flex;
    align-items: center;
    gap: 8px;
    cursor: pointer;
  }

  &__muted {
    color: #909399;
    font-size: 12px;
  }
}
</style>