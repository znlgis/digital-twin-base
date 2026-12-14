<template>
  <!--
    房间管理（§7.5 表 7-6 /emg/room）。

    版式：上筛选下表 + 右侧抽屉。房间是本系统一切协同作业的入口，
    列表把「状态 / 在线数 / 到期时间」放在前排，是因为值班员最常问的两句话是
    「哪个房间还开着」「什么时候到期」，而不是「谁建的」。
  -->
  <div class="emg-room-page">
    <el-card shadow="never">
      <template #header>
        <div class="emg-room-page__header">
          <span>协同房间</span>
          <div>
            <el-button v-hasPermi="['emg:room:add']" size="small" type="primary"
                       @click="openCreate">新建房间</el-button>
            <el-button size="small" @click="load" :loading="loading">刷新</el-button>
          </div>
        </div>
      </template>

      <el-form :model="query" inline size="small" class="emg-room-page__filter">
        <el-form-item label="关键词">
          <el-input v-model="query.keyword" placeholder="事件名称" clearable @keyup.enter="load" />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="query.status" placeholder="全部" clearable style="width: 130px">
            <el-option label="进行中" value="OPEN" />
            <el-option label="已关闭" value="CLOSED" />
            <el-option label="已过期" value="EXPIRED" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="load">查询</el-button>
          <el-button @click="resetQuery">重置</el-button>
        </el-form-item>
      </el-form>

      <el-table :data="rows" v-loading="loading" size="small" border>
        <el-table-column prop="roomNo" label="房间号" width="176" show-overflow-tooltip>
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openDetail(row)">{{ row.roomNo }}</el-button>
          </template>
        </el-table-column>
        <el-table-column prop="eventName" label="事件名称" min-width="180" show-overflow-tooltip />
        <el-table-column prop="eventType" label="类型" width="96">
          <template #default="{ row }">
            <el-tag size="small">{{ eventTypeLabel(row.eventType) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="96">
          <template #default="{ row }">
            <el-tag size="small" :type="statusType(row.status)">{{ row.statusLabel || row.status }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="maxMembers" label="上限" width="64" />
        <el-table-column prop="expireAt" label="到期时间" width="168" />
        <el-table-column prop="createTime" label="创建时间" width="168" />
        <el-table-column label="操作" width="210" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openDetail(row)">详情</el-button>
            <el-button link type="primary" size="small" @click="gotoWorkbench(row)">进入工作台</el-button>
            <el-button v-hasPermi="['emg:room:edit']" link type="warning" size="small"
                       :disabled="row.status !== 'OPEN'" @click="close(row)">关闭</el-button>
            <el-button v-hasPermi="['emg:room:remove']" link type="danger" size="small"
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

    <!-- 新建抽屉：三段式（基础信息 / 模板 / 口令与有效期）由 EmgRoomForm 承担 -->
    <el-drawer v-model="createVisible" title="新建协同房间" size="520px">
      <EmgRoomForm ref="formRef" v-model="form" :templates="templates" />
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitCreate">创建并进入</el-button>
      </template>
    </el-drawer>

    <!-- 详情抽屉：房间信息 + 成员 + 入口 -->
    <el-drawer v-model="detailVisible" :title="detail.roomNo ? '房间 ' + detail.roomNo : '房间详情'" size="720px">
      <el-descriptions :column="2" border size="small">
        <el-descriptions-item label="事件名称">{{ detail.eventName }}</el-descriptions-item>
        <el-descriptions-item label="事件类型">{{ eventTypeLabel(detail.eventType) }}</el-descriptions-item>
        <el-descriptions-item label="状态">
          <el-tag size="small" :type="statusType(detail.status)">{{ detail.statusLabel || detail.status }}</el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="成员数">{{ detail.memberCount }} / {{ detail.maxMembers }}</el-descriptions-item>
        <el-descriptions-item label="我的权限">{{ permLabel(detail.myPerm) }}</el-descriptions-item>
        <el-descriptions-item label="到期时间">{{ detail.expireAt }}</el-descriptions-item>
      </el-descriptions>

      <div class="emg-room-page__section">
        <div class="emg-room-page__section-head">
          <span>成员（{{ members.length }}）</span>
          <div>
            <el-button v-hasPermi="['emg:member:add']" size="small" @click="openInvite">添加成员</el-button>
            <el-button size="small" @click="loadMembers" :loading="memberLoading">刷新</el-button>
          </div>
        </div>
        <EmgMemberTable
          :members="members"
          :loading="memberLoading"
          :disabled="detail.myPerm === 'VIEW'"
          @perm-change="onPermChange"
          @kick="onKick"
          @remove="onRemoveMember"
        />
      </div>

      <template #footer>
        <el-button @click="gotoWorkbench(detail)">进入标绘工作台</el-button>
        <el-button v-hasPermi="['emg:room:edit']" type="warning" plain
                   :disabled="detail.status !== 'OPEN'" @click="close(detail)">关闭房间</el-button>
      </template>
    </el-drawer>

    <!-- 邀请弹窗：管理员手工填用户 ID。目录选择的完整用户树属平台能力，
         这里保持最小实现（可换成人选组件而不改接口） -->
    <el-dialog v-model="inviteVisible" title="添加成员" width="420px">
      <el-form label-width="86px" size="small">
        <el-form-item label="目标类型">
          <el-select v-model="invite.targetType" style="width: 100%">
            <el-option label="用户" value="USER" />
            <el-option label="部门" value="DEPT" />
            <el-option label="角色" value="ROLE" />
          </el-select>
        </el-form-item>
        <el-form-item label="目标 ID">
          <el-input v-model="invite.targetIdsText" placeholder="多个用逗号分隔" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="inviteVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitInvite">发送邀请</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="EmgRoom">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  listRoom, getRoom, addRoom, closeRoom, delRoom, inviteMembers
} from '@/api/emg/room'
import { listMember, changeMemberPerm, kickMember, removeMember } from '@/api/emg/member'
import { listRoomTemplate } from '@/api/emg/template'
import EmgRoomForm from '@/components/emg/EmgRoomForm.vue'
import EmgMemberTable from '@/components/emg/EmgMemberTable.vue'

const router = useRouter()

const loading = ref(false)
const saving = ref(false)
const rows = ref([])
const total = ref(0)
const query = reactive({ keyword: '', status: '', pageNum: 1, pageSize: 20 })

const createVisible = ref(false)
const formRef = ref(null)
const form = ref({})
const templates = ref([])

const detailVisible = ref(false)
const detail = ref({})
const members = ref([])
const memberLoading = ref(false)

const inviteVisible = ref(false)
const invite = reactive({ targetType: 'USER', targetIdsText: '' })

/** 事件类型的中文名：与建房表单的字典保持一份来源 */
const EVENT_TYPE_LABELS = {
  FIRE: '火灾', RESCUE: '救援', FLOOD: '防汛',
  ACCIDENT: '事故灾难', SECURITY: '安保维稳', DRILL: '演练'
}

/**
 * 类型标签。
 *
 * <p>后端 eventType 可能返回编码或中文标签（EmgEventType 同时接受两者），
 * 这里两种都认：命中字典取中文，否则原样显示，避免出现空白列。</p>
 */
function eventTypeLabel(value) {
  return EVENT_TYPE_LABELS[value] || value || '—'
}

/** 状态标签配色：进行中绿、已关闭灰、已过期橙 */
function statusType(status) {
  if (status === 'OPEN') return 'success'
  if (status === 'EXPIRED') return 'warning'
  return 'info'
}

/** 权限中文名 */
function permLabel(perm) {
  return { VIEW: '只读', PLOT: '标绘', EDIT: '编辑' }[perm] || perm || '—'
}

/** 拉取房间分页（E107） */
async function load() {
  loading.value = true
  try {
    const res = await listRoom(query)
    rows.value = res.data?.rows || []
    total.value = res.data?.total || 0
  } catch (e) {
    rows.value = []
  } finally {
    loading.value = false
  }
}

function resetQuery() {
  query.keyword = ''
  query.status = ''
  query.pageNum = 1
  load()
}

/** 打开建房抽屉：顺带拉可用模板（失败不阻断建房，§5.2 异常处理） */
async function openCreate() {
  form.value = { maxMembers: 50, expireHours: 24 }
  createVisible.value = true
  try {
    const res = await listRoomTemplate({ pageNum: 1, pageSize: 100, status: '0' })
    templates.value = res.data?.rows || []
  } catch (e) {
    templates.value = []
  }
}

async function submitCreate() {
  const ok = formRef.value ? await formRef.value.validate() : true
  if (!ok) return
  saving.value = true
  try {
    const res = await addRoom(form.value)
    const roomNo = res.data?.roomNo
    ElMessage.success('房间已创建：' + (roomNo || ''))
    createVisible.value = false
    await load()
    if (roomNo) {
      gotoWorkbench({ roomNo })
    }
  } catch (e) {
    // 错误提示已由 request 拦截器统一弹出（6101/6004 等业务码都会到达这里）
  } finally {
    saving.value = false
  }
}

/** 打开详情：并行取房间详情与成员列表 */
async function openDetail(row) {
  if (!row || !row.roomNo) return
  try {
    const res = await getRoom(row.roomNo)
    detail.value = res.data || {}
    detailVisible.value = true
    await loadMembers()
  } catch (e) {
    // 房间已删除/无权查看由拦截器提示
  }
}

async function loadMembers() {
  if (!detail.value.roomNo) return
  memberLoading.value = true
  try {
    const res = await listMember(detail.value.roomNo)
    members.value = res.data || []
  } catch (e) {
    members.value = []
  } finally {
    memberLoading.value = false
  }
}

/** 权限调整：降级需要二次确认（表 5-3 注释「权限只升不降需二次确认」） */
async function onPermChange(row, perm) {
  const order = { VIEW: 1, PLOT: 2, EDIT: 3 }
  const down = (order[perm] || 0) < (order[row.perm] || 0)
  try {
    if (down) {
      await ElMessageBox.confirm(
        '将 ' + row.userName + ' 从 ' + permLabel(row.perm) + ' 降为 ' + permLabel(perm) + '，降级后立即生效，确认？',
        '权限降级',
        { type: 'warning' }
      )
    }
    await changeMemberPerm(detail.value.roomNo, row.userId, { perm })
    ElMessage.success('权限已更新')
    await loadMembers()
  } catch (e) {
    // 取消或请求失败：保持原值（下拉是受控的 model-value，不写回就不会脏）
  }
}

async function onKick(row) {
  try {
    const { value } = await ElMessageBox.prompt('踢出后该席位立即断开且重连被拒，请填写原因', '踢出成员', {
      inputPlaceholder: '如：重复登录 / 账号异常',
      type: 'warning'
    })
    await kickMember(detail.value.roomNo, row.userId, { reason: value || '' })
    ElMessage.success('已踢出')
    await loadMembers()
  } catch (e) {
    // 取消
  }
}

async function onRemoveMember(row) {
  try {
    await ElMessageBox.confirm('移除后成员记录置为已移除，确认？', '移除成员', { type: 'warning' })
    await removeMember(detail.value.roomNo, row.userId)
    ElMessage.success('已移除')
    await loadMembers()
  } catch (e) {
    // 取消
  }
}

function openInvite() {
  invite.targetType = 'USER'
  invite.targetIdsText = ''
  inviteVisible.value = true
}

async function submitInvite() {
  const ids = String(invite.targetIdsText || '')
    .split(/[,，\s]+/)
    .map((v) => Number(v))
    .filter((v) => Number.isFinite(v) && v > 0)
  if (!ids.length) {
    ElMessage.warning('请填写至少一个目标 ID')
    return
  }
  saving.value = true
  try {
    await inviteMembers(detail.value.roomNo, { targetType: invite.targetType, targetIds: ids })
    ElMessage.success('邀请已发送')
    inviteVisible.value = false
  } catch (e) {
    // 拦截器已提示
  } finally {
    saving.value = false
  }
}

/** 关闭房间：二次确认并填写原因（后端当前不落请求体，原因写入审计备注由服务层留痕） */
async function close(row) {
  try {
    const { value } = await ElMessageBox.prompt('关闭后所有席位断开且禁止写入，请填写关闭原因', '关闭房间', {
      inputPlaceholder: '如：事件处置结束',
      inputValidator: (v) => (v && v.trim() ? true : '请填写关闭原因'),
      type: 'warning'
    })
    await closeRoom(row.roomNo)
    ElMessage.success('房间已关闭（原因：' + value + '）')
    await load()
    if (detail.value.roomNo === row.roomNo) {
      detail.value.status = 'CLOSED'
    }
  } catch (e) {
    // 取消
  }
}

async function remove(row) {
  try {
    await ElMessageBox.confirm('删除为逻辑删除，成员全部移除，确认删除 ' + row.roomNo + '？', '删除房间', {
      type: 'warning'
    })
    await delRoom(row.roomNo)
    ElMessage.success('已删除')
    detailVisible.value = false
    await load()
  } catch (e) {
    // 取消
  }
}

/**
 * 进入标绘工作台。
 *
 * <p>工作台在门户（portal）而不是管理端：§5.1 明确「所有会话内操作都在门户完成」，
 * 管理端只承担会话外的管理。这里跳的是门户的绝对路径，因为两个工程独立部署，
 * 管理端没有门户的路由表。</p>
 */
function gotoWorkbench(row) {
  if (!row || !row.roomNo) return
  window.open('/portal/emg/room/' + encodeURIComponent(row.roomNo), '_blank', 'noopener')
}

onMounted(load)
</script>

<style lang="scss" scoped>
.emg-room-page {
  padding: 12px;

  &__header {
    display: flex;
    align-items: center;
    justify-content: space-between;
  }

  &__filter {
    margin-bottom: 8px;
  }

  &__section {
    margin-top: 16px;
  }

  &__section-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    margin-bottom: 8px;
    font-weight: 600;
  }
}
</style>