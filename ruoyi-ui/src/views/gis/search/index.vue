<template>
  <!--
    检索工作台（WBS-P402）

    依据：详细设计 F6-01 ~ F6-08、表 6-7、§9.5。

    职责：七类检索 + 结果列表 + 地图联动 + 导出/转图层。

    设计取舍：
      1. 结果分页在前端做——后端各接口已按表 6-7 的上限截断，
         返回量最大 5000，前端分页足够且避免再开分页接口；
      2. **超限（2017）必须如实提示**：代码 6-11 明确"不返回部分结果，避免误判"，
         前端不能把 2017 静默成空列表；
      3. 地图联动走 postMessage（§7.4 GS_FEATURE_FOCUS），
         不跨 iframe 直接操作 DOM（§7.1 职责边界）。
  -->
  <div class="search-page">
    <el-row :gutter="12">
      <!-- 左：检索条件 -->
      <el-col :span="7">
        <el-card shadow="never">
          <template #header>
            <span>检索类型</span>
          </template>
          <el-radio-group v-model="searchType" class="search-page__types">
            <el-radio-button value="place">地名</el-radio-button>
            <el-radio-button value="fuzzy">模糊</el-radio-button>
            <el-radio-button value="within">范围</el-radio-button>
            <el-radio-button value="buffer">缓冲</el-radio-button>
            <el-radio-button value="business">系统数据</el-radio-button>
          </el-radio-group>

          <!-- 地名 / 模糊：关键词 -->
          <template v-if="searchType === 'place' || searchType === 'fuzzy'">
            <el-form label-width="70px" size="small" class="search-page__form">
              <el-form-item label="关键词">
                <el-input v-model="form.keyword" placeholder="如：季华路" clearable @keyup.enter="doSearch" />
              </el-form-item>
              <el-form-item v-if="searchType === 'place'" label="类型">
                <el-select v-model="form.placeType" clearable placeholder="全部" style="width: 100%">
                  <el-option label="道路" value="road" />
                  <el-option label="地名" value="place" />
                </el-select>
              </el-form-item>
              <el-form-item v-if="searchType === 'place'" label="行政区">
                <el-input v-model="form.adcode" placeholder="如 440604" clearable />
              </el-form-item>
              <el-form-item v-if="searchType === 'fuzzy'" label="范围">
                <el-select v-model="form.scope" clearable placeholder="全部" style="width: 100%">
                  <el-option label="图层" value="layer" />
                  <el-option label="要素" value="feature" />
                  <el-option label="资产" value="asset" />
                </el-select>
              </el-form-item>
            </el-form>
          </template>

          <!-- 范围：WKT -->
          <template v-if="searchType === 'within'">
            <el-form label-width="70px" size="small" class="search-page__form">
              <el-form-item label="范围 WKT">
                <el-input
                  v-model="form.wkt"
                  type="textarea"
                  :rows="4"
                  placeholder="POLYGON((113.0 23.0, 113.2 23.0, 113.2 23.2, 113.0 23.2, 113.0 23.0))"
                />
              </el-form-item>
              <el-form-item label="关系">
                <el-select v-model="form.relation" style="width: 100%">
                  <el-option label="相交 intersects" value="intersects" />
                  <el-option label="包含于 within" value="within" />
                  <el-option label="包含 contains" value="contains" />
                </el-select>
              </el-form-item>
            </el-form>
          </template>

          <!-- 缓冲：中心点 + 半径 -->
          <template v-if="searchType === 'buffer'">
            <el-form label-width="70px" size="small" class="search-page__form">
              <el-form-item label="中心经度">
                <el-input-number v-model="form.lon" :precision="6" :step="0.001" style="width: 100%" />
              </el-form-item>
              <el-form-item label="中心纬度">
                <el-input-number v-model="form.lat" :precision="6" :step="0.001" style="width: 100%" />
              </el-form-item>
              <el-form-item label="半径(米)">
                <el-input-number v-model="form.radius" :min="1" :max="50000" style="width: 100%" />
              </el-form-item>
            </el-form>
          </template>

          <!-- 系统数据：图层选择 -->
          <template v-if="searchType === 'business'">
            <el-form label-width="70px" size="small" class="search-page__form">
              <el-form-item label="图层">
                <el-select v-model="form.layerIds" multiple placeholder="全部矢量图层" style="width: 100%">
                  <el-option
                    v-for="l in layers"
                    :key="l.layerId"
                    :label="l.layerName"
                    :value="l.layerId"
                  />
                </el-select>
              </el-form-item>
            </el-form>
          </template>

          <div class="search-page__actions">
            <el-button type="primary" size="small" :loading="loading" @click="doSearch">
              检索
            </el-button>
            <el-button size="small" @click="reset">重置</el-button>
          </div>

          <!-- 超限提示：必须如实展示（代码 6-11） -->
          <el-alert
            v-if="overflowMessage"
            type="warning"
            :closable="false"
            show-icon
            class="search-page__overflow"
          >
            {{ overflowMessage }}
          </el-alert>
        </el-card>
      </el-col>

      <!-- 右：结果 -->
      <el-col :span="17">
        <el-card shadow="never">
          <template #header>
            <div class="search-page__header">
              <span>检索结果（{{ results.length }} 条{{ groups ? '，分组' : '' }}）</span>
              <div>
                <el-button
                  size="small"
                  :disabled="!results.length"
                  @click="focusOnMap"
                >地图定位</el-button>
                <el-button
                  size="small"
                  :disabled="!results.length"
                  :loading="exporting"
                  @click="doExport"
                >导出</el-button>
                <el-button
                  size="small"
                  type="primary"
                  :disabled="!results.length"
                  @click="openToLayer"
                >转图层</el-button>
              </div>
            </div>
          </template>

          <!-- 模糊检索分组展示 -->
          <template v-if="groups">
            <el-collapse v-model="openGroups">
              <el-collapse-item
                v-for="(items, key) in groups"
                :key="key"
                :title="groupTitle(key) + '（' + items.length + '）'"
                :name="key"
              >
                <el-table :data="items" size="small" border max-height="300">
                  <el-table-column
                    v-for="col in columnsOf(items)"
                    :key="col"
                    :prop="col"
                    :label="col"
                    show-overflow-tooltip
                  />
                </el-table>
              </el-collapse-item>
            </el-collapse>
            <el-empty v-if="!Object.keys(groups).length" description="无结果" :image-size="60" />
          </template>

          <!-- 普通结果列表 -->
          <template v-else>
            <el-table
              :data="pagedResults"
              size="small"
              border
              highlight-current-row
              @row-click="focusRow"
            >
              <el-table-column
                v-for="col in resultColumns"
                :key="col"
                :prop="col"
                :label="col"
                :width="col === 'layerName' ? 120 : undefined"
                show-overflow-tooltip
              />
            </el-table>
            <el-empty v-if="!results.length" description="无结果" :image-size="60" />
            <el-pagination
              v-if="results.length > pageSize"
              v-model:current-page="pageNum"
              :page-size="pageSize"
              :total="results.length"
              layout="prev, pager, next, total"
              class="search-page__pager"
            />
          </template>
        </el-card>
      </el-col>
    </el-row>

    <!-- 转图层对话框 -->
    <el-dialog v-model="toLayerDialog" title="结果转图层" width="420px">
      <el-form :model="toLayerForm" label-width="80px" size="small">
        <el-form-item label="图层名称" required>
          <el-input v-model="toLayerForm.layerName" />
        </el-form-item>
        <el-form-item label="图层编码" required>
          <el-input v-model="toLayerForm.layerCode" placeholder="小写字母数字下划线" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="toLayerDialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="doToLayer">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="GisSearch">
import { ref, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import {
  searchPlace, searchFuzzy, searchWithin, searchBuffer, searchBusiness,
  exportSearch, searchToLayer
} from '@/api/gis/search'
import { listLayer } from '@/api/gis/layer'

/** 检索类型 */
const searchType = ref('place')
const loading = ref(false)
const exporting = ref(false)
const saving = ref(false)

/** 检索表单（按类型复用字段） */
const form = ref({
  keyword: '',
  placeType: '',
  adcode: '',
  scope: '',
  wkt: 'POLYGON((113.0 23.0,113.2 23.0,113.2 23.2,113.0 23.2,113.0 23.0))',
  relation: 'intersects',
  lon: 113.1212,
  lat: 23.0241,
  radius: 1000,
  layerIds: []
})

const layers = ref([])
const results = ref([])
/** 模糊检索的分组结果（layers/features/assets） */
const groups = ref(null)
const openGroups = ref([])
/** 超限提示（代码 6-11：不返回部分结果，需如实告知） */
const overflowMessage = ref('')

const pageNum = ref(1)
const pageSize = 20

/** 转图层对话框 */
const toLayerDialog = ref(false)
const toLayerForm = ref({ layerName: '', layerCode: '' })

/** 当前分页结果 */
const pagedResults = computed(() => {
  const start = (pageNum.value - 1) * pageSize
  return results.value.slice(start, start + pageSize)
})

/** 结果表格列（取前几个有值的键） */
const resultColumns = computed(() => columnsOf(results.value))

/**
 * 从数据中推断表格列（排除几何 WKT 等长字段）。
 *
 * @param {Array} items 数据
 * @returns {Array<string>} 列名
 */
function columnsOf(items) {
  if (!items || !items.length) return []
  const keys = new Set()
  for (const it of items.slice(0, 5)) {
    for (const k of Object.keys(it)) {
      if (k === 'wkt' || k === 'geom') continue
      keys.add(k)
    }
  }
  // 优先展示语义字段，其余字母序
  const priority = ['layerName', 'name', 'feature_uuid', 'featureUuid', 'place_type', 'score', 'layerCode', 'layerId']
  const arr = [...keys]
  arr.sort((a, b) => {
    const ia = priority.indexOf(a)
    const ib = priority.indexOf(b)
    if (ia >= 0 || ib >= 0) return (ia < 0 ? 99 : ia) - (ib < 0 ? 99 : ib)
    return a.localeCompare(b)
  })
  return arr.slice(0, 8)
}

/**
 * 分组标题。
 *
 * @param {string} key 分组键
 * @returns {string} 标题
 */
function groupTitle(key) {
  return { layers: '图层', features: '要素', assets: '资产' }[key] || key
}

/**
 * 执行检索。
 */
async function doSearch() {
  overflowMessage.value = ''
  results.value = []
  groups.value = null
  pageNum.value = 1
  loading.value = true
  try {
    if (searchType.value === 'place') {
      const res = await searchPlace({
        keyword: form.value.keyword,
        type: form.value.placeType || undefined,
        adcode: form.value.adcode || undefined
      })
      const d = res.data || res
      results.value = d.items || []
    } else if (searchType.value === 'fuzzy') {
      const res = await searchFuzzy({
        keyword: form.value.keyword,
        scope: form.value.scope || undefined
      })
      groups.value = res.data || res || {}
      openGroups.value = Object.keys(groups.value)
    } else if (searchType.value === 'within') {
      const res = await searchWithin({
        wkt: form.value.wkt,
        relation: form.value.relation,
        layerIds: form.value.layerIds
      })
      results.value = (res.data || res).items || []
    } else if (searchType.value === 'buffer') {
      const res = await searchBuffer({
        core: { type: 'Point', coordinates: [form.value.lon, form.value.lat] },
        radius: form.value.radius,
        layerIds: form.value.layerIds
      })
      results.value = (res.data || res).items || []
    } else if (searchType.value === 'business') {
      const res = await searchBusiness({
        layerIds: form.value.layerIds,
        conditions: []
      })
      results.value = (res.data || res).items || []
    }
  } catch (e) {
    const code = e?.response?.data?.code
    const msg = e?.response?.data?.msg || e?.message || ''
    if (code === 2017) {
      // 超限：如实展示，不当成"就这么多"
      overflowMessage.value = msg || '结果过多，请缩小范围'
      ElMessage.warning(overflowMessage.value)
    } else if (code === 3002) {
      ElMessage.error('无权访问该图层')
    } else {
      ElMessage.error('检索失败：' + msg)
    }
  } finally {
    loading.value = false
  }
}

/** 重置 */
function reset() {
  form.value = {
    keyword: '', placeType: '', adcode: '', scope: '',
    wkt: 'POLYGON((113.0 23.0,113.2 23.0,113.2 23.2,113.0 23.2,113.0 23.0))',
    relation: 'intersects', lon: 113.1212, lat: 23.0241, radius: 1000, layerIds: []
  }
  results.value = []
  groups.value = null
  overflowMessage.value = ''
}

/**
 * 地图定位（§7.4 GS_FEATURE_FOCUS）。
 *
 * @param {object} [row] 行
 */
function focusRow(row) {
  const ids = (row?.feature_uuid || row?.featureUuid) ? [row.feature_uuid || row.featureUuid] : []
  window.postMessage(
    {
      v: 1,
      type: 'GS_FEATURE_FOCUS',
      ts: Date.now(),
      payload: { layerId: row?.layerId ?? null, featureIds: ids }
    },
    '*'
  )
  ElMessage.success('已请求地图定位')
}

/** 定位全部结果 */
function focusOnMap() {
  if (!results.value.length) return
  const ids = results.value
    .map((r) => r.feature_uuid || r.featureUuid)
    .filter(Boolean)
    .slice(0, 200)
  window.postMessage(
    {
      v: 1,
      type: 'GS_FEATURE_FOCUS',
      ts: Date.now(),
      payload: { layerId: results.value[0]?.layerId ?? null, featureIds: ids }
    },
    '*'
  )
  ElMessage.success(`已请求地图定位 ${ids.length} 个要素`)
}

/** 导出结果（API-708） */
async function doExport() {
  exporting.value = true
  try {
    const { queryType, query } = buildQuery()
    const res = await exportSearch({ queryType, query, format: 'CSV' })
    const d = res.data || res
    ElMessage.success(`已导出 ${d.featureCount} 条到 ${d.relativePath}`)
  } catch (e) {
    ElMessage.error('导出失败：' + (e?.response?.data?.msg || e?.message || ''))
  } finally {
    exporting.value = false
  }
}

/** 打开转图层对话框 */
function openToLayer() {
  toLayerForm.value = { layerName: '', layerCode: '' }
  toLayerDialog.value = true
}

/** 执行转图层（API-709） */
async function doToLayer() {
  const f = toLayerForm.value
  if (!f.layerName || !f.layerCode) {
    ElMessage.warning('名称与编码必填')
    return
  }
  saving.value = true
  try {
    const { queryType, query } = buildQuery()
    const res = await searchToLayer({
      queryType, query,
      layerName: f.layerName,
      layerCode: f.layerCode
    })
    const d = res.data || res
    ElMessage.success(`已生成图层「${d.layerName}」（${d.featureCount} 条，表 ${d.tableName}）`)
    toLayerDialog.value = false
  } catch (e) {
    ElMessage.error('转图层失败：' + (e?.response?.data?.msg || e?.message || ''))
  } finally {
    saving.value = false
  }
}

/**
 * 按当前检索类型构造导出/转图层所需的原查询条件。
 *
 * <p>按原条件重新执行而不是缓存结果——检索数据可能已变化，
 * 缓存会导致导出结果与用户看到的列表不一致。</p>
 *
 * @returns {object} { queryType, query }
 */
function buildQuery() {
  if (searchType.value === 'within') {
    return {
      queryType: 'within',
      query: { wkt: form.value.wkt, relation: form.value.relation, layerIds: form.value.layerIds }
    }
  }
  if (searchType.value === 'buffer') {
    return {
      queryType: 'buffer',
      query: {
        core: { type: 'Point', coordinates: [form.value.lon, form.value.lat] },
        radius: form.value.radius,
        layerIds: form.value.layerIds
      }
    }
  }
  if (searchType.value === 'business') {
    return {
      queryType: 'business',
      query: { theme: null, conditions: [], layerIds: form.value.layerIds }
    }
  }
  return {
    queryType: 'place',
    query: {
      keyword: form.value.keyword,
      type: form.value.placeType || null,
      adcode: form.value.adcode || null
    }
  }
}

/**
 * 加载图层列表（供系统数据检索选择）。
 */
async function loadLayers() {
  try {
    const res = await listLayer({})
    layers.value = res.data || res || []
  } catch (e) {
    layers.value = []
  }
}

onMounted(() => {
  void loadLayers()
})
</script>

<style lang="scss" scoped>
.search-page {
  padding: 16px;

  &__types {
    margin-bottom: 12px;
  }

  &__form {
    margin-top: 8px;
  }

  &__actions {
    margin-top: 12px;
  }

  &__overflow {
    margin-top: 12px;
  }

  &__header {
    display: flex;
    align-items: center;
    justify-content: space-between;
  }

  &__pager {
    margin-top: 12px;
    text-align: right;
  }
}
</style>
