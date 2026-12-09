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
      <el-col :span="6">
        <el-card shadow="never" class="layer-page__tree">
          <template #header>
            <div class="layer-page__header">
              <span>图层目录</span>
              <el-button link type="primary" size="small" @click="openAddCatalog">新增目录</el-button>
            </div>
          </template>
          <el-tree
            :data="catalogs"
            node-key="catalogId"
            :props="{ label: 'catalogName', children: 'children' }"
            :expand-on-click-node="false"
            default-expand-all
            @node-click="onCatalogClick"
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
      <el-col :span="18">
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
            <el-table-column prop="layerId" label="ID" width="70" />
            <el-table-column prop="layerName" label="名称" min-width="140" show-overflow-tooltip />
            <el-table-column prop="layerCode" label="编码" min-width="130" show-overflow-tooltip />
            <el-table-column prop="layerType" label="类型" width="90">
              <template #default="{ row }">
                <el-tag size="small">{{ row.layerType || '—' }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="geometryType" label="几何" width="110" show-overflow-tooltip />
            <el-table-column prop="srid" label="坐标系" width="90">
              <template #default="{ row }">EPSG:{{ row.srid }}</template>
            </el-table-column>
            <el-table-column prop="featureCount" label="要素数" width="90" />
            <el-table-column label="公开" width="70">
              <template #default="{ row }">
                <el-tag size="small" :type="row.isPublic === '1' ? 'success' : 'info'">
                  {{ row.isPublic === '1' ? '是' : '否' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="80">
              <template #default="{ row }">
                <el-tag size="small" :type="row.status === '0' ? 'success' : 'info'">
                  {{ row.status === '0' ? '正常' : '停用' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="200" fixed="right">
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
  listLayer, addLayer, updateLayer, delLayer, updateLayerStatus
} from '@/api/gis/layer'
import request from '@/utils/request'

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
