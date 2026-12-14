<template>
  <!--
    图标库（§7.5 表 7-6 /emg/icon；交互见 §5.8 F7-11）。

    左树右网格：树是分类导航，网格是符号浏览区。
    不做「树 + 表格」的原因：图标的识别依赖缩略图，表格行里 24px 的小图无法辨认，
    验收项 ACB-15 要求「上传后 10 秒内可在标绘面板使用」，靠网格才能一眼找到。
  -->
  <div class="emg-icon-page">
    <el-row :gutter="12">
      <el-col :span="5">
        <el-card shadow="never" class="emg-icon-page__tree">
          <template #header>
            <div class="emg-icon-page__header">
              <span>图标分类</span>
              <el-button link type="primary" size="small" @click="loadTree">刷新</el-button>
            </div>
          </template>
          <el-input v-model="treeFilter" size="small" placeholder="搜索分类" clearable class="emg-icon-page__tree-filter" />
          <el-tree
            ref="treeRef"
            :data="tree"
            node-key="categoryId"
            :props="{ label: 'categoryName', children: 'children' }"
            :filter-node-method="filterNode"
            :expand-on-click-node="false"
            default-expand-all
            @node-click="onCatalogClick"
          />
          <el-empty v-if="!tree.length" description="暂无分类" :image-size="56" />
        </el-card>
      </el-col>

      <el-col :span="19">
        <el-card shadow="never">
          <template #header>
            <div class="emg-icon-page__header">
              <span>
                图标{{ selectedCatalog ? '（' + selectedCatalog.categoryName + '）' : '（全部分类）' }}
                共 {{ total }} 个
              </span>
              <div>
                <el-input
                  v-model="keyword"
                  size="small"
                  placeholder="名称模糊 / 编码精确"
                  clearable
                  style="width: 200px"
                  @keyup.enter="doSearch"
                />
                <el-button size="small" @click="doSearch">检索</el-button>
                <el-button size="small" @click="resetSearch" v-if="keyword">清除</el-button>
                <el-button v-hasPermi="['emg:icon:add']" size="small" type="primary" @click="openUpload">上传图标</el-button>
                <el-button v-hasPermi="['emg:icon:add']" size="small" @click="importVisible = true">批量导入</el-button>
              </div>
            </div>
          </template>

          <div class="emg-icon-page__grid" v-loading="loading">
            <div v-for="item in icons" :key="item.iconId" class="emg-icon-page__cell">
              <div class="emg-icon-page__thumb">
                <el-image
                  :src="iconFileUrl(item.iconId)"
                  fit="contain"
                  :preview-src-list="[iconFileUrl(item.iconId)]"
                  preview-teleported
                >
                  <template #error>
                    <div class="emg-icon-page__thumb-fallback">{{ (item.iconName || '?').slice(0, 1) }}</div>
                  </template>
                </el-image>
                <el-tag v-if="item.status === '1'" size="small" type="info" class="emg-icon-page__badge">停用</el-tag>
              </div>
              <div class="emg-icon-page__name" :title="item.iconName">{{ item.iconName }}</div>
              <div class="emg-icon-page__code">{{ item.iconCode }}</div>
              <div class="emg-icon-page__actions">
                <el-button v-hasPermi="['emg:icon:edit']" link type="primary" size="small"
                           @click="openEdit(item)">编辑</el-button>
                <el-button v-hasPermi="['emg:icon:remove']" link type="danger" size="small"
                           @click="remove(item)">删除</el-button>
              </div>
            </div>
            <el-empty v-if="!loading && !icons.length" description="没有匹配的图标" :image-size="80"
                      class="emg-icon-page__empty" />
          </div>

          <pagination
            v-show="total > 0"
            :total="total"
            v-model:page="query.pageNum"
            v-model:limit="query.pageSize"
            @pagination="load"
          />
        </el-card>
      </el-col>
    </el-row>

    <!-- 上传弹窗：格式说明与尺寸建议按 §5.8 展示 -->
    <el-dialog v-model="uploadVisible" title="上传图标" width="460px">
      <el-alert
        type="info"
        :closable="false"
        show-icon
        description="支持 SVG（矢量优先）与 PNG；PNG 不超过 512×512 与 200KB。SVG 会做内容安全校验。"
        class="emg-icon-page__alert"
      />
      <el-form label-width="86px" size="small">
        <el-form-item label="图标文件" required>
          <el-upload
            :auto-upload="false"
            :limit="1"
            accept=".svg,.png"
            :on-change="onFileChange"
            :on-remove="() => (file = null)"
          >
            <el-button size="small">选择文件</el-button>
          </el-upload>
        </el-form-item>
        <el-form-item label="名称" required>
          <el-input v-model="form.iconName" maxlength="40" />
        </el-form-item>
        <el-form-item label="编码" required>
          <el-input v-model="form.iconCode" placeholder="全局唯一，如 fire_truck" :disabled="!!form.iconId" />
        </el-form-item>
        <el-form-item label="分类">
          <el-tree-select
            v-model="form.categoryId"
            :data="tree"
            :props="{ label: 'categoryName', children: 'children', value: 'categoryId' }"
            check-strictly
            clearable
            style="width: 100%"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="uploadVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitUpload">上传</el-button>
      </template>
    </el-dialog>

    <!-- 编辑弹窗：只改元数据（E504 不换文件） -->
    <el-dialog v-model="editVisible" title="编辑图标" width="420px">
      <el-form label-width="86px" size="small">
        <el-form-item label="名称" required>
          <el-input v-model="form.iconName" maxlength="40" />
        </el-form-item>
        <el-form-item label="分类">
          <el-tree-select
            v-model="form.categoryId"
            :data="tree"
            :props="{ label: 'categoryName', children: 'children', value: 'categoryId' }"
            check-strictly
            clearable
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="状态">
          <el-radio-group v-model="form.status">
            <el-radio value="0">启用</el-radio>
            <el-radio value="1">停用</el-radio>
          </el-radio-group>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitEdit">保存</el-button>
      </template>
    </el-dialog>

    <!-- 批量导入：压缩包按目录结构映射分类，错误行由响应回显 -->
    <el-dialog v-model="importVisible" title="批量导入图标" width="460px">
      <el-alert
        type="info"
        :closable="false"
        show-icon
        description="后端入参为 JSON（EmgIconImportDto）：每项含 iconName/iconCode/categoryId/fileBase64 等字段。可直接粘贴 JSON 数组。"
        class="emg-icon-page__alert"
      />
      <el-input v-model="importText" type="textarea" :rows="8" placeholder='[{"iconName":"消防车","iconCode":"fire_truck","categoryId":3,"fileBase64":"..."}]' />
      <div v-if="importResult" class="emg-icon-page__import-result">
        成功 {{ importResult.successCount }} 个，失败 {{ (importResult.failedItems || []).length }} 个
        <el-table v-if="(importResult.failedItems || []).length" :data="importResult.failedItems" size="small" border>
          <el-table-column prop="row" label="行" width="60" />
          <el-table-column prop="reason" label="原因" />
        </el-table>
      </div>
      <template #footer>
        <el-button @click="importVisible = false">关闭</el-button>
        <el-button type="primary" :loading="saving" @click="submitImport">开始导入</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="EmgIcon">
import { onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  listIconCatalogTree, listIcon, uploadIcon, updateIcon, delIcon,
  searchIcon, importIcons, iconFileUrl
} from '@/api/emg/icon'

const treeRef = ref(null)
const tree = ref([])
const treeFilter = ref('')
const selectedCatalog = ref(null)
const keyword = ref('')
const icons = ref([])
const total = ref(0)
const loading = ref(false)
const saving = ref(false)
const query = reactive({ categoryId: undefined, pageNum: 1, pageSize: 48 })

const uploadVisible = ref(false)
const editVisible = ref(false)
const importVisible = ref(false)
const form = reactive({ iconId: null, iconName: '', iconCode: '', categoryId: undefined, status: '0' })
const file = ref(null)
/** 批量导入的 JSON 文本（后端要求 JSON items，不是 zip 上传） */
const importText = ref('')
const importResult = ref(null)

watch(treeFilter, (value) => {
  treeRef.value?.filter(value)
})

function filterNode(value, data) {
  if (!value) return true
  return String(data.categoryName || '').includes(value)
}

/** 分类树（E501）：失败不阻断图标浏览，退化为「全部分类」 */
async function loadTree() {
  try {
    const res = await listIconCatalogTree()
    tree.value = res.data || []
  } catch (e) {
    tree.value = []
  }
}

function onCatalogClick(data) {
  selectedCatalog.value = data
  query.categoryId = data.categoryId
  query.pageNum = 1
  load()
}

/** 列表加载：关键词存在时走检索接口（E506），否则走分页（E502） */
async function load() {
  loading.value = true
  try {
    const params = {
      categoryId: query.categoryId,
      pageNum: query.pageNum,
      pageSize: query.pageSize
    }
    const res = keyword.value
      ? await searchIcon({ ...params, keyword: keyword.value })
      : await listIcon(params)
    // 检索接口可能返回数组，也可能返回分页对象，两种都兼容
    const data = res.data
    if (Array.isArray(data)) {
      icons.value = data
      total.value = data.length
    } else {
      icons.value = data?.rows || []
      total.value = data?.total || 0
    }
  } catch (e) {
    icons.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

function doSearch() {
  query.pageNum = 1
  load()
}

function resetSearch() {
  keyword.value = ''
  query.pageNum = 1
  load()
}

function openUpload() {
  Object.assign(form, { iconId: null, iconName: '', iconCode: '', categoryId: query.categoryId, status: '0' })
  file.value = null
  uploadVisible.value = true
}

function onFileChange(uploadFile) {
  file.value = uploadFile.raw
  // 名称默认取文件名（去扩展名），减少一次输入
  if (!form.iconName && uploadFile.name) {
    form.iconName = uploadFile.name.replace(/\.[^.]+$/, '')
  }
}

/** 上传前本地校验：格式与体积先在浏览器拦一次，避免 6107/6106 往返 */
function validateLocalFile() {
  if (!form.categoryId) {
    ElMessage.warning('请选择图标分类（后端必填）')
    return false
  }
  const raw = file.value
  if (!raw) {
    ElMessage.warning('请选择图标文件')
    return false
  }
  const name = String(raw.name || '').toLowerCase()
  if (!name.endsWith('.svg') && !name.endsWith('.png')) {
    ElMessage.warning('仅支持 SVG 与 PNG')
    return false
  }
  if (name.endsWith('.png') && raw.size > 200 * 1024) {
    ElMessage.warning('PNG 不得超过 200KB')
    return false
  }
  if (!form.iconName || !form.iconCode) {
    ElMessage.warning('请填写名称与编码')
    return false
  }
  return true
}

async function submitUpload() {
  if (!validateLocalFile()) return
  const data = new FormData()
  data.append('file', file.value)
  data.append('iconName', form.iconName)
  data.append('iconCode', form.iconCode)
  if (form.categoryId) data.append('categoryId', String(form.categoryId))
  saving.value = true
  try {
    await uploadIcon(data)
    ElMessage.success('上传成功')
    uploadVisible.value = false
    await load()
  } catch (e) {
    // 6107（SVG 不安全）/ 6021（格式不符）由拦截器提示
  } finally {
    saving.value = false
  }
}

function openEdit(item) {
  Object.assign(form, {
    iconId: item.iconId,
    iconName: item.iconName,
    iconCode: item.iconCode,
    categoryId: item.categoryId,
    status: item.status || '0'
  })
  editVisible.value = true
}

async function submitEdit() {
  if (!form.iconName) {
    ElMessage.warning('请填写名称')
    return
  }
  saving.value = true
  try {
    await updateIcon(form.iconId, {
      iconName: form.iconName,
      categoryId: form.categoryId,
      status: form.status
    })
    ElMessage.success('已保存')
    editVisible.value = false
    await load()
  } catch (e) {
    // 拦截器提示
  } finally {
    saving.value = false
  }
}

async function remove(item) {
  try {
    await ElMessageBox.confirm('被图形引用的图标不可删除，只能停用。确认删除 ' + item.iconName + '？', '删除图标', {
      type: 'warning'
    })
    await delIcon(item.iconId)
    ElMessage.success('已删除')
    await load()
  } catch (e) {
    // 取消或 6022（已被引用）
  }
}


/** 导入前解析 JSON：格式错误在本地拦下，避免一次 6101 往返 */
function parseImportItems() {
  const text = String(importText.value || '').trim()
  if (!text) {
    ElMessage.warning('请粘贴导入 JSON')
    return null
  }
  try {
    const parsed = JSON.parse(text)
    if (!Array.isArray(parsed)) {
      ElMessage.warning('导入 JSON 必须是数组')
      return null
    }
    return parsed
  } catch (e) {
    ElMessage.error('JSON 解析失败：' + e.message)
    return null
  }
}

async function submitImport() {
  const items = parseImportItems()
  if (!items) return
  saving.value = true
  try {
    const res = await importIcons({ items })
    importResult.value = res.data || { successCount: 0, failedItems: [] }
    ElMessage.success('导入完成')
    await load()
  } catch (e) {
    // 拦截器提示
  } finally {
    saving.value = false
  }
}

onMounted(() => {
  loadTree()
  load()
})
</script>

<style lang="scss" scoped>
.emg-icon-page {
  padding: 12px;

  &__header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
  }

  &__tree-filter {
    margin-bottom: 8px;
  }

  &__alert {
    margin-bottom: 12px;
  }

  &__grid {
    display: grid;
    grid-template-columns: repeat(auto-fill, minmax(120px, 1fr));
    gap: 12px;
    min-height: 160px;
  }

  &__cell {
    border: 1px solid var(--el-border-color-lighter);
    border-radius: 6px;
    padding: 8px;
    text-align: center;
    transition: box-shadow 0.15s ease;

    &:hover {
      box-shadow: 0 2px 10px rgba(0, 0, 0, 0.08);
    }
  }

  &__thumb {
    position: relative;
    height: 64px;
    display: flex;
    align-items: center;
    justify-content: center;

    .el-image {
      height: 56px;
      width: 56px;
    }
  }

  &__thumb-fallback {
    width: 56px;
    height: 56px;
    line-height: 56px;
    border-radius: 6px;
    background: var(--el-fill-color-light);
    color: #909399;
  }

  &__badge {
    position: absolute;
    top: -2px;
    right: 0;
  }

  &__name {
    font-size: 13px;
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }

  &__code {
    font-size: 11px;
    color: #909399;
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }

  &__actions {
    margin-top: 4px;
  }

  &__empty {
    grid-column: 1 / -1;
  }

  &__import-result {
    margin-top: 12px;
    font-size: 13px;
  }
}
</style>