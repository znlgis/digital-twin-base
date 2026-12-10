<template>
  <!--
    空间检索（门户版）。

    与管理端 search/index.vue 的差异：
      - 只保留五类「查询」入口：地名、模糊、系统数据、范围、缓冲；
      - 去掉「转图层」（会建表写入，属管理动作），保留导出；
      - 结果定位改走 embed 客户端（bbox / center），不再用无效的 window.postMessage。

    超限语义（重要）：后端命中超过上限时返回 code=2017 且不返回部分结果，
    必须如实提示，不能当成「就这么多」（§9.5 代码 6-11）。
  -->
  <div class="portal-main--scroll search">
    <h2 class="portal-page-title">空间检索</h2>
    <p class="portal-page-desc">按地名、关键词、图层范围或缓冲区查询空间数据，结果可定位到地图。</p>

    <div class="search__layout">
      <section class="portal-card search__form">
        <el-radio-group v-model="type" class="search__types" @change="resetResult">
          <el-radio-button value="place">地名</el-radio-button>
          <el-radio-button value="fuzzy">模糊</el-radio-button>
          <el-radio-button value="business">系统数据</el-radio-button>
          <el-radio-button value="within">范围</el-radio-button>
          <el-radio-button value="buffer">缓冲</el-radio-button>
        </el-radio-group>

        <el-form :model="form" label-width="76px" size="default" class="search__fields">
          <!-- 地名 / 模糊：关键词 -->
          <template v-if="type === 'place' || type === 'fuzzy'">
            <el-form-item label="关键词" required>
              <el-input v-model="form.keyword" placeholder="如：季华路" clearable @keyup.enter="doSearch" />
            </el-form-item>
            <el-form-item v-if="type === 'place'" label="类型">
              <el-select v-model="form.placeType" clearable placeholder="全部" style="width: 100%">
                <el-option label="道路" value="road" />
                <el-option label="地名" value="place" />
              </el-select>
            </el-form-item>
            <el-form-item v-if="type === 'fuzzy'" label="范围">
              <el-select v-model="form.scope" clearable placeholder="全部" style="width: 100%">
                <el-option label="图层" value="layer" />
                <el-option label="要素" value="feature" />
              </el-select>
            </el-form-item>
          </template>

          <!-- 系统数据：主题 + 图层 -->
          <template v-else-if="type === 'business'">
            <el-form-item label="业务主题">
              <el-input v-model="form.theme" placeholder="可留空，表示不限主题" clearable />
            </el-form-item>
            <el-form-item label="图层">
              <el-select v-model="form.layerIds" multiple collapse-tags clearable placeholder="不限图层" style="width: 100%">
                <el-option v-for="l in layerOptions" :key="l.layerId" :label="l.layerName" :value="l.layerId" />
              </el-select>
            </el-form-item>
          </template>

          <!-- 范围检索：WKT -->
          <template v-else-if="type === 'within'">
            <el-form-item label="关系">
              <el-select v-model="form.relation" style="width: 100%">
                <el-option label="相交 (intersects)" value="intersects" />
                <el-option label="包含 (contains)" value="contains" />
                <el-option label="在内 (within)" value="within" />
              </el-select>
            </el-form-item>
            <el-form-item label="范围 WKT">
              <el-input v-model="form.wkt" type="textarea" :rows="5" placeholder="POLYGON((113.0 23.0, ...))" />
            </el-form-item>
            <div class="search__hint">坐标使用 EPSG:4490（CGCS2000 经纬度），与服务端存储坐标系一致。</div>
          </template>

          <!-- 缓冲检索 -->
          <template v-else>
            <el-form-item label="经度" required>
              <el-input-number v-model="form.lon" :precision="6" :step="0.001" :controls="false" style="width: 100%" />
            </el-form-item>
            <el-form-item label="纬度" required>
              <el-input-number v-model="form.lat" :precision="6" :step="0.001" :controls="false" style="width: 100%" />
            </el-form-item>
            <el-form-item label="半径(米)" required>
              <el-input-number v-model="form.radius" :min="1" :max="50000" :step="100" style="width: 100%" />
            </el-form-item>
          </template>

          <el-form-item>
            <el-button type="primary" :loading="loading" @click="doSearch">
              <el-icon><search /></el-icon> 检索
            </el-button>
            <el-button @click="resetAll">重置</el-button>
          </el-form-item>
        </el-form>
      </section>

      <section class="portal-card search__result">
        <div class="search__result-head">
          <span class="search__result-title">
            结果
            <em v-if="resultTotal >= 0">{{ resultTotal }} 条</em>
          </span>
          <div class="search__result-actions">
            <el-button v-if="rows.length" size="small" @click="fitAll">定位全部</el-button>
            <el-button
              v-if="canExport"
              size="small"
              type="primary"
              plain
              :disabled="!rows.length"
              :loading="exporting"
              @click="doExport"
            >导出 CSV</el-button>
          </div>
        </div>

        <el-alert
          v-if="overflowMessage"
          :title="overflowMessage"
          type="warning"
          show-icon
          :closable="false"
          class="search__alert"
        />

        <el-table :data="rows" v-loading="loading" size="small" border height="100%" empty-text="暂无结果">
          <el-table-column type="index" label="#" width="52" />
          <el-table-column
            v-for="col in columns"
            :key="col.prop"
            :prop="col.prop"
            :label="col.label"
            :min-width="col.width || 120"
            show-overflow-tooltip
          />
          <el-table-column label="操作" width="86" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" size="small" @click="locate(row)">定位</el-button>
            </template>
          </el-table-column>
        </el-table>
      </section>
    </div>
  </div>
</template>

<script setup name="PortalSearch">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Search } from '@element-plus/icons-vue'
import { searchPlace, searchFuzzy, searchBusiness, searchWithin, searchBuffer, exportSearch } from '@/api/gis/search'
import { listLayer } from '@/api/gis/layer'
import {
  buildColumns,
  classifySearchError,
  flattenFuzzyGroups,
  rowBbox,
  rowLonLat,
  unionBbox
} from '@/utils/searchResult'
import useUserStore from '@/store/modules/user'

const userStore = useUserStore()
const loading = ref(false)
const exporting = ref(false)
const type = ref('place')
const rows = ref([])
const resultTotal = ref(-1)
const overflowMessage = ref('')
const layerOptions = ref([])
/** 用于导出与定位的原查询条件 */
const lastQuery = ref(null)

const form = reactive({
  keyword: '',
  placeType: '',
  scope: '',
  theme: '',
  layerIds: [],
  relation: 'intersects',
  wkt: 'POLYGON((112.9 22.9,113.3 22.9,113.3 23.2,112.9 23.2,112.9 22.9))',
  lon: 113.1212,
  lat: 23.0241,
  radius: 1000
})

/** 导出按钮按权限串显示（gis:search:export） */
const canExport = computed(() => userStore.permissions.includes('gis:search:export'))

/** 结果列：按首行字段动态生成（纯函数在 utils/searchResult.js） */
const columns = computed(() => buildColumns(rows.value))

/** 清空结果 */
function resetResult() {
  rows.value = []
  resultTotal.value = -1
  overflowMessage.value = ''
  lastQuery.value = null
}

/**
 * 执行检索。
 */
async function doSearch() {
  loading.value = true
  resetResult()
  try {
    if ((type.value === 'place' || type.value === 'fuzzy') && !form.keyword.trim()) {
      ElMessage.warning('请输入关键词')
      return
    }
    if (type.value === 'within' && !form.wkt.trim()) {
      ElMessage.warning('请填写范围 WKT')
      return
    }

    let res
    if (type.value === 'place') {
      res = await searchPlace({ keyword: form.keyword, type: form.placeType || undefined })
      lastQuery.value = { queryType: 'place', query: { keyword: form.keyword, type: form.placeType || undefined } }
      rows.value = (res.data && res.data.items) || []
      resultTotal.value = (res.data && res.data.total) || rows.value.length
    } else if (type.value === 'fuzzy') {
      res = await searchFuzzy({ keyword: form.keyword })
      lastQuery.value = { queryType: 'fuzzy', query: { keyword: form.keyword } }
      // 模糊检索是分组结构：layers / features / assets（拍平逻辑在 utils）
      rows.value = flattenFuzzyGroups(res.data)
      resultTotal.value = rows.value.length
    } else if (type.value === 'business') {
      const body = { theme: form.theme || undefined, conditions: [], layerIds: form.layerIds }
      res = await searchBusiness(body)
      lastQuery.value = { queryType: 'business', query: body }
      rows.value = (res.data && res.data.items) || []
      resultTotal.value = (res.data && res.data.total) || rows.value.length
    } else if (type.value === 'within') {
      const body = { wkt: form.wkt.trim(), relation: form.relation, layerIds: form.layerIds }
      res = await searchWithin(body)
      lastQuery.value = { queryType: 'within', query: body }
      rows.value = (res.data && res.data.items) || []
      resultTotal.value = (res.data && res.data.total) || rows.value.length
    } else {
      const body = { lon: form.lon, lat: form.lat, radius: form.radius, layerIds: form.layerIds }
      res = await searchBuffer(body)
      lastQuery.value = { queryType: 'buffer', query: body }
      rows.value = (res.data && res.data.items) || []
      resultTotal.value = (res.data && res.data.total) || rows.value.length
    }
    if (!rows.value.length) {
      ElMessage.info('没有命中结果，可调整条件后重试')
    }
  } catch (e) {
    // 2017 = 命中超过上限：后端不返回部分结果，必须如实告知（§9.5 代码 6-11）
    const error = classifySearchError(e)
    if (error.overflow) {
      overflowMessage.value = error.message || '命中数量超过上限，请缩小检索范围后重试'
    } else if (error.message) {
      ElMessage.error(error.message)
    }
  } finally {
    loading.value = false
  }
}

/**
 * 把视图指令写到门户与地图页之间约定的会话存储，由地图页消费。
 *
 * 为什么不直接连地图：检索页与地图页是两个路由，iframe 在切换路由时会被卸载；
 * 用 sessionStorage 传一次性视图指令，地图页挂载后读取并执行（消费即删）。
 *
 * @param {object} view 视图参数 { bbox } 或 { center, zoom }
 */
function pushMapCommand(view) {
  sessionStorage.setItem('portal-map-command', JSON.stringify({ ...view, ts: Date.now() }))
}

/**
 * 定位单行结果。
 *
 * @param {object} row 结果行
 */
function locate(row) {
  const bbox = rowBbox(row)
  const ll = rowLonLat(row)
  if (bbox) {
    pushMapCommand({ bbox })
  } else if (ll) {
    pushMapCommand({ center: [ll.lon, ll.lat], zoom: 15 })
  } else {
    ElMessage.warning('该结果没有坐标信息，无法定位')
    return
  }
  ElMessage.success('已发送定位指令，正在打开地图…')
  window.location.href = import.meta.env.BASE_URL + 'map'
}

/**
 * 定位全部结果：取所有行 bbox 的并集。
 */
function fitAll() {
  const bbox = unionBbox(rows.value)
  if (bbox) {
    pushMapCommand({ bbox })
  } else {
    // 没有 bbox 时退化为首个带坐标的行
    const ll = rows.value.map(rowLonLat).find(Boolean)
    if (!ll) {
      ElMessage.warning('结果中没有可用的坐标范围')
      return
    }
    pushMapCommand({ center: [ll.lon, ll.lat], zoom: 12 })
  }
  window.location.href = import.meta.env.BASE_URL + 'map'
}

/**
 * 导出检索结果（CSV）。
 */
async function doExport() {
  if (!lastQuery.value) {
    ElMessage.warning('请先执行检索')
    return
  }
  exporting.value = true
  try {
    const info = await exportSearch({ ...lastQuery.value, format: 'CSV' })
    const data = info.data || {}
    // 后端返回导出记录（含下载地址）或直接给文件名，两种都兼容
    if (data.downloadUrl) {
      window.open(data.downloadUrl, '_blank', 'noopener')
    } else if (data.fileName) {
      ElMessage.success('导出成功：' + data.fileName)
    } else {
      ElMessage.success('导出任务已提交')
    }
  } catch (e) {
    // 超限与其它错误由 request 拦截器统一提示，此处不重复
  } finally {
    exporting.value = false
  }
}

/** 重置全部条件 */
function resetAll() {
  form.keyword = ''
  form.placeType = ''
  form.scope = ''
  form.theme = ''
  form.layerIds = []
  form.relation = 'intersects'
  form.lon = 113.1212
  form.lat = 23.0241
  form.radius = 1000
  resetResult()
}

onMounted(async () => {
  try {
    const res = await listLayer({})
    layerOptions.value = (res.data || []).map(l => ({ layerId: l.layerId, layerName: l.layerName }))
  } catch (e) {
    layerOptions.value = []
  }
})
</script>

<style lang="scss" scoped>
.search {
  max-width: 1320px;
  margin: 0 auto;
}

.search__layout {
  display: grid;
  grid-template-columns: 380px minmax(0, 1fr);
  gap: 16px;
  min-height: calc(100vh - var(--portal-header-height) - 130px);

  @media (max-width: 1100px) {
    grid-template-columns: 1fr;
  }
}

.search__form {
  padding: 16px;
  height: fit-content;
}

.search__types {
  margin-bottom: 16px;
  flex-wrap: wrap;
}

.search__fields {
  :deep(.el-form-item) {
    margin-bottom: 14px;
  }
}

.search__hint {
  margin: -6px 0 12px;
  font-size: 12px;
  color: var(--portal-text-secondary);
  line-height: 1.6;
}

.search__result {
  display: flex;
  flex-direction: column;
  min-height: 0;
  padding: 14px 16px 16px;
}

.search__result-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10px;
}

.search__result-title {
  font-size: 15px;
  font-weight: 600;

  em {
    margin-left: 8px;
    font-style: normal;
    font-size: 13px;
    font-weight: 400;
    color: var(--portal-text-secondary);
  }
}

.search__result-actions {
  display: flex;
  gap: 8px;
}

.search__alert {
  margin-bottom: 10px;
}

:deep(.el-table) {
  flex: 1;
  min-height: 320px;
}
</style>
