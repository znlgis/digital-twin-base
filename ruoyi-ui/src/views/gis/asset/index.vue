<template>
  <!--
    数据资产（WBS-P112）

    依据：详细设计 §6.6（API-205 ~ API-207）。
    职责：查看上传过的原始文件、下载导出产物、清理不再需要的资产。

    设计取舍：
      1. 只读为主——资产是上传的副产物，不在本页编辑；要改元信息请重新上传；
      2. 删除是逻辑删除，物理文件由清理任务回收，所以删除后仍可能被图层引用，
         界面上明确提示这一点，避免用户以为「删了文件图层就没了」；
      3. 导出产物单独一个页签：它和上传资产同属「文件」，但生命周期与入口不同
         （导出是出图/导出动作产生的，用户找它的动机也不同）。
  -->
  <div class="asset-page">
    <el-tabs v-model="tab">
      <el-tab-pane label="上传资产" name="upload">
        <div class="asset-page__toolbar">
          <el-input
            v-model="query.assetName"
            placeholder="按名称搜索"
            clearable
            size="small"
            style="width: 220px"
            @keyup.enter="reload"
            @clear="reload"
          />
          <el-select v-model="query.assetType" placeholder="全部类型" clearable size="small" style="width: 150px" @change="reload">
            <el-option v-for="t in assetTypes" :key="t.value" :label="t.label" :value="t.value" />
          </el-select>
          <el-button size="small" type="primary" @click="reload">查询</el-button>
          <el-button size="small" :loading="loading" @click="reload">刷新</el-button>
        </div>

        <el-table :data="rows" v-loading="loading" size="small" border>
          <el-table-column prop="assetId" label="ID" width="80" />
          <el-table-column prop="assetName" label="文件名" min-width="240" show-overflow-tooltip />
          <el-table-column label="类型" width="110">
            <template #default="{ row }">{{ typeText(row.assetType) }}</template>
          </el-table-column>
          <el-table-column label="大小" width="110">
            <template #default="{ row }">{{ sizeText(row.fileSize) }}</template>
          </el-table-column>
          <el-table-column prop="uploadBy" label="上传人" width="120" />
          <el-table-column label="上传时间" width="170">
            <template #default="{ row }">{{ row.uploadTime || "—" }}</template>
          </el-table-column>
          <el-table-column label="操作" width="120" fixed="right">
            <template #default="{ row }">
              <el-button link type="danger" size="small" @click="onRemove(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>

        <el-pagination
          v-model:current-page="query.pageNum"
          v-model:page-size="query.pageSize"
          :total="total"
          :page-sizes="[20, 50, 100]"
          layout="total, sizes, prev, pager, next"
          size="small"
          class="asset-page__pager"
          @current-change="reload"
          @size-change="reload"
        />
      </el-tab-pane>

      <el-tab-pane label="导出产物" name="export">
        <div class="asset-page__toolbar">
          <el-button size="small" :loading="exportLoading" @click="loadExports">刷新</el-button>
          <span class="asset-page__hint">
            导出文件按月份归档，过期后由清理任务删除；下载走 API-610，不经 nginx 静态目录。
          </span>
        </div>

        <el-table :data="exportRows" v-loading="exportLoading" size="small" border>
          <el-table-column prop="exportId" label="ID" width="80" />
          <el-table-column prop="fileName" label="文件名" min-width="240" show-overflow-tooltip />
          <el-table-column prop="exportType" label="类型" width="110" />
          <el-table-column label="大小" width="110">
            <template #default="{ row }">{{ sizeText(row.fileSize) }}</template>
          </el-table-column>
          <el-table-column prop="createBy" label="导出人" width="120" />
          <el-table-column prop="createTime" label="导出时间" width="170" />
          <el-table-column label="操作" width="110" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" size="small" @click="onDownload(row)">下载</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup name="GisAsset">
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { listAssetPage, delAsset, downloadExport } from '@/api/gis/asset'
import { listExportRecord } from '@/api/gis/print'

/** 当前页签 */
const tab = ref('upload')
/** 上传资产行 */
const rows = ref([])
/** 导出产物行 */
const exportRows = ref([])
/** 加载态 */
const loading = ref(false)
const exportLoading = ref(false)
/** 总条数 */
const total = ref(0)

/** 查询条件 */
const query = reactive({
  assetName: '',
  assetType: '',
  pageNum: 1,
  pageSize: 20
})

/** 资产类型选项（与 UploadService 的推断值对齐） */
const assetTypes = [
  { value: 'SHP', label: 'SHP 矢量' },
  { value: 'CAD', label: 'CAD 图纸' },
  { value: 'ORTHO', label: '正射影像' },
  { value: 'IFC', label: 'BIM 模型' },
  { value: 'OSGB', label: '倾斜摄影' },
  { value: 'OTHER', label: '其他' }
]

/**
 * 类型展示文案。
 *
 * @param {string} t 类型码
 * @returns {string} 文案
 */
function typeText(t) {
  const hit = assetTypes.find((x) => x.value === t)
  return hit ? hit.label : (t || "—")
}

/**
 * 文件大小展示。
 *
 * @param {number} bytes 字节数
 * @returns {string} 文案
 */
function sizeText(bytes) {
  if (!bytes && bytes !== 0) return "—"
  const units = ["B", "KB", "MB", "GB", "TB"]
  let v = Number(bytes)
  let i = 0
  while (v >= 1024 && i < units.length - 1) {
    v /= 1024
    i += 1
  }
  return v.toFixed(i === 0 ? 0 : 1) + " " + units[i]
}

/** 加载上传资产 */
async function reload() {
  loading.value = true
  try {
    const res = await listAssetPage(query)
    const data = res.data || res
    rows.value = data.rows || []
    total.value = data.total || 0
  } catch (e) {
    ElMessage.error("资产加载失败：" + (e?.response?.data?.msg || e?.message || ""))
    rows.value = []
  } finally {
    loading.value = false
  }
}

/** 加载导出产物 */
async function loadExports() {
  exportLoading.value = true
  try {
    const res = await listExportRecord({ pageNum: 1, pageSize: 100 })
    const data = res.data || res
    exportRows.value = data.rows || []
  } catch (e) {
    ElMessage.error("导出产物加载失败：" + (e?.response?.data?.msg || e?.message || ""))
    exportRows.value = []
  } finally {
    exportLoading.value = false
  }
}

/**
 * 删除资产（逻辑删除）。
 *
 * @param {object} row 资产行
 */
async function onRemove(row) {
  try {
    await ElMessageBox.confirm(
      "确认删除资产「" + row.assetName + "」？\n\n" +
        "这是逻辑删除：物理文件由清理任务按引用计数回收，已被图层引用的文件不会立即消失。",
      "删除资产",
      { type: "warning" }
    )
    await delAsset(row.assetId)
    ElMessage.success("已标记删除")
    await reload()
  } catch (e) {
    if (e !== "cancel") ElMessage.error(e?.response?.data?.msg || "删除失败")
  }
}

/**
 * 下载导出产物。
 *
 * @param {object} row 导出记录行
 */
async function onDownload(row) {
  try {
    const blob = await downloadExport(row.exportId)
    const url = window.URL.createObjectURL(new Blob([blob]))
    const a = document.createElement("a")
    a.href = url
    a.download = row.fileName || ("export-" + row.exportId)
    document.body.appendChild(a)
    a.click()
    document.body.removeChild(a)
    window.URL.revokeObjectURL(url)
  } catch (e) {
    ElMessage.error("下载失败：" + (e?.message || "文件可能已被清理"))
  }
}

onMounted(() => {
  void reload()
})
</script>

<style lang="scss" scoped>
.asset-page {
  padding: 16px;

  &__toolbar {
    display: flex;
    align-items: center;
    gap: 8px;
    margin-bottom: 12px;
  }

  &__hint {
    color: #909399;
    font-size: 12px;
  }

  &__pager {
    margin-top: 12px;
  }
}
</style>