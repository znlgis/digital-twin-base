<template>
  <!--
    图层管理（§7.3.1 路由与菜单）

    职责：目录树 + 图层列表 + 目录/图层 CRUD。
    复用 components/gis/LayerTree.vue 做目录树展示与显隐联动。

    设计取舍：
      左侧树用于组织结构浏览，右侧表格用于批量查看与编辑；
      两者数据源相同（API-101 目录树 + API-105 图层列表），
      树操作后同步刷新表格，避免两边不一致。
  -->
  <div class="layer-page">
    <el-row :gutter="12">
      <!-- 左：目录树 -->
      <el-col :span="5">
        <el-card shadow="never" class="layer-page__tree">
          <template #header>
            <div class="layer-page__header">
              <span>图层目录</span>
              <el-button link type="primary" size="small" @click="openAddCatalog">新增目录</el-button>
            </div>
          </template>
          <!--
            目录树可拖拽排序：门户树的「分组先后」完全由这里决定（拖完即写库）。
            只允许同级内移动 —— 跨级拖拽等于改父子关系，与排序是两件事，
            改层级走「编辑目录 → 上级目录」更明确。
          -->
          <el-tree
            :data="catalogs"
            node-key="catalogId"
            :props="{ label: 'catalogName', children: 'children' }"
            :expand-on-click-node="false"
            :draggable="true"
            :allow-drop="allowCatalogDrop"
            default-expand-all
            @node-click="onCatalogClick"
            @node-drop="onCatalogDrop"
          >
            <template #default="{ data }">
              <span class="layer-page__node">
                <span class="layer-page__node-name">{{ data.catalogName }}</span>
                <el-dropdown trigger="click" @command="(c) => onCatalogCommand(c, data)" @click.stop>
                  <el-icon class="layer-page__more" @click.stop><more-filled /></el-icon>
                  <template #dropdown>
                    <el-dropdown-menu>
                      <el-dropdown-item command="edit">编辑</el-dropdown-item>
                      <el-dropdown-item command="delete" divided>删除</el-dropdown-item>
                    </el-dropdown-menu>
                  </template>
                </el-dropdown>
              </span>
            </template>
          </el-tree>
          <el-empty v-if="!catalogs.length" description="暂无目录" :image-size="60" />
        </el-card>
      </el-col>

      <!-- 右：图层列表 -->
      <el-col :span="19">
        <el-card shadow="never">
          <template #header>
            <div class="layer-page__header">
              <span>
                图层{{ selectedCatalog ? '（' + selectedCatalogName + '）' : '（全部）' }}
                共 {{ layers.length }} 个
              </span>
              <div>
                <el-button size="small" @click="clearFilter" v-if="selectedCatalog">显示全部</el-button>
                <el-button size="small" type="primary" @click="openAddLayer">新增图层</el-button>
                <el-button size="small" @click="load" :loading="loading">刷新</el-button>
              </div>
            </div>
          </template>

          <el-table :data="layers" v-loading="loading" size="small" border>
            <el-table-column prop="layerId" label="ID" width="56" />
            <el-table-column prop="layerName" label="名称" min-width="132" show-overflow-tooltip>
              <template #default="{ row }">
                <!--
                  名称即预览入口：预览（发布前验证服务可达）是高频动作，
                  放进固定操作列会把「排序 / 可用性」挤出可视区，放名称上两个问题一起解决。
                -->
                <el-button link type="primary" size="small" @click="openPreview(row)">
                  {{ row.layerName }}
                </el-button>
              </template>
            </el-table-column>
            <el-table-column prop="layerCode" label="编码" min-width="102" show-overflow-tooltip />
            <el-table-column prop="layerType" label="类型" width="78">
              <template #default="{ row }">
                <el-tag size="small">{{ row.layerType || '—' }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="geometryType" label="几何" width="84" show-overflow-tooltip />
            <el-table-column prop="srid" label="坐标系" width="86" show-overflow-tooltip>
              <template #default="{ row }">EPSG:{{ row.srid }}</template>
            </el-table-column>
            <el-table-column prop="featureCount" label="要素数" width="66" />
            <el-table-column label="公开" width="54">
              <template #default="{ row }">
                <el-tag size="small" :type="row.isPublic === '1' ? 'success' : 'info'">
                  {{ row.isPublic === '1' ? '是' : '否' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="66">
              <template #default="{ row }">
                <el-tag size="small" :type="row.status === '0' ? 'success' : 'info'">
                  {{ row.status === '0' ? '正常' : '停用' }}
                </el-tag>
              </template>
            </el-table-column>
            <!--
              排序与可用性是本页最常用的两个操作（决定门户顺序 / 三维能否加载），
              列宽刻意压小以便 1280 宽的屏幕不用横向滚动就能看到。
            -->
            <el-table-column label="排序" width="78" align="center">
              <template #default="{ $index }">
                <el-button link size="small" :disabled="$index === 0" @click="moveLayer($index, -1)">↑</el-button>
                <el-button link size="small" :disabled="$index === layers.length - 1" @click="moveLayer($index, 1)">↓</el-button>
              </template>
            </el-table-column>
            <el-table-column label="可用性" width="76">
              <template #default="{ row }">
                <el-tag v-if="!is3D(row)" size="small" type="info">二维</el-tag>
                <el-tag v-else-if="checkMap[row.layerId]" size="small"
                        :type="checkMap[row.layerId].available ? 'success' : 'danger'">
                  {{ checkMap[row.layerId].available ? '可用' : '不可用' }}
                </el-tag>
                <el-button v-else link type="primary" size="small" @click="checkRow(row)">检查</el-button>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="188" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" size="small" @click="openPermission(row)">权限</el-button>
                <el-button link type="primary" size="small" @click="toggleStatus(row)">
                  {{ row.status === '0' ? '停用' : '启用' }}
                </el-button>
                <el-button link type="primary" size="small" @click="openEditLayer(row)">编辑</el-button>
                <el-button link type="danger" size="small" @click="removeLayer(row)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>

          <el-empty v-if="!loading && !layers.length" description="暂无图层" :image-size="80" />

          <div class="layer-page__tip">
            图层顺序只在同一目录内可调（↑↓）；门户图层树的顺序由「目录顺序 → 图层顺序」决定，
            拖拽目录树或用 ↑↓ 调整后，门户刷新即生效。
          </div>
        </el-card>
      </el-col>
    </el-row>

    <!-- 目录对话框 -->
    <el-dialog v-model="catalogDialog" :title="catalogForm.catalogId ? '编辑目录' : '新增目录'" width="420px">
      <el-form :model="catalogForm" label-width="80px" size="small">
        <el-form-item label="上级目录">
          <el-tree-select
            v-model="catalogForm.parentId"
            :data="[{ catalogId: 0, catalogName: '（根目录）', children: catalogs }]"
            :props="{ label: 'catalogName', children: 'children', value: 'catalogId' }"
            check-strictly
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="名称" required>
          <el-input v-model="catalogForm.catalogName" />
        </el-form-item>
        <el-form-item label="编码" required>
          <el-input v-model="catalogForm.catalogCode" />
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="catalogForm.sortOrder" :min="0" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="catalogDialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveCatalog">保存</el-button>
      </template>
    </el-dialog>

    <!-- 图层对话框 -->
    <el-dialog v-model="layerDialog" :title="layerForm.layerId ? '编辑图层' : '新增图层'" width="520px">
      <el-form :model="layerForm" label-width="90px" size="small">
        <el-form-item label="目录">
          <el-tree-select
            v-model="layerForm.catalogId"
            :data="catalogs"
            :props="{ label: 'catalogName', children: 'children', value: 'catalogId' }"
            check-strictly
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="名称" required>
          <el-input v-model="layerForm.layerName" />
        </el-form-item>
        <el-form-item label="编码" required>
          <el-input v-model="layerForm.layerCode" :disabled="!!layerForm.layerId" />
        </el-form-item>
        <el-form-item label="类型">
          <el-select v-model="layerForm.layerType" style="width: 100%">
            <el-option label="矢量 VECTOR" value="VECTOR" />
            <el-option label="栅格 RASTER" value="RASTER" />
            <el-option label="倾斜摄影 OSGB" value="OSGB" />
            <el-option label="BIM 模型 BIM" value="BIM" />
            <el-option label="地形 TERRAIN" value="TERRAIN" />
          </el-select>
        </el-form-item>
        <el-form-item label="几何类型">
          <el-select v-model="layerForm.geometryType" style="width: 100%" clearable>
            <el-option label="Point" value="POINT" />
            <el-option label="LineString" value="LINESTRING" />
            <el-option label="Polygon" value="POLYGON" />
          </el-select>
        </el-form-item>
        <el-form-item label="坐标系">
          <el-input-number v-model="layerForm.srid" :min="1" />
        </el-form-item>
        <el-form-item label="公开">
          <el-switch v-model="isPublicBool" active-value="1" inactive-value="0" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="layerDialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveLayer">保存</el-button>
      </template>
    </el-dialog>

    <!--
      预览抽屉：替代已删除的管理端「地图」页。

      这不是业务地图，是发布前的调试工具：只加载当前这一层，用来确认服务地址可达、
      三维 tileset 合法。业务展示统一在门户，管理端不重复承担展示职责。
    -->
    <el-drawer v-model="previewDrawer" :title="'预览：' + previewName" size="60%" @closed="closePreview">
      <div v-if="previewUrl" class="layer-page__preview">
        <iframe
          class="layer-page__preview-frame"
          :src="previewSrc"
          allow="fullscreen"
          referrerpolicy="no-referrer"
        />
      </div>
      <el-empty v-else description="该图层还没有可用服务地址（未发布？）" :image-size="80" />
    </el-drawer>

    <!-- 权限对话框 -->
    <el-dialog v-model="permDialog" title="图层权限" width="560px">
      <div class="layer-page__perm-head">
        <span>{{ permLayerName }}</span>
        <el-button size="small" type="primary" @click="openGrant">新增授权</el-button>
      </div>
      <el-table :data="permissions" size="small" border>
        <el-table-column prop="subjectType" label="对象类型" width="100" />
        <el-table-column prop="subjectId" label="对象 ID" width="100" />
        <el-table-column prop="permLevel" label="权限级别" width="110">
          <template #default="{ row }">
            <el-tag size="small" :type="permTag(row.permLevel)">{{ row.permLevel }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="授权时间" />
        <el-table-column label="操作" width="80">
          <template #default="{ row }">
            <el-button link type="danger" size="small" @click="revoke(row)">撤销</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!permissions.length" description="暂无授权" :image-size="60" />

      <el-divider v-if="grantVisible" />
      <el-form v-if="grantVisible" :model="grantForm" label-width="90px" size="small">
        <el-form-item label="对象类型">
          <el-select v-model="grantForm.subjectType" style="width: 100%">
            <el-option label="用户 USER" value="USER" />
            <el-option label="角色 ROLE" value="ROLE" />
            <el-option label="部门 DEPT" value="DEPT" />
          </el-select>
        </el-form-item>
        <el-form-item label="对象 ID">
          <el-input-number v-model="grantForm.subjectId" :min="1" />
        </el-form-item>
        <el-form-item label="权限级别">
          <el-select v-model="grantForm.permLevel" style="width: 100%">
            <el-option label="只读 READ" value="READ" />
            <el-option label="可编辑 EDIT" value="EDIT" />
            <el-option label="可管理 MANAGE" value="MANAGE" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" size="small" @click="grant">确定授权</el-button>
        </el-form-item>
      </el-form>
    </el-dialog>
  </div>
</template>

<script setup name="GisLayerManage">
import { ref, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { MoreFilled } from '@element-plus/icons-vue'
import {
  listCatalogTree, addCatalog, updateCatalog, delCatalog,
  listLayer, addLayer, updateLayer, delLayer, updateLayerStatus,
  listLayerServices, sortCatalogs, sortLayers
} from '@/api/gis/layer'
import { checkTileset } from '@/api/gis/threeD'
import request from '@/utils/request'

/** 三维类型：这些走 /gis/3d/layers 与 /3dtiles/，不按二维瓦片上图 */
const THREE_D_TYPES = ['OSGB', 'BIM', 'TILESET', '3DTILES']

const loading = ref(false)
const saving = ref(false)
const catalogs = ref([])
const layers = ref([])
const selectedCatalog = ref(null)

const catalogDialog = ref(false)
const catalogForm = ref({})
const layerDialog = ref(false)
const layerForm = ref({})
const isPublicBool = ref('0')

/** 三维可用性检查结果（layerId → {available, reason}） */
const checkMap = ref({})
/** 预览抽屉 */
const previewDrawer = ref(false)
const previewName = ref('')
const previewUrl = ref('')
const previewSrc = ref('')

/**
 * 是否三维图层。
 *
 * @param {object} row 图层
 * @returns {boolean} 三维返回 true
 */
function is3D(row) {
  return THREE_D_TYPES.includes(String(row.layerType || '').toUpperCase())
}

/**
 * 目录树拖拽限制：只允许同级内 before/after。
 *
 * @param {object} draggingNode 被拖节点
 * @param {object} dropNode 落点节点
 * @param {string} type before/after/inner
 * @returns {boolean} 是否允许
 */
function allowCatalogDrop(draggingNode, dropNode, type) {
  if (type === 'inner') return false
  const a = draggingNode?.data?.parentId ?? 0
  const b = dropNode?.data?.parentId ?? 0
  return a === b
}

/**
 * 目录拖拽落库：把同级全部节点的最终顺序按下标提交。
 *
 * <p>提交全量而不是只改两条：排序值连续（0..n-1）才能保证下次拖拽的换算不出错。</p>
 *
 * @param {object} draggingNode 被拖节点
 * @param {object} dropNode 落点节点
 * @param {string} dropType before/after
 */
async function onCatalogDrop(draggingNode, dropNode, dropType) {
  const parentId = draggingNode?.data?.parentId ?? 0
  const siblings = collectSiblings(catalogs.value, parentId)
  if (!siblings.length) return
  try {
    await sortCatalogs({
      catalogIds: siblings.map((c) => c.catalogId),
      sortOrders: siblings.map((_, i) => i)
    })
    ElMessage.success('目录顺序已保存，门户刷新后生效')
    await load()
  } catch (e) {
    ElMessage.error('目录排序失败：' + (e?.response?.data?.msg || e?.message || ''))
    await load()
  }
}

/**
 * 取同一父目录下的节点（按当前显示顺序）。
 *
 * @param {Array} nodes 树节点
 * @param {number} parentId 父目录 ID
 * @returns {Array} 同级节点
 */
function collectSiblings(nodes, parentId) {
  if (!parentId) return nodes
  for (const n of nodes) {
    if (n.catalogId === parentId) return n.children || []
    const found = collectSiblings(n.children || [], parentId)
    if (found.length) return found
  }
  return []
}

/**
 * 图层上移/下移：本目录内交换后提交全量顺序。
 *
 * @param {number} index 当前下标
 * @param {number} delta -1 上移 / 1 下移
 */
async function moveLayer(index, delta) {
  const target = index + delta
  if (target < 0 || target >= layers.value.length) return
  const arr = [...layers.value]
  const [moved] = arr.splice(index, 1)
  arr.splice(target, 0, moved)
  layers.value = arr
  try {
    await sortLayers({
      layerIds: arr.map((l) => l.layerId),
      sortOrders: arr.map((_, i) => i)
    })
    ElMessage.success('图层顺序已保存，门户刷新后生效')
  } catch (e) {
    ElMessage.error('图层排序失败：' + (e?.response?.data?.msg || e?.message || ''))
    await load()
  }
}

/**
 * 检查三维图层可用性（二维图层不需要）。
 *
 * @param {object} row 图层
 */
async function checkRow(row) {
  try {
    const res = await checkTileset(row.layerCode)
    const info = res?.data || res || {}
    checkMap.value = { ...checkMap.value, [row.layerId]: info }
    if (!info.available) ElMessage.warning(info.reason || '该图层产物不可用')
  } catch (e) {
    checkMap.value = { ...checkMap.value, [row.layerId]: { available: false, reason: '检查失败' } }
    ElMessage.error('可用性检查失败：' + (e?.response?.data?.msg || e?.message || ''))
  }
}

/**
 * 打开单层预览（发布前验证服务可达）。
 *
 * @param {object} row 图层
 */
async function openPreview(row) {
  previewName.value = row.layerName
  previewUrl.value = ''
  previewSrc.value = ''
  previewDrawer.value = true
  try {
    let url = ''
    if (is3D(row)) {
      url = '/3dtiles/' + encodeURIComponent(row.layerCode) + '/tileset.json'
    } else {
      const res = await listLayerServices(row.layerId)
      const urls = res?.data || res || []
      url = urls[0] || ''
    }
    if (!url) return
    previewUrl.value = url
    // 复用 GeoLibre 的 embed URL 加 ?data= 直接加载单层（只读预览，不做业务交互）
    previewSrc.value = '/geo/?layerPanel=false&panels=hidden&data=' + encodeURIComponent(url)
  } catch (e) {
    ElMessage.error('预览地址获取失败：' + (e?.response?.data?.msg || e?.message || ''))
  }
}

/** 关闭预览：清空 iframe，避免抽屉关闭后仍在后台加载 */
function closePreview() {
  previewUrl.value = ''
  previewSrc.value = ''
}

/** 权限对话框状态 */
const permDialog = ref(false)
const permLayerName = ref('')
const permLayerId = ref(null)
const permissions = ref([])
const grantVisible = ref(false)
const grantForm = ref({})

const selectedCatalogName = computed(() => {
  if (!selectedCatalog.value) return '全部'
  const find = (nodes) => {
    for (const n of nodes) {
      if (n.catalogId === selectedCatalog.value) return n.catalogName
      const r = find(n.children || [])
      if (r) return r
    }
    return null
  }
  return find(catalogs.value) || '全部'
})

/**
 * 加载目录树与图层。
 */
async function load() {
  loading.value = true
  try {
    const [catRes, layerRes] = await Promise.all([
      listCatalogTree(),
      listLayer(selectedCatalog.value ? { catalogId: selectedCatalog.value } : {})
    ])
    catalogs.value = catRes.data || catRes || []
    layers.value = layerRes.data || layerRes || []
  } catch (e) {
    ElMessage.error('加载失败：' + (e?.response?.data?.msg || e?.message || ''))
  } finally {
    loading.value = false
  }
}

/**
 * 点击目录过滤。
 *
 * @param {object} node 目录节点
 */
function onCatalogClick(node) {
  selectedCatalog.value = node.catalogId
  void load()
}

/** 清除目录过滤 */
function clearFilter() {
  selectedCatalog.value = null
  void load()
}

/**
 * 目录下拉命令。
 *
 * @param {string} cmd  命令
 * @param {object} node 目录
 */
function onCatalogCommand(cmd, node) {
  if (cmd === 'edit') {
    catalogForm.value = { ...node, parentId: node.parentId ?? 0 }
    catalogDialog.value = true
  } else if (cmd === 'delete') {
    void removeCatalog(node)
  }
}

/** 打开新增目录 */
function openAddCatalog() {
  catalogForm.value = { parentId: selectedCatalog.value || 0, sortOrder: 0 }
  catalogDialog.value = true
}

/** 保存目录 */
async function saveCatalog() {
  const f = catalogForm.value
  if (!f.catalogName || !f.catalogCode) {
    ElMessage.warning('名称与编码必填')
    return
  }
  saving.value = true
  try {
    if (f.catalogId) {
      await updateCatalog(f)
    } else {
      await addCatalog(f)
    }
    ElMessage.success('已保存')
    catalogDialog.value = false
    await load()
  } catch (e) {
    ElMessage.error('保存失败：' + (e?.response?.data?.msg || e?.message || ''))
  } finally {
    saving.value = false
  }
}

/**
 * 删除目录。
 *
 * @param {object} node 目录
 */
async function removeCatalog(node) {
  try {
    await ElMessageBox.confirm('确认删除目录「' + node.catalogName + '」？', '删除目录', { type: 'warning' })
    await delCatalog(node.catalogId)
    ElMessage.success('已删除')
    await load()
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') {
      // 目录下有图层时后端返回明确提示（§5.2 目录删除前必须迁走图层）
      ElMessage.error(e?.response?.data?.msg || '删除失败')
    }
  }
}

/** 打开新增图层 */
function openAddLayer() {
  layerForm.value = {
    catalogId: selectedCatalog.value || (catalogs.value[0]?.catalogId ?? null),
    layerType: 'VECTOR',
    srid: 4490,
    isPublic: '0'
  }
  isPublicBool.value = '0'
  layerDialog.value = true
}

/**
 * 打开编辑图层。
 *
 * @param {object} row 图层
 */
function openEditLayer(row) {
  layerForm.value = { ...row }
  isPublicBool.value = row.isPublic || '0'
  layerDialog.value = true
}

/** 保存图层 */
async function saveLayer() {
  const f = { ...layerForm.value, isPublic: isPublicBool.value }
  if (!f.layerName || !f.layerCode) {
    ElMessage.warning('名称与编码必填')
    return
  }
  saving.value = true
  try {
    if (f.layerId) {
      await updateLayer(f)
    } else {
      await addLayer(f)
    }
    ElMessage.success('已保存')
    layerDialog.value = false
    await load()
  } catch (e) {
    ElMessage.error('保存失败：' + (e?.response?.data?.msg || e?.message || ''))
  } finally {
    saving.value = false
  }
}

/**
 * 启用/停用图层。
 *
 * @param {object} row 图层
 */
async function toggleStatus(row) {
  const next = row.status === '0' ? '1' : '0'
  try {
    await updateLayerStatus(row.layerId, next)
    ElMessage.success(next === '0' ? '已启用' : '已停用')
    await load()
  } catch (e) {
    ElMessage.error('操作失败：' + (e?.response?.data?.msg || ''))
  }
}

/**
 * 删除图层。
 *
 * @param {object} row 图层
 */
async function removeLayer(row) {
  try {
    await ElMessageBox.confirm('确认删除图层「' + row.layerName + '」？', '删除图层', { type: 'warning' })
    await delLayer(row.layerId)
    ElMessage.success('已删除')
    await load()
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') {
      ElMessage.error(e?.response?.data?.msg || '删除失败')
    }
  }
}

/**
 * 打开权限对话框。
 *
 * @param {object} row 图层
 */
async function openPermission(row) {
  permLayerId.value = row.layerId
  permLayerName.value = row.layerName
  permDialog.value = true
  grantVisible.value = false
  await loadPermissions()
}

/** 加载权限列表 */
async function loadPermissions() {
  try {
    const res = await request({ url: '/gis/layer/permission/' + permLayerId.value, method: 'get' })
    permissions.value = res.data || res || []
  } catch (e) {
    permissions.value = []
  }
}

/** 打开授权表单 */
function openGrant() {
  grantForm.value = { layerId: permLayerId.value, subjectType: 'USER', permLevel: 'READ' }
  grantVisible.value = true
}

/** 提交授权 */
async function grant() {
  const f = grantForm.value
  if (!f.subjectId) {
    ElMessage.warning('请填写对象 ID')
    return
  }
  try {
    await request({ url: '/gis/layer/permission', method: 'post', data: f })
    ElMessage.success('已授权')
    grantVisible.value = false
    await loadPermissions()
  } catch (e) {
    ElMessage.error('授权失败：' + (e?.response?.data?.msg || ''))
  }
}

/**
 * 撤销授权。
 *
 * @param {object} row 授权记录
 */
async function revoke(row) {
  try {
    await ElMessageBox.confirm('确认撤销该授权？', '撤销授权', { type: 'warning' })
    await request({ url: '/gis/layer/permission/' + row.permId, method: 'delete' })
    ElMessage.success('已撤销')
    await loadPermissions()
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') {
      ElMessage.error(e?.response?.data?.msg || '撤销失败')
    }
  }
}

/**
 * 权限级别标签颜色。
 *
 * @param {string} level 级别
 * @returns {string} el-tag type
 */
function permTag(level) {
  return { READ: 'info', EDIT: 'warning', MANAGE: 'success' }[level] || 'info'
}

onMounted(() => {
  void load()
})
</script>

<style lang="scss" scoped>
.layer-page {
  padding: 16px;

  &__header {
    display: flex;
    align-items: center;
    justify-content: space-between;
  }

  &__tip {
    margin-top: 10px;
    color: var(--el-text-color-secondary);
    font-size: 12px;
    line-height: 1.6;
  }

  &__preview {
    height: 100%;
    min-height: 480px;
  }

  &__preview-frame {
    width: 100%;
    height: 100%;
    min-height: 480px;
    border: 0;
    border-radius: 6px;
    background: #f5f7fa;
  }

  &__tree {
    min-height: 400px;
  }

  &__node {
    display: flex;
    align-items: center;
    justify-content: space-between;
    width: 100%;
    padding-right: 8px;
  }

  &__node-name {
    font-size: 13px;
  }

  &__more {
    color: #909399;
    cursor: pointer;
  }

  &__perm-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    margin-bottom: 10px;
  }
}
</style>
