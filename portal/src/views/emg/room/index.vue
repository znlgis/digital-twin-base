<template>
  <!--
    协同标绘工作台（§7.2 表 7-2 四区布局）。

    四区：顶部状态栏 / 左侧成员与图层 / 中间地图画布 / 右侧属性与留痕。
    地图复用平台的 MapFrame（iframe + embed），业务图形用宿主侧 SVG 覆盖层渲染，
    原因见 EmgPlotLayer 的组件注释（embed 没有 updateLayer/removeLayer）。

    折叠状态持久化到 localStorage：现场习惯一旦形成，每次进房间都重新展开两侧面板
    会挤压本来就有限的地图宽度。
  -->
  <div class="emg-workbench">
    <EmgRoomHeader
      :room-no="roomNo"
      :detail="room.detail"
      :status="room.connection"
      :mode="socketMode"
      :online-count="member.onlineCount"
      :my-perm="room.myPerm"
      @open-timeline="timelineOpen = true"
      @exit="exitRoom"
    />

    <div v-if="room.closedReason" class="emg-workbench__closed">
      <el-alert type="error" :closable="false" show-icon
                :title="'房间已关闭：' + room.closedReason"
                description="当前仅可查看，写操作已禁用。" />
    </div>

    <div class="emg-workbench__body">
      <!-- 左区：成员 + 图形树 -->
      <aside class="emg-workbench__left" :class="{ 'is-collapsed': leftCollapsed }">
        <div v-if="!leftCollapsed" class="emg-workbench__left-inner">
          <EmgMemberPanel :members="member.members" />
          <el-divider class="emg-workbench__divider" />
          <EmgPlotLayerTree
            :plots="plotStore.plots"
            :selected-ids="plotStore.selectedIds"
            :group-visible="groupVisible"
            @select="onSelect"
            @toggle-visible="onToggleVisible"
            @toggle-group="onToggleGroup"
            @refresh="loadPlots"
          />
        </div>
        <button class="emg-workbench__collapse" @click="toggleLeft">
          {{ leftCollapsed ? '»' : '«' }}
        </button>
      </aside>

      <!-- 中区：地图 + 叠加层 + 工具条 -->
      <section class="emg-workbench__map" ref="mapBoxRef"
               @mousemove="onMouseMove" @click="onMapClick" @dblclick="onFinishSketch">
        <MapFrame
          ref="mapFrameRef"
          :src="MAP_SRC"
          :origin="MAP_ORIGIN"
          :initial-view="initialView"
          @ready="onMapReady"
          @error="onMapError"
        />

        <!--
          叠加层只在 bearing/pitch 为 0 时渲染：倾斜旋转下线性投影会错位，
          隐藏比画错更诚实（见 utils/emgProjection）。
        -->
        <div v-if="overlayReady" class="emg-workbench__overlay" :class="{ 'is-drawing': drawing }">
          <EmgPlotLayer
            :plots="plotStore.visiblePlots"
            :selected-ids="plotStore.selectedIds"
            :size="viewport.size.value"
            :project="projectCoord"
            :group-visible="groupVisible"
            @select="onSelect"
          />
          <EmgSketchLayer
            :points="draw.points.value"
            :tool="draw.tool.value"
            :style="draw.style.value"
            :hover="hoverPoint"
            :size="viewport.size.value"
            :project="projectCoord"
          />
          <EmgCursorLayer
            :cursors="member.cursors"
            :self-user-id="selfUserId"
            :size="viewport.size.value"
            :project="projectCoord"
          />
        </div>
        <div v-else-if="mapReady" class="emg-workbench__overlay-hint">
          当前视角（旋转/倾斜）不支持业务叠加，请复位为平面视角
        </div>

        <div class="emg-workbench__toolbar">
          <EmgPlotToolbar
            :tool="draw.tool.value"
            :disabled="readOnly"
            :has-draft="draw.hasDraft.value"
            :selected-count="plotStore.selectedIds.length"
            @change-tool="onChangeTool"
            @finish="onFinishSketch"
            @undo="draw.undoPoint"
            @cancel="draw.cancel"
            @delete-selected="onDeleteSelected"
          />
        </div>

        <div v-if="mapError" class="emg-workbench__map-error">
          <el-icon><warning-filled /></el-icon>
          <span>{{ mapError }}</span>
        </div>
      </section>

      <!-- 右区：属性 + 卡片入口 -->
      <aside class="emg-workbench__right" :class="{ 'is-collapsed': rightCollapsed }">
        <div v-if="!rightCollapsed" class="emg-workbench__right-inner">
          <EmgPropertyPanel
            :plot="currentPlot"
            :bindings="currentBindings"
            :disabled="readOnly || !canEditPlot"
            @save="onSaveProperty"
            @toggle-visible="(plot, visible) => onToggleVisible(plot, visible)"
            @toggle-lock="onToggleLock"
            @delete="onDeletePlot"
            @open-card="onOpenCard"
            @bind-action="onOpenAction"
            @unbind-action="onUnbindAction"
            @zindex-change="onZindexChange"
          />
        </div>
        <button class="emg-workbench__collapse is-right" @click="toggleRight">
          {{ rightCollapsed ? '«' : '»' }}
        </button>
      </aside>
    </div>

    <!-- 留痕抽屉 -->
    <el-drawer v-model="timelineOpen" title="留痕与回放" size="420px" direction="rtl">
      <EmgTimelinePanel
        :logs="logs"
        :timeline="replay.queue.value"
        :members="member.members"
        :playing="replay.playing.value"
        :replaying="replay.replaying.value"
        :speed="replay.speed.value"
        :cursor="replay.cursor.value"
        :selected-ids="plotStore.selectedIds"
        @close="timelineOpen = false"
        @refresh="loadTimeline"
        @filter-change="onFilterChange"
        @play="onReplayPlay"
        @pause="replay.pause"
        @step="replay.step"
        @speed-change="(v) => (replay.speed.value = v)"
        @locate="onLocate"
        @tour="onTour"
      />
    </el-drawer>

    <!-- 卡片浮层 -->
    <EmgCardViewer v-if="cardVisible" :card="card" @close="cardVisible = false" />

    <!-- 动作绑定弹窗 -->
    <el-dialog v-model="actionVisible" title="绑定动作" width="460px">
      <el-form label-width="88px" size="small">
        <el-form-item label="动作">
          <el-select v-model="bindForm.actionId" filterable style="width: 100%" placeholder="选择动作库中的动作">
            <el-option v-for="item in actionOptions" :key="item.actionId"
                       :label="(item.actionName || '') + '（' + typeLabel(item.actionType) + '）'"
                       :value="item.actionId" />
          </el-select>
        </el-form-item>
        <el-form-item label="循环次数">
          <el-input-number v-model="bindForm.loop" :min="1" :max="99" />
        </el-form-item>
        <el-form-item label="时长（毫秒）">
          <el-input-number v-model="bindForm.duration" :min="500" :max="60000" :step="500" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="actionVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitBindAction">绑定</el-button>
      </template>
    </el-dialog>

    <!-- 加入房间（口令）弹窗 -->
    <el-dialog v-model="joinVisible" title="加入房间" width="380px" :close-on-click-modal="false">
      <el-form label-width="72px" size="small">
        <el-form-item label="房间号">
          <el-input v-model="joinForm.roomNo" disabled />
        </el-form-item>
        <el-form-item label="口令">
          <el-input v-model="joinForm.password" type="password" show-password placeholder="房间无口令可留空" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="exitRoom">返回</el-button>
        <el-button type="primary" :loading="joining" @click="doJoin">加入</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="EmgRoomWorkbench">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { WarningFilled } from '@element-plus/icons-vue'
import MapFrame from '@/components/map/MapFrame.vue'
import EmgRoomHeader from '@/components/emg/EmgRoomHeader.vue'
import EmgMemberPanel from '@/components/emg/EmgMemberPanel.vue'
import EmgPlotLayerTree from '@/components/emg/EmgPlotLayerTree.vue'
import EmgPlotToolbar from '@/components/emg/EmgPlotToolbar.vue'
import EmgPropertyPanel from '@/components/emg/EmgPropertyPanel.vue'
import EmgTimelinePanel from '@/components/emg/EmgTimelinePanel.vue'
import EmgCardViewer from '@/components/emg/EmgCardViewer.vue'
import EmgPlotLayer from '@/components/emg/EmgPlotLayer.vue'
import EmgSketchLayer from '@/components/emg/EmgSketchLayer.vue'
import EmgCursorLayer from '@/components/emg/EmgCursorLayer.vue'
import { MAP_SRC, MAP_ORIGIN, DEFAULT_VIEW } from '@/config'
import { getRoom, joinRoom, listRoomEvents } from '@/api/emg/room'
import { listMember, getPresence } from '@/api/emg/member'
import { listPlot, addPlot, updatePlot, delPlot, setPlotVisible, setPlotLock, setPlotZindex, getPlotCard } from '@/api/emg/plot'
import { listAction, bindPlotAction, unbindPlotAction } from '@/api/emg/action'
import { listPlotLog, listTimeline, replayLog } from '@/api/emg/log'
import { useEmgRoomStore } from '@/stores/emg/room'
import { useEmgPlotStore } from '@/stores/emg/plot'
import { useEmgMemberStore } from '@/stores/emg/member'
import { createDispatcher } from '@/composables/emg/dispatch'
import { useCollabSocket } from '@/composables/emg/useCollabSocket'
import { usePlotDraw, PLOT_TOOLS } from '@/composables/emg/usePlotDraw'
import { useReplay } from '@/composables/emg/useReplay'
import { useEmgViewport } from '@/composables/emg/useEmgViewport'
import { buildWsUrl } from '@/utils/emgSocketUrl'
import { getToken } from '@/utils/auth'
import useUserStore from '@/store/modules/user'
import { coordinatesOf } from '@/utils/emgProjection'

const route = useRoute()
const router = useRouter()

const roomNo = ref(String(route.params.roomNo || ''))
const room = useEmgRoomStore()
const plotStore = useEmgPlotStore()
const member = useEmgMemberStore()
const viewport = useEmgViewport()

const mapFrameRef = ref(null)
const mapBoxRef = ref(null)
const mapReady = ref(false)
const mapError = ref('')
const initialView = ref(DEFAULT_VIEW)

const leftCollapsed = ref(readCollapsed('left'))
const rightCollapsed = ref(readCollapsed('right'))
const timelineOpen = ref(false)
const groupVisible = reactive({ ICON: true, LINE: true, AREA: true, TEXT: true })

const logs = ref([])
const logFilter = reactive({ operatorId: undefined, opType: '' })
const hoverPoint = ref(null)
const selfUserId = ref(null)
const socketMode = ref('ws')
const saving = ref(false)

const cardVisible = ref(false)
const card = ref(null)

const actionVisible = ref(false)
const bindForm = reactive({ actionId: null, loop: 1, duration: 2000 })
const actionOptions = ref([])
const bindingTarget = ref(null)

const joinVisible = ref(false)
const joining = ref(false)
const joinForm = reactive({ roomNo: '', password: '' })

/** 只读：VIEW 档、房间已关闭、或回放中 */
const readOnly = computed(() => room.readOnly || replay.replaying.value)

/** 当前选中图形（单选时展示属性） */
const currentPlot = computed(() => {
  if (plotStore.selectedIds.length !== 1) return null
  return plotStore.map[plotStore.selectedIds[0]] || null
})

/** 选中图形的动作绑定 */
const currentBindings = computed(() => {
  if (!currentPlot.value) return []
  return plotStore.actions[currentPlot.value.plotId] || []
})

/** 锁定图形对非 EDIT 席位只读（§5.5「锁定优先于权限」） */
const canEditPlot = computed(() => {
  const plot = currentPlot.value
  if (!plot) return false
  return !plot.locked || room.canEdit
})

/**
 * 是否处于「落点绘制」状态。
 *
 * <p>地图是 iframe，宿主收不到 iframe 内的点击；只有在绘制工具激活时把 SVG 覆盖层
 * 临时设为可命中（见 .emg-workbench__overlay.is-drawing），点击才会落到宿主 DOM 上，
 * 再经 unproject 反算成经纬度。工具切回选择/移动时覆盖层恢复 pointer-events:none，
 * 地图的平移缩放不受影响。</p>
 */
const drawing = computed(() => {
  const tool = draw.tool.value
  return tool === PLOT_TOOLS.ICON || tool === PLOT_TOOLS.LINE || tool === PLOT_TOOLS.POLY || tool === PLOT_TOOLS.TEXT
})

/** 叠加层可渲染：地图就绪 + 视口支持 + 有尺寸 */
const overlayReady = computed(() => {
  return mapReady.value
    && viewport.supported.value
    && viewport.viewport.value != null
    && viewport.size.value.width > 0
})

/**
 * 投影函数：直接包一层，避免模板里反复写 viewport.viewport.value。
 *
 * @param {[number, number]} coordinate 经纬度
 * @returns {{x:number, y:number}} 画布坐标
 */
function projectCoord(coordinate) {
  return viewport.projectCoord(coordinate)
}

/** 折叠状态读写（持久化到 localStorage，key 带房间维度） */
function readCollapsed(side) {
  try {
    return window.localStorage.getItem('emg-workbench:' + side) === '1'
  } catch (e) {
    return false
  }
}

function toggleLeft() {
  leftCollapsed.value = !leftCollapsed.value
  persistCollapsed('left', leftCollapsed.value)
}

function toggleRight() {
  rightCollapsed.value = !rightCollapsed.value
  persistCollapsed('right', rightCollapsed.value)
}

function persistCollapsed(side, value) {
  try {
    window.localStorage.setItem('emg-workbench:' + side, value ? '1' : '0')
  } catch (e) {
    // 隐私模式下 localStorage 可能不可写，忽略
  }
}

// ---------------------------------------------------------------- 数据加载

/**
 * 进入房间：先取详情（顺带拿到 myPerm），再决定是否加入。
 *
 * <p>先详情后加入而不是直接 join：已加入的成员重新进入时 join 会返回 6004/6006 等
 * 「重复加入」类错误；详情里 myPerm 已经存在时就跳过加入，直接拉数据。</p>
 */
async function bootstrap() {
  if (!roomNo.value) {
    router.replace('/home')
    return
  }
  try {
    const res = await getRoom(roomNo.value)
    const detail = res.data?.room || res.data || {}
    room.initRoom({ roomNo: roomNo.value, detail, myPerm: res.data?.myPerm })
    member.setOnlineCount(res.data?.memberCount || 0)
    if (detail.mapView && detail.mapView.center) {
      initialView.value = detail.mapView
    }
  } catch (e) {
    // 6007/6009：尚未加入；弹出加入弹窗（口令由用户输入）
    joinForm.roomNo = roomNo.value
    joinForm.password = ''
    joinVisible.value = true
    return
  }
  await loadRoomData()
  // 已加入的成员直接进入：先对齐服务端 maxSeq 再建连，
  // 否则 ROOM_STATE 会判定 lastSeq(0) 有缺口，把已加载的图形再补拉一遍。
  try {
    const events = await listRoomEvents(roomNo.value, 0, 1)
    const maxSeq = Number(events.data?.maxSeq)
    if (Number.isFinite(maxSeq) && maxSeq > 0) socket.lastSeq.value = maxSeq
  } catch (e) {
    // 补拉接口不可用时按 0 起连：多一次全量应用，但不会漏事件
  }
  connectSocket()
}

/** 加入房间后：写 clientId、建连接 */
async function doJoin() {
  joining.value = true
  try {
    const res = await joinRoom(roomNo.value, {
      password: joinForm.password || undefined,
      clientId: ensureClientId()
    })
    const data = res.data || {}
    room.setPerm(data.perm)
    room.setMaxSeq(data.maxSeq)
    joinVisible.value = false
    await loadRoomData()
    // 已经通过 REST 拉过图形，实时流的起点应直接对齐 join 返回的 maxSeq，
    // 否则 ROOM_STATE 会触发一次从 0 开始的全量补拉（重复应用已加载的图形）
    if (Number(data.maxSeq) > 0) socket.lastSeq.value = Number(data.maxSeq)
    connectSocket(data.wsUrl)
  } catch (e) {
    // 6004 口令错误 / 6006 已满 等由拦截器提示，停留在弹窗
  } finally {
    joining.value = false
  }
}

/** 席位标识：同一标签页刷新后保持不变 */
function ensureClientId() {
  const key = 'emg-client-id'
  try {
    const existing = window.sessionStorage.getItem(key)
    if (existing) return existing
    const created = 'c-' + Math.random().toString(36).slice(2, 10) + Date.now().toString(36)
    window.sessionStorage.setItem(key, created)
    return created
  } catch (e) {
    return 'c-' + Date.now()
  }
}

/**
 * 拉房间数据：成员、在线、图形、留痕。
 *
 * <p>只取数，不建连：连接起点必须等 lastSeq 对齐之后（见 connectSocket 的注释），
 * 否则 ROOM_STATE 会把 lastSeq 判为「有缺口」而全量补拉一遍已加载的图形。</p>
 */
async function loadRoomData() {
  await Promise.all([loadMembers(), loadPlots(), loadTimeline()])
}

async function loadMembers() {
  try {
    const res = await listMember(roomNo.value)
    member.replaceMembers(res.data || [])
  } catch (e) {
    member.members = []
  }
  try {
    const res = await getPresence(roomNo.value)
    member.applyPresence(res.data)
  } catch (e) {
    // 在线状态取不到不影响标绘
  }
}

async function loadPlots() {
  try {
    const res = await listPlot(roomNo.value, { pageSize: 500 })
    const rows = res.data?.rows || []
    plotStore.replaceAll(rows)
    if (res.data?.hasMore) {
      ElMessage.warning('图形较多，仅加载前 500 个；可缩小视图后再加载')
    }
  } catch (e) {
    plotStore.replaceAll([])
  }
}

async function loadTimeline() {
  try {
    const res = await listPlotLog(roomNo.value, {
      pageNum: 1,
      pageSize: 100,
      operatorId: logFilter.operatorId,
      opType: logFilter.opType || undefined
    })
    logs.value = res.data?.rows || []
  } catch (e) {
    logs.value = []
  }
}

// ---------------------------------------------------------------- 实时连接

const dispatcher = createDispatcher({ roomStore: room, plotStore, memberStore: member })

/** join 返回的同源相对 ws 路径（没有时用默认端点拼） */
const socketPath = ref('')

const socket = useCollabSocket({
  roomNo: roomNo.value,
  clientId: ensureClientId(),
  resolveUrl: ({ token, clientId, lastSeq }) => {
    // socketPath 是 ref，必须 .value 取值；直接拿对象会拼出 "[object Object]"
    const raw = socketPath.value || ('/ws/emg/room/' + encodeURIComponent(roomNo.value))
    return buildWsUrl(raw, { token, clientId, lastSeq })
  },
  fetchEvents: async (room, afterSeq, limit) => {
    const res = await listRoomEvents(room, afterSeq, limit)
    return res.data || {}
  },
  dispatch: (envelope) => {
    dispatcher.dispatch(envelope)
    room.advanceSeq(envelope.seq)
    if (envelope.type === 'LOG_APPEND') {
      loadTimeline()
    }
  },
  getToken: () => getToken() || '',
  initialSeq: room.maxSeq
})

/** 建立连接（重复调用安全：useCollabSocket.start 内部去重） */
function connectSocket(wsUrl) {
  if (wsUrl) socketPath.value = wsUrl
  socket.start()
}

// ---------------------------------------------------------------- 绘制

const draw = usePlotDraw({
  onCommit: () => {
    ElMessage.success('已提交')
  }
})

/** 切换工具：丢弃草图时提示，避免用户以为「画到一半消失了」 */
function onChangeTool(tool) {
  if (readOnly.value) {
    ElMessage.warning('当前为只读态')
    return
  }
  const discarded = draw.setTool(tool)
  if (discarded > 0) {
    ElMessage.info('已丢弃未完成的草图（' + discarded + ' 个点）')
  }
}

/** 双击落点结束多点工具 */
function onFinishSketch() {
  const result = draw.finish(draw.tool.value === PLOT_TOOLS.POLY)
  submitGeometry(result)
}

async function submitGeometry(result) {
  if (!result || result.kind !== 'commit') {
    if (result?.kind === 'rejected') ElMessage.warning(result.reason)
    return
  }
  await draw.commit(async (payload) => {
    const res = await addPlot(roomNo.value, payload)
    // 乐观更新：先本地插入，等 PLOT_ADD 广播回来会覆盖为服务端对象
    plotStore.upsert({ ...payload, ...(res.data || {}), visible: true, versionNo: res.data?.versionNo || 1 })
    return res.data
  }, result.geometry)
}

/** 地图点击：落点 → 投影反算 → 交给绘制内核 */
function onMapClick(event) {
  if (readOnly.value) return
  const tool = draw.tool.value
  if (tool === PLOT_TOOLS.NONE || tool === PLOT_TOOLS.SELECT || tool === PLOT_TOOLS.MOVE || tool === PLOT_TOOLS.DELETE || tool === PLOT_TOOLS.ACTION) {
    return
  }
  // 叠加层内的点击由图形自己处理（stop 过），这里只处理空白处落点
  if (event.target && event.target.closest && event.target.closest('.emg-plot-layer')) return
  const rect = mapBoxRef.value?.getBoundingClientRect()
  if (!rect) return
  const coordinate = viewport.unprojectPixel({ x: event.clientX - rect.left, y: event.clientY - rect.top })
  const result = draw.addPoint(coordinate)
  if (result.kind === 'commit') {
    submitGeometry(result)
  }
}

/** 悬停预览：图标工具下显示落点轮廓 */
function onMouseMove(event) {
  if (draw.tool.value !== PLOT_TOOLS.ICON || readOnly.value) {
    hoverPoint.value = null
    return
  }
  const rect = mapBoxRef.value?.getBoundingClientRect()
  if (!rect) return
  hoverPoint.value = { x: event.clientX - rect.left, y: event.clientY - rect.top }
}

// ---------------------------------------------------------------- 图形操作

function onSelect(plotId, additive) {
  plotStore.select(plotId, additive)
}

/** 显隐：房间级共享（E305），失败回滚本地状态 */
async function onToggleVisible(plot, visible) {
  const target = typeof visible === 'boolean' ? visible : plot.visible === false
  const before = plot.visible !== false
  plotStore.setVisible(plot.plotId, target)
  try {
    await setPlotVisible(roomNo.value, plot.plotId, target)
  } catch (e) {
    plotStore.setVisible(plot.plotId, before)
  }
}

async function onToggleLock(plot, locked) {
  try {
    await setPlotLock(roomNo.value, plot.plotId, locked)
    plotStore.setLocked(plot.plotId, locked)
  } catch (e) {
    // 6012（已锁定）/ 6008 由拦截器提示
  }
}

/** 分组显隐只影响本地视图，不发请求 */
function onToggleGroup(key, visible) {
  groupVisible[key] = visible
}

/** 属性保存：构造补丁后带 versionNo 提交（6013 冲突由服务端返回最新内容） */
async function onSaveProperty(patch) {
  const plot = currentPlot.value
  if (!plot) return
  try {
    const res = await updatePlot(roomNo.value, plot.plotId, {
      versionNo: plot.versionNo || 1,
      ...patch
    })
    plotStore.patch(plot.plotId, {
      ...patch,
      versionNo: res.data?.versionNo || (plot.versionNo || 1) + 1
    })
  } catch (e) {
    // 6013 由拦截器提示；服务端最新内容在响应体里，重新拉一次即可
    await loadPlots()
  }
}

async function onZindexChange(plot, zindex) {
  try {
    await setPlotZindex(roomNo.value, [{ plotId: plot.plotId, zindex }])
    plotStore.setZindex([{ plotId: plot.plotId, zindex }])
  } catch (e) {
    // 6018 越界由拦截器提示
  }
}

async function onDeletePlot(plot) {
  try {
    await ElMessageBox.confirm('删除后其他席位同步移除，确认删除该图形？', '删除图形', { type: 'warning' })
    await delPlot(roomNo.value, plot.plotId)
    plotStore.remove(plot.plotId)
  } catch (e) {
    // 取消
  }
}

async function onDeleteSelected() {
  const ids = [...plotStore.selectedIds]
  if (!ids.length) return
  try {
    await ElMessageBox.confirm('将删除选中的 ' + ids.length + ' 个图形，确认？', '批量删除', { type: 'warning' })
    for (const id of ids) {
      await delPlot(roomNo.value, id)
      plotStore.remove(id)
    }
  } catch (e) {
    // 取消
  }
}

/** 卡片：E310 取数据后由 EmgCardViewer 渲染 */
async function onOpenCard(plot) {
  try {
    const res = await getPlotCard(roomNo.value, plot.plotId)
    card.value = res.data || null
    cardVisible.value = true
  } catch (e) {
    // 6114 卡片不存在由拦截器提示
  }
}

// ---------------------------------------------------------------- 动作绑定

async function onOpenAction(plot) {
  bindingTarget.value = plot
  bindForm.actionId = null
  bindForm.loop = 1
  bindForm.duration = 2000
  actionVisible.value = true
  try {
    const res = await listAction({ pageNum: 1, pageSize: 200, status: '0' })
    actionOptions.value = res.data?.rows || []
  } catch (e) {
    actionOptions.value = []
  }
}

async function submitBindAction() {
  if (!bindForm.actionId) {
    ElMessage.warning('请选择动作')
    return
  }
  if (bindForm.loop === 0) {
    ElMessage.warning('0 表示无限循环，仅大屏模式允许')
    return
  }
  saving.value = true
  try {
    // 字段名按 EmgActionBindDto：durationMs / loopCount（params 里放业务参数，不放时长）
    const res = await bindPlotAction(roomNo.value, bindingTarget.value.plotId, {
      actionId: bindForm.actionId,
      durationMs: bindForm.duration,
      loopCount: bindForm.loop
    })
    // EmgActionBindVo.bindings 是完整列表；旧实现若只回单条，也拼成数组兜底
    const data = res.data || {}
    const bindings = data.bindings || [data]
    plotStore.setActions(bindingTarget.value.plotId, bindings)
    ElMessage.success('已绑定')
    actionVisible.value = false
  } catch (e) {
    // 6019 重复绑定 / 6012 已锁定 由拦截器提示
  } finally {
    saving.value = false
  }
}

async function onUnbindAction(plot, binding) {
  try {
    await unbindPlotAction(roomNo.value, plot.plotId, binding.bindId)
    const list = (plotStore.actions[plot.plotId] || []).filter((item) => item.bindId !== binding.bindId)
    plotStore.setActions(plot.plotId, list)
    ElMessage.success('已解绑')
  } catch (e) {
    // 拦截器提示
  }
}

function typeLabel(type) {
  return { BLINK: '闪烁', SCALE: '放大', ROTATE: '旋转', PATH: '路径移动' }[type] || type || ''
}

// ---------------------------------------------------------------- 回放与留痕

const replay = useReplay({
  dispatch: (envelope) => {
    // 回放与实时共用同一套状态迁移（§8.3），因此直接复用 dispatcher
    dispatcher.dispatch(envelope)
  }
})

/** 回放开始：先取 E804 数据，再从首帧重放 */
async function onReplayPlay() {
  if (!replay.queue.value.length) {
    try {
      const res = await replayLog(roomNo.value, { afterSeq: 0, maxSeq: room.maxSeq || undefined, pageSize: 500 })
      replay.load(res.data?.events || [])
    } catch (e) {
      ElMessage.warning('回放数据加载失败')
      return
    }
  }
  replay.play()
}

/** 定位：点开一条留痕后把地图移到对应图形 */
async function onLocate(item) {
  if (!item?.plotId) return
  const plot = plotStore.map[item.plotId]
  if (!plot) {
    ElMessage.info('该图形已删除，仅可查看留痕快照')
    return
  }
  plotStore.select(item.plotId)
  const points = coordinatesOf(plot.geom)
  await viewport.fitBounds(points)
}

/** 巡览：顺序定位（单次不超过 50 条，§5.4 F7-10） */
async function onTour() {
  const list = plotStore.selected.filter((plot) => plot.geom)
  const limited = list.slice(0, 50)
  for (const plot of limited) {
    plotStore.select(plot.plotId)
    await viewport.fitBounds(coordinatesOf(plot.geom))
    await new Promise((resolve) => setTimeout(resolve, 1200))
  }
  if (list.length > 50) ElMessage.info('单次巡览最多 50 条，已截断')
}

function onFilterChange(next) {
  logFilter.operatorId = next.operatorId
  logFilter.opType = next.opType
  loadTimeline()
}

// ---------------------------------------------------------------- 地图与生命周期

async function onMapReady(instance) {
  mapReady.value = true
  mapError.value = ''
  await viewport.attach(instance)
  viewport.bindElement(mapBoxRef.value)
}

function onMapError(err) {
  mapError.value = '地图连接失败：' + ((err && err.message) || '未知原因')
}

/** 退出：断开连接、清状态、回首页 */
async function exitRoom() {
  socket.close('主动退出')
  replay.pause()
  plotStore.reset()
  member.reset()
  room.reset()
  router.push('/home')
}

onMounted(async () => {
  selfUserId.value = await resolveSelfUserId()
  await bootstrap()
})

onBeforeUnmount(() => {
  // 组合式函数不注册生命周期钩子（理由见 useCollabSocket 注释），由页面负责释放
  socket.dispose()
  replay.pause()
})

/**
 * 取当前用户 id：用于「不画自己的游标」。
 *
 * <p>用门户的 user store：/getInfo 已经在路由守卫里拉过，不必再发请求；
 * 取不到时返回 null，后果只是自己的游标也会被画出来，不影响协同。</p>
 */
async function resolveSelfUserId() {
  try {
    const userStore = useUserStore()
    return userStore.id ? Number(userStore.id) : null
  } catch (e) {
    return null
  }
}
</script>

<style lang="scss" scoped>
.emg-workbench {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  background: #0b1a2b;
  color: #e8f0fa;

  &__closed {
    padding: 6px 12px;
  }

  &__body {
    flex: 1;
    display: flex;
    min-height: 0;
  }

  &__left,
  &__right {
    position: relative;
    width: 268px;
    flex: 0 0 auto;
    background: #122a44;
    color: #dbe7f4;
    border-right: 1px solid rgba(255, 255, 255, 0.08);
    display: flex;
    min-height: 0;
    transition: width 0.18s ease;

    &.is-collapsed {
      width: 26px;
    }
  }

  &__right {
    border-right: 0;
    border-left: 1px solid rgba(255, 255, 255, 0.08);
  }

  &__left-inner,
  &__right-inner {
    flex: 1;
    min-width: 0;
    display: flex;
    flex-direction: column;
    min-height: 0;
  }

  &__divider {
    margin: 4px 0;
    border-color: rgba(255, 255, 255, 0.08);
  }

  &__collapse {
    position: absolute;
    top: 50%;
    right: -11px;
    width: 22px;
    height: 44px;
    border: 1px solid rgba(255, 255, 255, 0.16);
    background: #17395c;
    color: #dbe7f4;
    border-radius: 4px;
    cursor: pointer;
    z-index: 5;
    transform: translateY(-50%);

    &.is-right {
      right: auto;
      left: -11px;
    }
  }

  &__map {
    position: relative;
    flex: 1;
    min-width: 0;
    background: #eef2f6;
  }

  &__overlay {
    position: absolute;
    inset: 0;
    overflow: hidden;
    /* 默认不吃事件，避免挡住 iframe 的平移缩放 */
    pointer-events: none;

    /* 绘制态才接管指针：否则 iframe 里的地图会把点击全吃掉，宿主永远收不到落点 */
    &.is-drawing {
      pointer-events: auto;
      cursor: crosshair;
    }
  }

  &__overlay-hint {
    position: absolute;
    top: 12px;
    left: 50%;
    transform: translateX(-50%);
    padding: 6px 12px;
    border-radius: 4px;
    background: rgba(230, 162, 60, 0.9);
    color: #fff;
    font-size: 12px;
  }

  &__toolbar {
    position: absolute;
    left: 50%;
    bottom: 16px;
    transform: translateX(-50%);
    z-index: 6;
    max-width: calc(100% - 24px);
  }

  &__map-error {
    position: absolute;
    top: 12px;
    right: 12px;
    padding: 8px 12px;
    border-radius: 4px;
    background: rgba(245, 108, 108, 0.92);
    color: #fff;
    font-size: 12px;
    display: flex;
    align-items: center;
    gap: 6px;
  }
}
</style>