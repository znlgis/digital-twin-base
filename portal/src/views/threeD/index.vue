<template>
  <!--
    三维浏览（门户版）。

    与管理端 threeD 页的差异：
      - 管理端是「三维图层台账 + 元数据维护」，门户只做浏览与加载；
      - 加载前调用可用性检查（API /gis/3d/layers/{code}/check），
        把「白屏无提示」变成明确原因，这是 §12 的处置要求；
      - 加载动作统一走地图 iframe 的 addData，不在宿主页引三维渲染库。
  -->
  <div class="portal-main--scroll threed">
    <h2 class="portal-page-title">三维浏览</h2>
    <p class="portal-page-desc">查看倾斜摄影、BIM 与地形三维场景；加载失败时会给出明确原因。</p>

    <div class="threed__layout">
      <section class="portal-card threed__list">
        <div class="threed__list-head">
          <span>三维图层（{{ layers.length }}）</span>
          <el-button link type="primary" size="small" :loading="loading" @click="load">刷新</el-button>
        </div>

        <el-empty v-if="!loading && !layers.length" description="暂无可用的三维图层" :image-size="70" />

        <div v-for="l in layers" :key="l.layerId" class="threed__item">
          <div class="threed__item-main">
            <div class="threed__item-title">
              <span>{{ l.layerName }}</span>
              <el-tag size="small" :type="typeTag(l.layerType)">{{ l.layerType }}</el-tag>
            </div>
            <div class="threed__item-meta">
              <span>编码：{{ l.layerCode || '—' }}</span>
              <span v-if="l.crs">坐标系：{{ l.crs }}</span>
            </div>
            <div v-if="checkResult[l.layerId]" class="threed__item-check" :class="checkResult[l.layerId].ok ? 'is-ok' : 'is-bad'">
              {{ checkResult[l.layerId].msg }}
            </div>
          </div>
          <div class="threed__item-actions">
            <el-button size="small" :loading="checking === l.layerId" @click="check(l)">检查</el-button>
            <el-button size="small" type="primary" :loading="loadingId === l.layerId" @click="loadLayer(l)">在地图加载</el-button>
          </div>
        </div>
      </section>

      <section class="portal-card threed__map">
        <MapFrame
          ref="mapRef"
          :src="MAP_SRC"
          :origin="MAP_ORIGIN"
          :initial-view="DEFAULT_VIEW"
          @ready="onMapReady"
          @error="onMapError"
        />
        <div v-if="mapError" class="threed__map-error">{{ mapError }}</div>
      </section>
    </div>
  </div>
</template>

<script setup name="PortalThreeD">
import { onMounted, ref, shallowRef } from 'vue'
import { ElMessage } from 'element-plus'
import MapFrame from '@/components/map/MapFrame.vue'
import { list3DLayers, checkTileset } from '@/api/gis/threeD'
import { MAP_SRC, MAP_ORIGIN, DEFAULT_VIEW } from '@/config'

const mapRef = ref(null)
const embedClient = shallowRef(null)
const layers = ref([])
const loading = ref(false)
const checking = ref(null)
const loadingId = ref(null)
const checkResult = ref({})
const mapError = ref('')

/**
 * 读取三维图层列表。
 */
async function load() {
  loading.value = true
  try {
    const res = await list3DLayers()
    layers.value = res.data || []
  } catch (e) {
    layers.value = []
  } finally {
    loading.value = false
  }
}

/**
 * 地图连接成功。
 *
 * @param {object} client embed 客户端
 */
function onMapReady(client) {
  embedClient.value = client || (mapRef.value && mapRef.value.getClient ? mapRef.value.getClient() : null)
  mapError.value = ''
}

/**
 * 地图连接失败。
 *
 * @param {Error} err 错误
 */
function onMapError(err) {
  mapError.value = '地图应用连接失败：' + ((err && err.message) || '未知原因')
}

/**
 * 三维类型对应的标签色。
 *
 * @param {string} t 类型
 * @returns {string} el-tag type
 */
function typeTag(t) {
  return { OSGB: 'primary', BIM: 'success', TERRAIN: 'warning', TD: 'primary' }[t] || 'info'
}

/**
 * 加载前检查 3D Tiles 可加载性。
 *
 * @param {object} layer 图层
 */
async function check(layer) {
  checking.value = layer.layerId
  try {
    const res = await checkTileset(layer.layerCode)
    const data = res.data || {}
    const ok = data.ok !== false
    checkResult.value = {
      ...checkResult.value,
      [layer.layerId]: { ok, msg: ok ? '校验通过，可加载' : ('不可加载：' + (data.reason || data.msg || '原因未知')) }
    }
  } catch (e) {
    checkResult.value = {
      ...checkResult.value,
      [layer.layerId]: { ok: false, msg: '检查请求失败：' + (e?.response?.data?.msg || e?.message || '') }
    }
  } finally {
    checking.value = null
  }
}

/**
 * 在地图中加载三维图层。
 *
 * @param {object} layer 图层
 */
async function loadLayer(layer) {
  const client = embedClient.value
  if (!client || typeof client.addData !== 'function') {
    ElMessage.warning('地图尚未就绪，请稍候再试')
    return
  }
  loadingId.value = layer.layerId
  try {
    // 3D Tiles 通过 Nginx 静态目录发布：/3dtiles/{layerCode}/tileset.json
    const url = '/3dtiles/' + layer.layerCode + '/tileset.json'
    // AddDataOptions 只认 styleUrl / dataType / fit；3D Tiles 用 dataType 指明格式
    await client.addData(url, { dataType: '3dtiles', fit: true })
    ElMessage.success('已发送加载指令：' + layer.layerName)
  } catch (e) {
    ElMessage.error('加载失败：' + (e?.message || '地图应用未接受该图层'))
  } finally {
    loadingId.value = null
  }
}

onMounted(load)
</script>

<style lang="scss" scoped>
.threed {
  max-width: 1400px;
  margin: 0 auto;
}

.threed__layout {
  display: grid;
  grid-template-columns: 400px minmax(0, 1fr);
  gap: 16px;
  height: calc(100vh - var(--portal-header-height) - 130px);
  min-height: 520px;

  @media (max-width: 1100px) {
    grid-template-columns: 1fr;
    height: auto;
  }
}

.threed__list {
  padding: 14px;
  overflow: auto;
}

.threed__list-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10px;
  font-weight: 600;
  font-size: 14px;
}

.threed__item {
  display: flex;
  gap: 10px;
  justify-content: space-between;
  padding: 12px;
  border: 1px solid var(--portal-border);
  border-radius: 10px;
  margin-bottom: 10px;
}

.threed__item-main {
  min-width: 0;
}

.threed__item-title {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 14px;
  font-weight: 500;
}

.threed__item-meta {
  margin-top: 6px;
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  font-size: 12px;
  color: var(--portal-text-secondary);
}

.threed__item-check {
  margin-top: 8px;
  font-size: 12px;

  &.is-ok {
    color: #1a9c68;
  }

  &.is-bad {
    color: #d63031;
  }
}

.threed__item-actions {
  flex: 0 0 auto;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.threed__map {
  position: relative;
  overflow: hidden;
  padding: 0;
}

.threed__map-error {
  position: absolute;
  bottom: 14px;
  left: 50%;
  transform: translateX(-50%);
  padding: 8px 14px;
  border-radius: 8px;
  background: rgba(255, 255, 255, 0.96);
  border: 1px solid #fbc4c4;
  color: #d63031;
  font-size: 12px;
}
</style>
