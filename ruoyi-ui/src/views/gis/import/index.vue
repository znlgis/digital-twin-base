<template>
  <!--
    数据上图（WBS-P113）

    依据：详细设计 §6.4（API-301/302/303/304/305/306）与 §8.3/§8.4/§8.5 流程。
    职责：上传文件 → 解析元信息 → 用户确认坐标系与目标表 → 提交异步任务 → 轮询进度。

    为什么必须分成「解析」与「导入」两步：
      SHP 与 CAD 的坐标系经常缺失或不可信（无 .prj、DXF 未声明），直接入库会把
      数据落到错误的坐标系里，之后所有空间查询都错。解析步骤把「图层名单、要素数、
      识别到的坐标系」摆给用户看，让他确认或手动指定——这是 AC-03 明确要求的
      「无法识别时给出手动指定入口」。
  -->
  <div class="import-page">
    <el-steps :active="step" simple class="import-page__steps">
      <el-step title="选择文件" />
      <el-step title="解析确认" />
      <el-step title="提交任务" />
    </el-steps>

    <!-- 步骤一：选文件 -->
    <el-card v-show="step === 0" shadow="never" class="import-page__card">
      <el-radio-group v-model="kind" class="import-page__kinds" @change="reset">
        <el-radio-button value="SHP">SHP 矢量</el-radio-button>
        <el-radio-button value="CAD">CAD 图纸</el-radio-button>
        <el-radio-button value="RASTER">正射影像</el-radio-button>
        <el-radio-button value="OSGB">倾斜摄影</el-radio-button>
        <el-radio-button value="BIM">BIM 模型</el-radio-button>
      </el-radio-group>

      <el-upload
        drag
        :auto-upload="false"
        :limit="1"
        :accept="acceptHint"
        :on-change="onFileChange"
        :on-exceed="onExceed"
        class="import-page__upload"
      >
        <el-icon class="el-icon--upload"><upload-filled /></el-icon>
        <div class="el-upload__text">把文件拖到这里，或<em>点击选择</em></div>
        <template #tip>
          <div class="import-page__tip">{{ tipText }}</div>
        </template>
      </el-upload>
    </el-card>

    <!-- 步骤二：解析确认 -->
    <el-card v-show="step === 1" shadow="never" class="import-page__card" v-loading="inspecting">
      <el-alert
        v-if="inspectSrid === null"
        type="warning"
        :closable="false"
        show-icon
        title="未识别到坐标系"
        description="必须手动指定目标坐标系后才能入库。若文件本身带 .prj 但未识别，通常是 .prj 内容不完整。 "
        class="import-page__alert"
      />
      <el-descriptions :column="2" border size="small">
        <el-descriptions-item label="文件名">{{ fileName }}</el-descriptions-item>
        <el-descriptions-item label="识别坐标系">{{ inspectSrid === null ? "未识别" : "EPSG:" + inspectSrid }}</el-descriptions-item>
        <el-descriptions-item v-if="meta.featureCount !== undefined" label="要素数">{{ meta.featureCount }}</el-descriptions-item>
        <el-descriptions-item v-if="meta.entityCount !== undefined" label="实体数">{{ meta.entityCount }}</el-descriptions-item>
        <el-descriptions-item v-if="meta.width !== undefined" label="影像尺寸">
          {{ meta.width }} × {{ meta.height }}
        </el-descriptions-item>
        <el-descriptions-item v-if="meta.bands !== undefined" label="波段数">{{ meta.bands }}</el-descriptions-item>
        <el-descriptions-item v-if="meta.layerName" label="图层名">{{ meta.layerName }}</el-descriptions-item>
        <el-descriptions-item v-if="meta.encoding" label="编码">{{ meta.encoding }}</el-descriptions-item>
      </el-descriptions>

      <el-form :model="form" label-width="120px" class="import-page__form">
        <el-form-item label="目标坐标系" required>
          <el-select v-model="form.srid" placeholder="请选择" style="width: 220px">
            <el-option label="EPSG:4490 CGCS2000 地理坐标（平台默认）" :value="4490" />
            <el-option label="EPSG:4326 WGS84 地理坐标" :value="4326" />
            <el-option label="EPSG:3857 Web 墨卡托" :value="3857" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="needsTable" label="图层编码" required>
          <el-input v-model="form.layerCode" placeholder="如 lyr_road_2024，全局唯一" style="width: 320px" />
        </el-form-item>
        <el-form-item v-if="needsTable" label="物理表名" required>
          <el-input v-model="form.targetTable" placeholder="如 lyr_domain_road" style="width: 320px" />
        </el-form-item>
        <el-form-item v-if="kind === 'SHP'" label="字符集">
          <el-select v-model="form.encoding" clearable placeholder="自动检测" style="width: 220px">
            <el-option label="GBK（国标中文）" value="GBK" />
            <el-option label="UTF-8" value="UTF-8" />
          </el-select>
        </el-form-item>
      </el-form>

      <div class="import-page__actions">
        <el-button @click="step = 0">上一步</el-button>
        <el-button type="primary" :loading="submitting" @click="onSubmit">提交任务</el-button>
      </div>
    </el-card>

    <!-- 步骤三：提交结果 -->
    <el-card v-show="step === 2" shadow="never" class="import-page__card">
      <el-result icon="success" title="任务已提交" :sub-title="'任务 ID：' + taskId">
        <template #extra>
          <el-button type="primary" @click="goTaskCenter">去任务中心看进度</el-button>
          <el-button @click="reset(); step = 0">再传一个</el-button>
        </template>
      </el-result>
    </el-card>
  </div>
</template>

<script setup name="GisImport">
import { ref, reactive, computed } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { UploadFilled } from '@element-plus/icons-vue'
import { uploadFile } from '@/api/gis/upload'
import {
  inspectShp, importShp,
  inspectCad, importCad,
  inspectRaster, processRaster,
  convert3dTiles, convertBim
} from '@/api/gis/import'

const router = useRouter()

/** 当前步骤：0 选文件 / 1 解析确认 / 2 已提交 */
const step = ref(0)
/** 数据类型 */
const kind = ref('SHP')
/** 本地选中的文件 */
const file = ref(null)
/** 上传后的资产 ID */
const assetId = ref(null)
/** 解析结果 */
const meta = ref({})
/** 解析出的坐标系（null 表示未识别） */
const inspectSrid = ref(null)
/** 解析中 */
const inspecting = ref(false)
/** 提交中 */
const submitting = ref(false)
/** 提交后的任务 ID */
const taskId = ref(null)

/** 表单 */
const form = reactive({
  srid: 4490,
  layerCode: '',
  targetTable: '',
  encoding: ''
})

/** 当前文件名 */
const fileName = computed(() => (file.value ? file.value.name : ""))

/** 是否需要填图层编码与物理表（三维转换用 layerCode，二维用 targetTable） */
const needsTable = computed(() => ['SHP', 'CAD'].includes(kind.value))

/** 接受的文件类型 */
const acceptHint = computed(() => ({
  SHP: ".zip,.shp",
  CAD: ".dxf,.dwg",
  RASTER: ".tif,.tiff,.img,.jp2",
  OSGB: ".osgb,.zip",
  BIM: ".ifc"
}[kind.value] || "*"))

/** 上传提示 */
const tipText = computed(() => ({
  SHP: "SHP 请上传 zip 包（含 .shp/.dbf/.shx/.prj/.cpg）；缺 .prj 时需手动指定坐标系。",
  CAD: "支持 DXF 与 DWG。DXF 中文需要 DWGCODEPAGE=ANSI_936 声明，编码错误时请在下一步选 GBK。",
  RASTER: "GeoTIFF 自动识别地理参考；无参考时需先做控制点校正再上图。",
  OSGB: "上传 OSGB 目录压缩包。转换需要部署 3dtiles 转换器，缺失时任务会明确失败。",
  BIM: "上传 IFC 文件。转换需要部署 ifc2gltf，缺失时任务会明确失败。"
}[kind.value] || ""))

/**
 * 重置状态（切换类型或重新上传时）。
 */
function reset() {
  file.value = null
  assetId.value = null
  meta.value = {}
  inspectSrid.value = null
  taskId.value = null
  form.layerCode = ""
  form.targetTable = ""
  form.encoding = ""
  form.srid = 4490
}

/**
 * 选择文件后立刻上传拿 assetId，再解析元信息。
 *
 * @param {object} uploadFileItem el-upload 的文件项
 */
async function onFileChange(uploadFileItem) {
  file.value = uploadFileItem.raw
  try {
    const fd = new FormData()
    fd.append("file", uploadFileItem.raw)
    const res = await uploadFile(fd)
    const data = res.data || res
    assetId.value = data.assetId
    if (!assetId.value) {
      throw new Error("上传未返回 assetId")
    }
    await runInspect(data.storagePath || uploadFileItem.raw.name)
  } catch (e) {
    ElMessage.error("上传或解析失败：" + (e?.response?.data?.msg || e?.message || ""))
    reset()
  }
}

/**
 * 解析元信息。
 *
 * @param {string} srcPath 服务端可读路径
 */
async function runInspect(srcPath) {
  inspecting.value = true
  try {
    const payload = { assetId: assetId.value, srcPath }
    let res
    if (kind.value === "SHP") res = await inspectShp(payload)
    else if (kind.value === "CAD") res = await inspectCad(payload)
    else if (kind.value === "RASTER") res = await inspectRaster(payload)
    else {
      // 三维类型没有 inspect 接口：直接进确认页，由用户填 layerCode
      meta.value = {}
      inspecting.value = false
      step.value = 1
      return
    }
    const data = res.data || res
    meta.value = data || {}
    inspectSrid.value = data && data.srid ? data.srid : null
    if (inspectSrid.value !== null) form.srid = inspectSrid.value
    if (data && data.layerName) form.targetTable = "lyr_" + String(data.layerName).toLowerCase().replace(/[^a-z0-9_]/g, "_")
    step.value = 1
  } catch (e) {
    ElMessage.error("解析失败：" + (e?.response?.data?.msg || e?.message || ""))
  } finally {
    inspecting.value = false
  }
}

/**
 * 提交导入/转换任务。
 */
async function onSubmit() {
  if (form.srid === null || form.srid === undefined) {
    ElMessage.warning("请先指定目标坐标系")
    return
  }
  submitting.value = true
  try {
    const base = { assetId: assetId.value, srcPath: meta.value.srcPath, srid: form.srid }
    let res
    if (kind.value === "SHP") {
      if (!form.targetTable) throw new Error("请填写物理表名")
      res = await importShp({ ...base, targetTable: form.targetTable, layerCode: form.layerCode || form.targetTable, encoding: form.encoding || undefined })
    } else if (kind.value === "CAD") {
      if (!form.targetTable) throw new Error("请填写物理表名")
      res = await importCad({ ...base, targetTable: form.targetTable, layerCode: form.layerCode || form.targetTable })
    } else if (kind.value === "RASTER") {
      if (!form.layerCode) throw new Error("请填写图层编码")
      res = await processRaster({ ...base, layerCode: form.layerCode })
    } else if (kind.value === "OSGB") {
      if (!form.layerCode) throw new Error("请填写图层编码")
      res = await convert3dTiles({ assetId: assetId.value, layerCode: form.layerCode })
    } else {
      if (!form.layerCode) throw new Error("请填写图层编码")
      res = await convertBim({ assetId: assetId.value, layerCode: form.layerCode })
    }
    const data = res.data || res
    taskId.value = data.taskId
    step.value = 2
  } catch (e) {
    ElMessage.error("提交失败：" + (e?.response?.data?.msg || e?.message || ""))
  } finally {
    submitting.value = false
  }
}

/** 跳任务中心 */
function goTaskCenter() {
  router.push("/gis/task")
}

/**
 * 超出文件数限制时替换文件。
 *
 * @param {object} files 新选文件
 */
function onExceed(files) {
  if (files && files.length) {
    void onFileChange({ raw: files[0], name: files[0].name })
  }
}
</script>

<style lang="scss" scoped>
.import-page {
  padding: 16px;

  &__steps {
    margin-bottom: 20px;
  }

  &__card {
    max-width: 860px;
  }

  &__kinds {
    margin-bottom: 16px;
  }

  &__upload {
    margin-bottom: 8px;
  }

  &__tip {
    color: #909399;
    font-size: 12px;
    line-height: 1.6;
  }

  &__alert {
    margin-bottom: 12px;
  }

  &__form {
    margin-top: 20px;
  }

  &__actions {
    margin-top: 16px;
    display: flex;
    justify-content: flex-end;
    gap: 8px;
  }
}
</style>
