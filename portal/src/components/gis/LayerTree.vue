<template>
  <!--
    门户图层树（只读）。交互逻辑在 composables/useLayerSelection.js：
    勾选 = 取服务地址 → addData 上图并记住地图内部 id；双击定位到范围。
  -->
  <div class="layer-tree">
    <div class="layer-tree__head portal-panel-head">
      <span class="layer-tree__title portal-panel-title">图层</span>
      <el-button link size="small" :loading="loading" @click="load">刷新</el-button>
    </div>

    <el-tree
      :data="treeData"
      node-key="nodeKey"
      :props="{ label: 'label', children: 'children' }"
      :default-expand-all="true"
      :expand-on-click-node="false"
      v-loading="loading"
      @node-dblclick="onDoubleClick"
    >
      <template #default="{ data }">
        <div class="layer-tree__node">
          <el-checkbox
            v-if="data.nodeType === 'layer'"
            v-model="data.visible"
            size="small"
            :disabled="isBusy(data.layerId)"
            @change="(v) => onVisibility(data, v)"
          >
            <span class="layer-tree__label" :title="data.label">{{ data.label }}</span>
          </el-checkbox>
          <span v-else class="layer-tree__label">{{ data.label }}</span>
          <el-icon v-if="data.nodeType === 'layer' && isBusy(data.layerId)" class="is-loading layer-tree__spin">
            <loading />
          </el-icon>
        </div>
      </template>
    </el-tree>

    <el-empty v-if="!loading && !treeData.length" description="暂无可见图层" :image-size="60" />
    <div class="layer-tree__tip">勾选图层上图，双击定位到图层范围</div>
  </div>
</template>

<script setup name="PortalLayerTree">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Loading } from '@element-plus/icons-vue'
import { listCatalogTree, listLayer } from '@/api/gis/layer'
import { buildLayerTree } from '@/utils/layerCatalog'
import { useLayerSelection } from '@/composables/useLayerSelection'

const props = defineProps({
  /** MapFrame 暴露的 embed 客户端 */
  embedClient: { type: Object, default: null }
})

const loading = ref(false)
const treeData = ref([])
const layerSelection = useLayerSelection({
  getClient: () => props.embedClient,
  getOrigin: () => window.location.origin
})
const { isBusy } = layerSelection

/** 加载目录树 + 图层 */
async function load() {
  loading.value = true
  try {
    const [catRes, layerRes] = await Promise.all([listCatalogTree(), listLayer({})])
    treeData.value = buildLayerTree(catRes.data || catRes || [], layerRes.data || layerRes || [])
    syncVisibility()
  } catch (e) {
    ElMessage.error('图层加载失败：' + (e?.response?.data?.msg || e?.message || ''))
    treeData.value = []
  } finally {
    loading.value = false
  }
}

/** 已加载的图层在树上保持勾选（刷新/切页签后不丢状态） */
function syncVisibility() {
  const walk = (nodes) => {
    for (const node of nodes) {
      if (node.nodeType === 'layer') {
        node.visible = layerSelection.isOnMap(node.layerId)
      }
      if (node.children && node.children.length) walk(node.children)
    }
  }
  walk(treeData.value)
}

/**
 * 显隐切换（失败提示与回滚在 composable 内完成）。
 *
 * @param {object} node 图层节点
 * @param {boolean} visible 目标可见性
 */
function onVisibility(node, visible) {
  return layerSelection.toggleVisibility(node, visible)
}

/**
 * 双击定位。
 *
 * @param {object} node 树节点
 */
async function onDoubleClick(node) {
  if (!node || node.nodeType !== 'layer') return
  const result = await layerSelection.locate(node)
  if (!result.ok) {
    ElMessage.warning(result.reason || '定位失败')
  }
}

onMounted(load)
onBeforeUnmount(() => layerSelection.reset())
</script>

<style lang="scss" scoped>
.layer-tree {
  display: flex;
  flex-direction: column;
  height: 100%;

  &__node {
    display: flex;
    align-items: center;
    gap: 6px;
    width: 100%;
    padding-right: 8px;
    overflow: hidden;
  }

  &__label {
    font-size: 13px;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  &__spin {
    color: var(--portal-primary);
    font-size: 13px;
  }

  &__tip {
    margin-top: 10px;
    padding-top: 8px;
    border-top: 1px dashed #eef1f6;
    font-size: 11px;
    line-height: 1.6;
    color: #9aa7b8;
  }
}
</style>