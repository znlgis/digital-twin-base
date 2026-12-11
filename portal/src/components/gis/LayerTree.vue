<template>
  <!--
    二三维一体化图层树（门户）。GeoLibre 自带面板被 ?layerPanel=false 隐藏，显隐/顺序由这棵树驱动：
    勾选 = 上图（唯一开关）；目录三态勾选影响整棵子树；全选/反选/清空；同目录内可拖拽排序。
  -->
  <div class="layer-tree">
    <div class="layer-tree__head">
      <span class="layer-tree__title">图层</span>
      <el-button link size="small" :loading="loadingTree" @click="$emit('refresh')">刷新</el-button>
    </div>

    <div class="layer-tree__batch">
      <el-button size="small" :disabled="!checkedIds.length" @click="onBatch(true)">显示所选</el-button>
      <el-button size="small" :disabled="!checkedIds.length" @click="onBatch(false)">隐藏所选</el-button>
      <el-button size="small" :disabled="!checkedIds.length" @click="onLocate">定位所选</el-button>
      <!-- 计数区分「可选」与「不可用」：不可用图层本就不能勾，否则用户会以为全选坏了 -->
      <span class="layer-tree__count">
        {{ checkedIds.length }} / {{ selectableCount }} 已选
        <el-tooltip v-if="blockedCount" :content="blockedText" placement="top">
          <span class="layer-tree__blocked">（{{ blockedCount }} 个不可用）</span>
        </el-tooltip>
      </span>
    </div>

    <div class="layer-tree__quick">
      <el-button link size="small" :disabled="!selectableCount" @click="onSelectAll">全选</el-button>
      <el-button link size="small" :disabled="!selectableCount" @click="onInvert">反选</el-button>
      <el-button link size="small" :disabled="!checkedIds.length" @click="onClear">清空</el-button>
    </div>

    <el-tree
      ref="treeRef"
      class="layer-tree__body"
      :data="treeData"
      node-key="id"
      :props="treeProps"
      draggable
      :allow-drop="allowDrop"
      :expand-on-click-node="false"
      default-expand-all
      @node-drop="onNodeDrop"
      @node-dblclick="onDblClick"
    >
      <template #default="{ data }">
        <span class="layer-tree__node" :class="{ 'is-disabled-node': data.isBasemap }">
          <!-- 勾选由门户自管：el-tree 内置 show-checkbox 在「父禁用 + 子可选」下会重复触发 check -->
          <el-checkbox
            v-if="!data.isBasemap && data.leaf"
            :model-value="selectedIds.includes(data.id)"
            :disabled="isSelectBlocked(data)"
            @click.stop
            @change="(val) => onSelectChange(data.id, val)"
          />
          <!-- 目录节点三态：indeterminate 表示「部分已显示」，避免误以为整组已开 -->
          <el-checkbox
            v-else-if="!data.isBasemap"
            :model-value="treeCheckState(data, selectedIds, isSelectBlocked) === 'checked'"
            :indeterminate="treeCheckState(data, selectedIds, isSelectBlocked) === 'indeterminate'"
            @click.stop
            @change="(val) => onGroupSelect(data, val)"
          />
          <span v-else class="layer-tree__basemap-mark">●</span>
          <span class="layer-tree__node-name">{{ data.label }}</span>
          <!-- 维度用徽标表达（分组由目录决定），不影响识别哪些图层要三维引擎 -->
          <el-tag v-if="data.dimension === '3d'" size="small" type="warning">3D</el-tag>
          <el-tag v-else-if="data.layerType" size="small" type="info">{{ data.layerType }}</el-tag>
          <el-tooltip v-if="data.error" :content="data.error" placement="right">
            <el-icon class="layer-tree__warn"><warning-filled /></el-icon>
          </el-tooltip>
          <el-icon v-if="data.loading" class="is-loading layer-tree__spin"><loading /></el-icon>
        </span>
      </template>
    </el-tree>

    <div v-if="!layerCount" class="layer-tree__empty">暂无可用的二三维图层</div>
  </div>
</template>

<script setup name="PortalLayerTree">
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Loading, WarningFilled } from '@element-plus/icons-vue'
import { buildCatalogTree, collectLeafIds, treeCheckState } from '@/composables/useCatalogTree'
import { useLayerSelection } from '@/composables/useLayerSelection'

const props = defineProps({
  /** 图层数组（useLayerStack.layers） */
  layers: { type: Array, default: () => [] },
  /** 树加载中 */
  loadingTree: { type: Boolean, default: false },
  /** 底图名称 */
  basemapLabel: { type: String, default: '底图' },
  /** 目录树（管理端维护）；为空时全部图层归入「未分类」 */
  catalogs: { type: Array, default: () => [] }
})

const emit = defineEmits(['toggle', 'batch', 'reorder', 'locate', 'refresh'])

const treeRef = ref(null)
const treeProps = { label: 'label', children: 'children' }

/** 选择状态机（抽到 composable：可单测，也不撑爆组件行数预算） */
const selection = useLayerSelection(() => props.layers)
const selectedIds = selection.selectedIds
const selectableIds = selection.selectableIds
const isSelectBlocked = selection.isBlocked
const checkedIds = selectedIds
const selectableCount = selection.selectableCount
const blockedCount = selection.blockedCount
const blockedText = selection.blockedText

/** 树数据：底图 + 管理端目录分组（见 buildCatalogTree 的规则与单测） */
const treeData = computed(() => buildCatalogTree(props.layers, props.catalogs, props.basemapLabel))
const layerCount = computed(() => props.layers.length)

/** 图层 id → 所属目录 id（拖拽限制用） */
const catalogOfLayer = computed(() => {
  const map = {}
  for (const l of props.layers) map[l.id] = l.catalogId ?? 0
  return map
})

/** 单个图层勾选：勾选 = 上图，取消 = 隐藏 */
function onSelectChange(id, visible) {
  selection.setOne(id, visible)
  emit('toggle', id, visible)
}

/** 目录勾选：整棵子树一起显示/隐藏，走批量通道 */
function onGroupSelect(data, visible) {
  const ids = collectLeafIds(data, isSelectBlocked)
  if (!ids.length) return
  selection.setMany(ids, visible)
  emit('batch', ids, visible)
}

/** 全选：只对本次新增的图层上图 */
function onSelectAll() {
  const added = selection.selectAll()
  if (added.length) emit('batch', added, true)
}

/** 反选：已显示的隐藏，未显示的显示 */
function onInvert() {
  const { show, hide } = selection.invert()
  if (hide.length) emit('batch', hide, false)
  if (show.length) emit('batch', show, true)
}

/** 清空：隐藏全部已选 */
function onClear() {
  const hide = selection.clear()
  if (hide.length) emit('batch', hide, false)
}

/** 批量显示/隐藏所选 */
function onBatch(visible) {
  if (!selectedIds.value.length) return
  emit('batch', selectedIds.value.slice(), visible)
}

/** 定位所选 */
function onLocate() {
  if (!selectedIds.value.length) return
  emit('locate', selectedIds.value.slice())
}

/** 双击节点定位单个图层 */
function onDblClick(data) {
  if (data && data.leaf && !data.isBasemap) emit('locate', [data.id])
}

/** 拖拽限制：只允许同一目录内的图层之间排序 */
function allowDrop(draggingNode, dropNode, type) {
  if (!draggingNode || !dropNode) return false
  const a = draggingNode.data
  const b = dropNode.data
  if (a.isBasemap || b.isBasemap || !a.leaf || !b.leaf) return false
  if ((catalogOfLayer.value[a.id] ?? 0) !== (catalogOfLayer.value[b.id] ?? 0)) {
    ElMessage.warning('不能跨目录拖拽：归类请到管理端调整')
    return false
  }
  return type === 'before' || type === 'after'
}

/** 拖拽完成：把树内顺序换算成数组索引交给父组件重建 */
function onNodeDrop(draggingNode, dropNode, dropType) {
  const catalogId = catalogOfLayer.value[draggingNode.data.id] ?? 0
  const all = props.layers
  const groupLayers = all.filter((l) => (catalogOfLayer.value[l.id] ?? 0) === catalogId)
  const fromInGroup = groupLayers.findIndex((l) => l.id === draggingNode.data.id)
  let toInGroup = groupLayers.findIndex((l) => l.id === dropNode.data.id)
  if (fromInGroup < 0 || toInGroup < 0) return
  if (dropType === 'after') toInGroup += 1
  const from = all.findIndex((l) => l.id === draggingNode.data.id)
  const targetLayer = groupLayers[Math.min(toInGroup, groupLayers.length - 1)]
  let to = all.findIndex((l) => l.id === targetLayer.id)
  if (dropType === 'after') to += 1
  if (from < to) to -= 1
  emit('reorder', from, to)
}

/** 供父组件同步勾选状态 */
function setChecked(ids) {
  selection.sync(ids)
}

defineExpose({ setChecked })
</script>

<style lang="scss" scoped>
.layer-tree {
  display: flex;
  flex-direction: column;
  height: 100%;
  background: #fff;
  border-right: 1px solid var(--portal-border);
}

.layer-tree__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 10px 12px 6px;
}

.layer-tree__title {
  font-size: 14px;
  font-weight: 600;
  color: var(--portal-text);
}

.layer-tree__batch {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  padding: 0 12px 8px;
}

.layer-tree__count {
  margin-left: auto;
  font-size: 12px;
  color: var(--portal-text-secondary);
}

.layer-tree__quick {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 0 12px 8px;
}

.layer-tree__blocked {
  color: #e6a23c;
  cursor: help;
}

.layer-tree__body {
  flex: 1;
  min-height: 0;
  overflow: auto;
  padding: 0 6px 12px;
  background: transparent;
}

.layer-tree__node {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
  font-size: 13px;
}

.layer-tree__node-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.is-disabled-node .layer-tree__node-name {
  color: var(--portal-text-secondary);
}

.layer-tree__warn {
  color: #e6a23c;
}

.layer-tree__spin {
  color: var(--portal-primary);
}

.layer-tree__empty {
  padding: 16px 12px;
  font-size: 12px;
  color: var(--portal-text-secondary);
}
</style>
