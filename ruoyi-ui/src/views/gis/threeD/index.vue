<template>
  <!--
    三维图层管理（WBS-P206）

    依据：详细设计 §8.6 步骤 8（元数据登记）、§8.7 表 8-11（BIM 楼层）、
    §12（三维加载失败处置）。

    职责：
      1. 列出三维图层（OSGB / BIM / TERRAIN），展示类型、坐标系、元数据摘要
      2. 加载前做可用性检查（P212），不可用时明确展示原因
      3. BIM 图层展开显示楼层列表
      4. 元数据详情抽屉（中心点/采集时间/精度/版本/锚点）

    设计取舍：
      可用性检查做成显式按钮而非自动全量触发——三维产物可能很大，
      全量检查会拖慢页面；用户点哪个查哪个。
  -->
  <div class="threed-page">
    <el-card shadow="never">
      <template #header>
        <div class="threed-page__header">
          <span>三维图层（{{ layers.length }}）</span>
          <div>
            <el-button size="small" @click="load" :loading="loading">刷新</el-button>
            <el-button size="small" type="primary" @click="checkAll" :loading="checkingAll">
              全部检查可用性
            </el-button>
          </div>
        </div>
      </template>

      <el-table :data="layers" v-loading="loading" size="small" border>
        <el-table-column type="expand">
          <template #default="{ row }">
            <div class="threed-page__expand">
              <!-- BIM 楼层 -->
              <div v-if="row.layerType === 'BIM'" class="threed-page__block">
                <div class="threed-page__block-title">楼层列表</div>
                <div v-if="floorsMap[row.layerId] === undefined" class="threed-page__muted">未加载</div>
                <div v-else-if="!floorsMap[row.layerId].length" class="threed-page__muted">
                  该模型无楼层信息（§8.7 分支 3b：不影响加载）
                </div>
                <el-tag
                  v-for="f in floorsMap[row.layerId]"
                  :key="f.expressId"
                  class="threed-page__floor"
                  size="small"
                >
                  {{ f.name }} ({{ Number(f.elevation || 0).toFixed(1) }}m)
                </el-tag>
                <el-button link size="small" @click="loadFloors(row)">加载楼层</el-button>
              </div>

              <!-- 元数据 -->
              <div class="threed-page__block">
                <div class="threed-page__block-title">元数据</div>
                <el-descriptions :column="3" size="small" border>
                  <el-descriptions-item label="中心点">{{ centerText(row) }}</el-descriptions-item>
                  <el-descriptions-item label="采集时间">{{ metaOf(row).captureTime || '—' }}</el-descriptions-item>
                  <el-descriptions-item label="精度">
                    {{ metaOf(row).accuracy != null ? metaOf(row).accuracy + ' 米' : '—' }}
                  </el-descriptions-item>
                  <el-descriptions-item label="模型版本">{{ metaOf(row).version || '—' }}</el-descriptions-item>
                  <el-descriptions-item label="产物路径">{{ metaOf(row).tilesetPath || '—' }}</el-descriptions-item>
                  <el-descriptions-item label="锚点">
                    {{ anchorText(row) }}
                  </el-descriptions-item>
                </el-descriptions>
              </div>

              <!-- 可用性检查结果 -->
              <div v-if="checkMap[row.layerId]" class="threed-page__block">
                <div class="threed-page__block-title">可用性检查</div>
                <el-alert
                  :type="checkMap[row.layerId].available ? 'success' : 'error'"
                  :closable="false"
                  show-icon
                >
                  <template #title>
                    <span v-if="checkMap[row.layerId].available">
                      可加载：{{ checkMap[row.layerId].tileCount }} 个瓦片，
                      {{ checkMap[row.layerId].contentCount }} 个内容
                    </span>
                    <span v-else>{{ checkMap[row.layerId].reason }}</span>
                  </template>
                  <div v-if="checkMap[row.layerId].errors && checkMap[row.layerId].errors.length">
                    <div v-for="(e, i) in checkMap[row.layerId].errors" :key="i">· {{ e }}</div>
                  </div>
                </el-alert>
              </div>
            </div>
          </template>
        </el-table-column>

        <el-table-column prop="layerId" label="ID" width="70" />
        <el-table-column prop="layerName" label="图层名称" min-width="160" show-overflow-tooltip />
        <el-table-column prop="layerCode" label="编码" min-width="140" show-overflow-tooltip />
        <el-table-column label="类型" width="100">
          <template #default="{ row }">
            <el-tag size="small" :type="typeTag(row.layerType)">{{ typeText(row.layerType) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="srid" label="坐标系" width="100">
          <template #default="{ row }">EPSG:{{ row.srid }}</template>
        </el-table-column>
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag size="small" :type="row.status === '0' ? 'success' : 'info'">
              {{ row.status === '0' ? '正常' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="可用性" width="120">
          <template #default="{ row }">
            <span v-if="checkMap[row.layerId] === undefined" class="threed-page__muted">未检查</span>
            <el-tag v-else-if="checkMap[row.layerId].available" size="small" type="success">可用</el-tag>
            <el-tag v-else size="small" type="danger">不可用</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="150" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="checkOne(row)" :loading="checkingId === row.layerId">
              检查
            </el-button>
            <el-button link type="primary" size="small" @click="openInMap(row)">加载</el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-empty v-if="!loading && !layers.length" description="暂无三维图层" :image-size="80" />
    </el-card>
  </div>
</template>

<script setup name="GisThreeDLayer">
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { list3DLayers, checkTileset, listFloors } from '@/api/gis/threeD'

const loading = ref(false)
const checkingAll = ref(false)
const checkingId = ref(null)
const layers = ref([])
/** layerId -> 检查结果 */
const checkMap = ref({})
/** layerId -> 楼层列表 */
const floorsMap = ref({})

/**
 * 加载三维图层列表。
 */
async function load() {
  loading.value = true
  try {
    const res = await list3DLayers()
    layers.value = res.data || res || []
  } catch (e) {
    ElMessage.error('三维图层加载失败：' + (e?.response?.data?.msg || e?.message || ''))
    layers.value = []
  } finally {
    loading.value = false
  }
}

/**
 * 检查单个图层可用性（P212）。
 *
 * @param {object} row 图层
 */
async function checkOne(row) {
  if (!row.layerCode) {
    ElMessage.warning('该图层缺少编码，无法检查')
    return
  }
  checkingId.value = row.layerId
  try {
    const res = await checkTileset(row.layerCode)
    const d = res.data || res
    checkMap.value = { ...checkMap.value, [row.layerId]: d }
  } catch (e) {
    ElMessage.error('检查失败：' + (e?.response?.data?.msg || e?.message || ''))
  } finally {
    checkingId.value = null
  }
}

/**
 * 全部检查。
 */
async function checkAll() {
  if (!layers.value.length) return
  checkingAll.value = true
  try {
    for (const row of layers.value) {
      if (row.layerCode) {
        await checkOne(row)
      }
    }
  } finally {
    checkingAll.value = false
  }
}

/**
 * 加载 BIM 楼层。
 *
 * @param {object} row 图层
 */
async function loadFloors(row) {
  try {
    const res = await listFloors(row.layerId)
    const d = res.data || res || []
    floorsMap.value = { ...floorsMap.value, [row.layerId]: d }
    if (!d.length) {
      ElMessage.info('该模型无楼层信息（不影响加载）')
    }
  } catch (e) {
    ElMessage.error('楼层加载失败：' + (e?.response?.data?.msg || e?.message || ''))
  }
}

/**
 * 在地图中加载三维图层。
 *
 * <p>加载前先检查可用性——3D Tiles 失败最典型的故障是"白屏无提示"，
 * 提前检查能把原因直接说清楚。</p>
 *
 * @param {object} row 图层
 */
async function openInMap(row) {
  if (checkMap.value[row.layerId] && !checkMap.value[row.layerId].available) {
    await ElMessageBox.alert(
      checkMap.value[row.layerId].reason || '该图层产物不可用',
      '无法加载',
      { type: 'error' }
    )
    return
  }
  // 通过消息通知地图宿主加载（§7.4 GM_LAYER_LOAD 的宿主侧等价动作）
  const url = '/3dtiles/' + row.layerCode + '/tileset.json'
  window.postMessage(
    { v: 1, type: 'GS_LAYER_LOCATE', ts: Date.now(), payload: { layerId: row.layerId, serviceUrl: url, engine: 'cesium' } },
    '*'
  )
  ElMessage.success('已请求地图加载：' + url)
}

/**
 * 取元数据对象。
 *
 * @param {object} row 图层
 * @returns {object} 元数据
 */
function metaOf(row) {
  if (!row.meta) return {}
  return typeof row.meta === 'string' ? JSON.parse(row.meta) : row.meta
}

/**
 * 中心点文案。
 *
 * @param {object} row 图层
 * @returns {string} 文案
 */
function centerText(row) {
  const c = metaOf(row).center
  if (!c || !c.length) return '—'
  return c.map((v) => Number(v).toFixed(5)).join(', ')
}

/**
 * 锚点文案。
 *
 * @param {object} row 图层
 * @returns {string} 文案
 */
function anchorText(row) {
  const a = metaOf(row).anchor
  if (!a) return '—'
  const parts = []
  if (a.longitude != null) parts.push('经度 ' + Number(a.longitude).toFixed(5))
  if (a.latitude != null) parts.push('纬度 ' + Number(a.latitude).toFixed(5))
  if (a.height != null) parts.push('高程 ' + a.height + 'm')
  if (a.rotation != null) parts.push('旋转 ' + a.rotation + '°')
  return parts.length ? parts.join(' / ') : '—'
}

/**
 * 类型标签颜色。
 *
 * @param {string} t 类型
 * @returns {string} el-tag type
 */
function typeTag(t) {
  return { OSGB: 'primary', BIM: 'success', TERRAIN: 'warning' }[t] || 'info'
}

/**
 * 类型文案。
 *
 * @param {string} t 类型
 * @returns {string} 文案
 */
function typeText(t) {
  return { OSGB: '倾斜摄影', BIM: 'BIM 模型', TERRAIN: '地形' }[t] || t
}

onMounted(() => {
  void load()
})
</script>

<style lang="scss" scoped>
.threed-page {
  padding: 16px;

  &__header {
    display: flex;
    align-items: center;
    justify-content: space-between;
  }

  &__expand {
    padding: 8px 24px 12px;
    background: #fafafa;
  }

  &__block {
    margin-bottom: 12px;

    &:last-child {
      margin-bottom: 0;
    }
  }

  &__block-title {
    margin-bottom: 6px;
    font-size: 12px;
    font-weight: 600;
    color: #606266;
  }

  &__muted {
    font-size: 12px;
    color: #c0c4cc;
  }

  &__floor {
    margin: 0 6px 4px 0;
  }
}
</style>
