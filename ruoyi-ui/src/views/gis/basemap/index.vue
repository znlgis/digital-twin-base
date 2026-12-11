<template>
  <!--
    底图管理（管理端与门户地图职责分离方案 §3.2）

    职责：维护门户可用的底图清单，并指定唯一默认底图。
    背景：底图此前硬编码在 deploy/basemap/style.json，现场换瓦片服务要改代码重新发版。

    设计取舍：
      - 默认底图全局唯一（后端 clearDefaultBasemap + 唯一索引双保险）；
      - 默认底图不允许删除：删掉之后门户首屏没有底图，必须先指定新的默认。
  -->
  <div class="basemap-page">
    <el-card shadow="never">
      <template #header>
        <div class="basemap-page__header">
          <span>底图配置（{{ list.length }}）</span>
          <div>
            <el-button size="small" @click="load" :loading="loading">刷新</el-button>
            <el-button size="small" type="primary" @click="openAdd">新增底图</el-button>
          </div>
        </div>
      </template>

      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="默认底图 = 门户首屏加载的底图"
        description="内网部署请用 STYLE 类型并填 /basemap/style.json（离线底图样式）。只有默认底图会被门户自动加载。"
        style="margin-bottom: 12px"
      />

      <el-table :data="list" v-loading="loading" size="small" border>
        <el-table-column label="默认" width="90">
          <template #default="{ row }">
            <el-tag v-if="row.isDefault === '1'" type="success" size="small">默认</el-tag>
            <el-button v-else link type="primary" size="small" @click="setDefault(row)">设为默认</el-button>
          </template>
        </el-table-column>
        <el-table-column prop="basemapName" label="名称" min-width="150" show-overflow-tooltip />
        <el-table-column prop="basemapType" label="类型" width="100">
          <template #default="{ row }"><el-tag size="small">{{ row.basemapType }}</el-tag></template>
        </el-table-column>
        <el-table-column prop="urlTemplate" label="地址" min-width="260" show-overflow-tooltip />
        <el-table-column label="缩放" width="110">
          <template #default="{ row }">{{ row.minZoom }} ~ {{ row.maxZoom }}</template>
        </el-table-column>
        <el-table-column label="状态" width="80">
          <template #default="{ row }">
            <el-tag size="small" :type="row.status === '0' ? 'success' : 'info'">
              {{ row.status === '0' ? '启用' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="140" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openEdit(row)">编辑</el-button>
            <el-button link type="danger" size="small" @click="remove(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-empty v-if="!loading && !list.length" description="暂无底图配置" :image-size="80" />
    </el-card>

    <el-dialog v-model="dialog" :title="form.basemapId ? '编辑底图' : '新增底图'" width="520px">
      <el-form :model="form" label-width="100px" size="small">
        <el-form-item label="名称" required>
          <el-input v-model="form.basemapName" />
        </el-form-item>
        <el-form-item label="类型" required>
          <el-select v-model="form.basemapType" style="width: 100%">
            <el-option label="STYLE（MapLibre 样式，内网底图用这个）" value="STYLE" />
            <el-option label="XYZ（{z}/{x}/{y} 瓦片模板）" value="XYZ" />
            <el-option label="WMTS" value="WMTS" />
            <el-option label="WMS" value="WMS" />
            <el-option label="TILES3D（3D Tiles）" value="TILES3D" />
            <el-option label="TERRAIN（地形）" value="TERRAIN" />
          </el-select>
        </el-form-item>
        <el-form-item label="地址" required>
          <el-input v-model="form.urlTemplate" :placeholder="urlPlaceholder" />
        </el-form-item>
        <el-form-item label="最小缩放">
          <el-input-number v-model="form.minZoom" :min="0" :max="24" />
        </el-form-item>
        <el-form-item label="最大缩放">
          <el-input-number v-model="form.maxZoom" :min="0" :max="24" />
        </el-form-item>
        <el-form-item label="署名">
          <el-input v-model="form.attribution" />
        </el-form-item>
        <el-form-item label="设为默认">
          <el-switch v-model="form.isDefault" active-value="1" inactive-value="0" />
        </el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="form.status" active-value="0" inactive-value="1" active-text="启用" inactive-text="停用" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="GisBasemap">
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { addBasemap, delBasemap, listBasemaps, updateBasemap } from '@/api/gis/basemap'

const TRUTHY = '1'
const list = ref([])
const loading = ref(false)
const saving = ref(false)
const dialog = ref(false)

function emptyForm() {
  return {
    basemapId: null,
    basemapName: '',
    basemapType: 'STYLE',
    urlTemplate: '/basemap/style.json',
    minZoom: 3,
    maxZoom: 18,
    attribution: '',
    isDefault: '0',
    status: '0'
  }
}
const form = ref(emptyForm())

const urlPlaceholder = computed(() =>
  form.value.basemapType === 'STYLE'
    ? '样式地址，如 /basemap/style.json'
    : form.value.basemapType === 'XYZ'
      ? '瓦片模板，如 /tiles/{z}/{x}/{y}.png'
      : '完整服务地址'
)

/** 加载底图列表 */
async function load() {
  loading.value = true
  try {
    const res = await listBasemaps()
    list.value = res.data || res.rows || []
  } catch (e) {
    ElMessage.error('底图列表加载失败：' + (e?.message || ''))
  } finally {
    loading.value = false
  }
}

/** 新增 */
function openAdd() {
  form.value = emptyForm()
  dialog.value = true
}

/** 编辑 */
function openEdit(row) {
  form.value = { ...emptyForm(), ...row }
  dialog.value = true
}

/** 保存 */
async function save() {
  if (!form.value.basemapName || !form.value.urlTemplate) {
    ElMessage.warning('名称与地址不能为空')
    return
  }
  saving.value = true
  try {
    if (form.value.basemapId) {
      await updateBasemap(form.value)
    } else {
      await addBasemap(form.value)
    }
    ElMessage.success('已保存')
    dialog.value = false
    await load()
  } catch (e) {
    ElMessage.error('保存失败：' + (e?.response?.data?.msg || e?.message || ''))
  } finally {
    saving.value = false
  }
}

/** 设为默认 */
async function setDefault(row) {
  try {
    await updateBasemap({ ...row, isDefault: TRUTHY })
    ElMessage.success('已设为默认底图')
    await load()
  } catch (e) {
    ElMessage.error('设置失败：' + (e?.response?.data?.msg || e?.message || ''))
  }
}

/** 删除 */
async function remove(row) {
  try {
    await ElMessageBox.confirm(
      row.isDefault === TRUTHY
        ? '这是默认底图，删除后门户首屏将没有底图。请先把其它底图设为默认。'
        : '确认删除底图「' + row.basemapName + '」？',
      '删除底图',
      { type: 'warning' }
    )
  } catch (e) {
    return
  }
  try {
    await delBasemap(row.basemapId)
    ElMessage.success('已删除')
    await load()
  } catch (e) {
    ElMessage.error('删除失败：' + (e?.response?.data?.msg || e?.message || ''))
  }
}

onMounted(load)
</script>

<style lang="scss" scoped>
.basemap-page {
  &__header {
    display: flex;
    align-items: center;
    justify-content: space-between;
  }
}
</style>
