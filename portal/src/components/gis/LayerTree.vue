<template>
  <!--
    二三维一体化图层树（门户）。

    与 GeoLibre 自带图层面板的分工：面板被 `?layerPanel=false` 隐藏，图层显隐/顺序
    全部由这棵树驱动（方案 §2.4）。树内节点的勾选是唯一显隐开关：
      - 「底图」节点常勾选、不可取消（底图由 GeoLibre 自身 basemap 承载）；
      - 其余节点默认不勾选，勾选才上图显示；
      - 支持 Ctrl/Shift 多选后批量显示、隐藏、定位；
      - 同组内可拖拽排序，跨组拖拽被拒绝并提示。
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
      <span class="layer-tree__count">{{ checkedIds.length }} / {{ layerCount }} 已选</span>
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
          <!--
            勾选框由门户自己维护（不用 el-tree 的 show-checkbox）：
            el-tree 内置勾选在「父节点被禁用 + 子节点可选」的组合下会重复触发 check 事件，
            实测一次点击发出两次事件、树状态与我们的列表不一致。这里用自管 Set 更可控。
          -->
          <el-checkbox
            v-if="!data.isBasemap && data.leaf"
            :model-value="selectedIds.includes(data.id)"
            :disabled="!!data.error && !data.loaded"
            @click.stop
            @change="(val) => onSelectChange(data.id, val)"
          />
          <span v-else-if="data.isBasemap" class="layer-tree__basemap-mark">●</span>
          <span class="layer-tree__node-name">{{ data.label }}</span>
          <!--
            维度用徽标表达（分组已由目录决定）：三维标「3D」，二维标图层类型。
            这样管理端可以随意组织目录，而不影响用户识别哪些图层需要三维引擎。
          -->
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
import { buildCatalogTree } from '@/composables/useCatalogTree'

const props = defineProps({
  /** 图层数组（useLayerStack.layers） */
  layers: { type: Array, default: () => [] },
  /** 树加载中 */
  loadingTree: { type: Boolean, default: false },
  /** 底图名称 */
  basemapLabel: { type: String, default: '底图' },
  /**
   * 目录树（管理端维护，后端 gis_layer_catalog）。
   *
   * <p>门户树的分组与分组顺序完全来自它；为空时全部图层归入「未分类」，
   * 保证管理端还没建目录时门户仍可用。</p>
   */
  catalogs: { type: Array, default: () => [] }
})

const emit = defineEmits(['toggle', 'batch', 'reorder', 'locate', 'refresh'])

const treeRef = ref(null)
const treeProps = { label: 'label', children: 'children' }
/** 当前勾选的业务图层 id（不含底图），门户自管，与地图显隐一一对应 */
const selectedIds = ref([])
const checkedIds = computed(() => selectedIds.value)

/**
 * 树数据：底图（固定勾选、禁用）+ 管理端配置的目录分组。
 *
 * <p>分组不再由前端写死「二维/三维」：目录结构与顺序来自管理端维护的
 * gis_layer_catalog（props.catalogs），图层按 catalogId 归入对应目录，
 * 组内顺序按管理端排序（图层数组本身就是后端按 sort_order 返回的）。
 * 维度改用 2D/3D 徽标表达，而不是靠分组区分。</p>
 *
 * <p>没有对应目录的图层归入「未分类」，避免管理端漏配目录时图层在门户消失。</p>
 */
const treeData = computed(() =>
  buildCatalogTree(props.layers, props.catalogs, props.basemapLabel)
)

/** 图层 id → 所属目录 id（拖拽限制用） */
const catalogOfLayer = computed(() => {
  const map = {}
  for (const l of props.layers) map[l.id] = l.catalogId ?? 0
  return map
})

const layerCount = computed(() => props.layers.length)

/**
 * 单个图层勾选变化：勾选 = 上图显示，取消 = 隐藏。
 *
 * @param {string} id 图层 id
 * @param {boolean} visible 新的选中状态
 */
function onSelectChange(id, visible) {
  if (visible) {
    if (!selectedIds.value.includes(id)) {
      selectedIds.value = [...selectedIds.value, id]
    }
  } else {
    selectedIds.value = selectedIds.value.filter((x) => x !== id)
  }
  emit('toggle', id, visible)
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

/**
 * 拖拽落点限制：只允许同组内移动，且不能拖到底图节点上。
 *
 * @param {object} draggingNode 被拖节点
 * @param {object} dropNode 目标节点
 * @param {string} type before/after/inner
 * @returns {boolean} 是否允许
 */
function allowDrop(draggingNode, dropNode, type) {
  if (!draggingNode || !dropNode) return false
  const a = draggingNode.data
  const b = dropNode.data
  if (a.isBasemap || b.isBasemap) return false
  // 只允许同一目录内排序：跨目录拖拽等于改归类，属管理动作，门户不写库
  if (!a.leaf || !b.leaf) return false
  if ((catalogOfLayer.value[a.id] ?? 0) !== (catalogOfLayer.value[b.id] ?? 0)) {
    ElMessage.warning('不能跨目录拖拽：归类请到管理端调整')
    return false
  }
  return type === 'before' || type === 'after'
}

/**
 * 拖拽完成：把树内顺序换算成数组索引后交给父组件重建。
 *
 * @param {object} draggingNode 被拖节点
 * @param {object} dropNode 目标节点
 * @param {string} dropType before/after
 */
function onNodeDrop(draggingNode, dropNode, dropType) {
  // 目录内排序（重新上图顺序）：与分组无关，按同目录过滤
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

/** 供父组件同步勾选状态（如批量隐藏后） */
function setChecked(ids) {
  selectedIds.value = ids.slice()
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