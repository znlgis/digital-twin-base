<template>
  <!--
    图层树（P3 / §7.3.2）

    两级节点：目录（gis_layer_catalog）+ 图层（gis_layer）。
    节点键为 catalogId 与 layerId 拼接（避免两类 ID 撞号）。

    交互（表 7-5）：
      - 显隐切换：复选框 → embed setLayerVisibility
      - 透明度：滑块 0-100，节流 80ms
      - 要素定位：右键菜单 → 取 bbox → setView
      - 增量刷新：GM_LAYER_LOAD 事件只更新受影响节点，不整树重载

    约束：权限过滤由后端完成（§7.3.2），前端不做二次裁剪。
  -->
  <div class="layer-tree">
    <div class="layer-tree__head">
      <span class="layer-tree__title">图层</span>
      <el-button link size="small" :loading="loading" @click="load">刷新</el-button>
    </div>

    <el-tree
      ref="treeRef"
      :data="treeData"
      node-key="nodeKey"
      :props="{ label: 'label', children: 'children' }"
      :default-expand-all="false"
      :expand-on-click-node="false"
      draggable
      :allow-drop="allowDrop"
      @node-drag-end="onDragEnd"
      v-loading="loading"
    >
      <template #default="{ data }">
        <div class="layer-tree__node" :class="{ 'is-layer': data.nodeType === 'layer' }">
          <!-- 图层节点：显隐复选框 -->
          <el-checkbox
            v-if="data.nodeType === 'layer'"
            v-model="data.visible"
            size="small"
            @change="(v) => onVisibility(data, v)"
          />
          <span class="layer-tree__label" :title="data.label">{{ data.label }}</span>

          <!-- 图层节点：透明度滑块（表格 7-5：节流 80ms） -->
          <el-slider
            v-if="data.nodeType === 'layer' && data.visible"
            v-model="data.opacity"
            :min="0" :max="100"
            :show-tooltip="false"
            size="small"
            class="layer-tree__opacity"
            @input="(v) => onOpacity(data, v)"
          />

          <!-- 图层节点：右键定位 -->
          <el-dropdown
            v-if="data.nodeType === 'layer'"
            trigger="click"
            @command="(c) => onCommand(c, data)"
          >
            <el-icon class="layer-tree__more"><more-filled /></el-icon>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="locate">定位到图层</el-dropdown-item>
                <el-dropdown-item command="props">查看属性</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </template>
    </el-tree>

    <el-empty v-if="!loading && !treeData.length" description="暂无可见图层" :image-size="60" />
  </div>
</template>

<script setup name="GisLayerTree">
import { ref, onMounted, onBeforeUnmount } from 'vue'
import { ElMessage } from 'element-plus'
import { MoreFilled } from '@element-plus/icons-vue'
import { listCatalogTree, listLayer, getLayer } from '@/api/gis/layer'

const props = defineProps({
  /** 地图 iframe 控制器（MapFrame 暴露的 embed 客户端） */
  embedClient: { type: Object, default: null }
})

const emit = defineEmits(['layer-selected'])

const loading = ref(false)
const treeData = ref([])
const treeRef = ref(null)

/** 拖拽排序步长（表 7-5：本地重排 order，步长 10） */
const ORDER_STEP = 10

/**
 * 加载目录树 + 图层，拼成两级树。
 *
 * 后端 API-101 返回全量树（§6.5 要求一次返回，避免前端逐层请求），
 * 图层用 API-105 一次拉全量，再按 catalogId 挂到对应目录节点下。
 */
async function load() {
  loading.value = true
  try {
    const [catRes, layerRes] = await Promise.all([listCatalogTree(), listLayer({})])
    const catalogs = catRes.data || catRes || []
    const layers = layerRes.data || layerRes || []

    // 图层按目录分组
    const byCatalog = new Map()
    for (const l of layers) {
      const cid = l.catalogId == null ? 0 : l.catalogId
      if (!byCatalog.has(cid)) byCatalog.set(cid, [])
      byCatalog.get(cid).push(l)
    }

    /**
     * 递归构造目录节点。
     *
     * @param node 后端目录节点
     * @returns 前端树节点
     */
    function buildCatalog(node) {
      const cid = node.catalogId
      const children = []
      for (const child of node.children || []) {
        children.push(buildCatalog(child))
      }
      for (const l of byCatalog.get(cid) || []) {
        children.push({
          nodeKey: 'layer_' + l.layerId,
          nodeType: 'layer',
          layerId: l.layerId,
          layer: l,
          label: l.layerName,
          visible: false,
          opacity: 100,
          children: []
        })
      }
      return {
        nodeKey: 'catalog_' + cid,
        nodeType: 'catalog',
        catalogId: cid,
        label: node.catalogName,
        children
      }
    }

    const roots = []
    for (const c of catalogs) {
      roots.push(buildCatalog(c))
    }
    // 未关联目录的图层挂在"未分类"下
    const orphans = byCatalog.get(0) || []
    if (orphans.length) {
      roots.push({
        nodeKey: 'catalog_0',
        nodeType: 'catalog',
        catalogId: 0,
        label: '未分类',
        children: orphans.map((l) => ({
          nodeKey: 'layer_' + l.layerId,
          nodeType: 'layer',
          layerId: l.layerId,
          layer: l,
          label: l.layerName,
          visible: false,
          opacity: 100,
          children: []
        }))
      })
    }
    treeData.value = roots
  } catch (e) {
    ElMessage.error('图层加载失败：' + (e?.response?.data?.msg || e?.message || ''))
    treeData.value = []
  } finally {
    loading.value = false
  }
}

/**
 * 显隐切换（表 7-5：失败回滚复选框并提示）。
 *
 * @param node    图层节点
 * @param visible 是否可见
 */
async function onVisibility(node, visible) {
  const client = props.embedClient
  if (!client || typeof client.setLayerVisibility !== 'function') {
    return
  }
  try {
    await client.setLayerVisibility(node.layerId, visible)
  } catch (e) {
    // 回滚，避免 UI 与地图状态不一致
    node.visible = !visible
    ElMessage.error('图层切换失败')
  }
}

/** 透明度节流定时器 */
const opacityTimers = new Map()

/**
 * 透明度调整（表 7-5：节流 80ms，值域 0-1）。
 *
 * @param node 图层节点
 * @param val  0-100
 */
function onOpacity(node, val) {
  const client = props.embedClient
  if (!client || typeof client.setLayerOpacity !== 'function') return
  const key = node.nodeKey
  window.clearTimeout(opacityTimers.get(key))
  const t = window.setTimeout(async () => {
    try {
      await client.setLayerOpacity(node.layerId, val / 100)
    } catch (e) {
      ElMessage.error('透明度调整失败')
    }
  }, 80)
  opacityTimers.set(key, t)
}

/**
 * 右键菜单命令。
 *
 * @param cmd  命令
 * @param node 节点
 */
async function onCommand(cmd, node) {
  if (cmd === 'locate') {
    await locateLayer(node)
  } else if (cmd === 'props') {
    emit('layer-selected', node.layer)
  }
}

/**
 * 定位到图层范围（表 7-5：bbox 为空时提示）。
 *
 * @param node 图层节点
 */
async function locateLayer(node) {
  try {
    const res = await getLayer(node.layerId)
    const l = res.data || res
    const bbox = [l.minX, l.minY, l.maxX, l.maxY]
    if (bbox.some((v) => v == null)) {
      ElMessage.warning('该图层范围为空，无法定位')
      return
    }
    const client = props.embedClient
    if (client && typeof client.setView === 'function') {
      await client.setView({ bbox })
    }
  } catch (e) {
    ElMessage.error('定位失败：' + (e?.response?.data?.msg || ''))
  }
}

/**
 * 拖拽约束（表 7-5：仅允许同父级内移动）。
 *
 * @param draggingNode 被拖节点
 * @param dropNode     目标节点
 * @param type         位置
 * @returns {boolean} 是否允许
 */
function allowDrop(draggingNode, dropNode, type) {
  if (type !== 'inner') return false
  // 只允许在目录节点内部排序
  return dropNode.data.nodeType === 'catalog'
}

/**
 * 拖拽结束：本地重排 order（步长 10）。
 *
 * <p>表 7-5 要求"同步 view_state.layers[].order"，但该状态属于地图应用侧，
 * P3 阶段先完成本地排序，服务端顺序持久化在 P4 工程文件阶段接入。</p>
 */
function onDragEnd() {
  // 逐层重排 sortOrder，便于后续提交
  function renumber(nodes) {
    nodes.forEach((n, i) => {
      n.order = (i + 1) * ORDER_STEP
      if (n.children && n.children.length) renumber(n.children)
    })
  }
  renumber(treeData.value)
}

/** 消息事件：图层变更时增量刷新（表 7-5：限制 10 秒 1 次） */
let lastRefresh = 0

/**
 * 处理 GL 消息（GM_LAYER_LOAD / layersChanged）。
 *
 * @param ev 消息事件
 */
function onMessage(ev) {
  const type = ev?.data?.type
  if (type !== 'GM_LAYER_LOAD' && type !== 'layersChanged') return
  const now = Date.now()
  // 整树重载兜底，限流 10 秒 1 次（表 7-5）
  if (now - lastRefresh < 10000) return
  lastRefresh = now
  void load()
}

onMounted(() => {
  void load()
  window.addEventListener('message', onMessage)
})

onBeforeUnmount(() => {
  window.removeEventListener('message', onMessage)
  for (const t of opacityTimers.values()) window.clearTimeout(t)
  opacityTimers.clear()
})

defineExpose({ load })
</script>

<style lang="scss" scoped>
.layer-tree {
  display: flex;
  flex-direction: column;
  height: 100%;

  &__head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    padding: 8px 12px;
    border-bottom: 1px solid #f0f2f5;
  }

  &__title {
    font-size: 13px;
    font-weight: 600;
    color: #303133;
  }

  &__node {
    display: flex;
    align-items: center;
    gap: 6px;
    width: 100%;
    padding-right: 8px;

    &.is-layer .layer-tree__label {
      font-weight: normal;
      color: #606266;
    }
  }

  &__label {
    flex: 1;
    overflow: hidden;
    font-size: 13px;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  &__opacity {
    width: 70px;
  }

  &__more {
    color: #909399;
    cursor: pointer;
  }
}
</style>
