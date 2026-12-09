<template>
  <!--
    文件上传对话框（P112-113）

    依据：详细设计 §6.6（分片上传）与 §9.4（上传校验链）。
    交互：拖拽/选择文件 → 自动判断单次或分片 → 显示进度 → 返回 assetId。

    约束：
      1. 只做上传与进度展示，解析/上图由调用方拿到 assetId 后自行发起；
      2. 错误文案直接展示后端返回的 msg（后端已按 §14.1 映射业务码）；
      3. 上传中禁止关闭对话框，避免任务丢失。
  -->
  <el-dialog
    :model-value="visible"
    title="上传数据文件"
    width="560px"
    :close-on-click-modal="!uploading"
    :show-close="!uploading"
    @update:model-value="(v) => emit('update:visible', v)"
  >
    <el-upload
      drag
      :auto-upload="false"
      :show-file-list="false"
      :disabled="uploading"
      :on-change="onFileChange"
      multiple
    >
      <el-icon class="el-icon--upload"><upload-filled /></el-icon>
      <div class="el-upload__text">
        拖拽文件到此处，或 <em>点击选择</em>
      </div>
      <template #tip>
        <div class="upload-tip">
          支持 SHP(zip)、DXF、GeoTIFF、IFC 等；单文件 ≤ 2GB。
          超过 20MB 自动分片上传。
        </div>
      </template>
    </el-upload>

    <!-- 上传队列 -->
    <div v-if="items.length" class="upload-list">
      <div v-for="(it, idx) in items" :key="idx" class="upload-item">
        <div class="upload-item__head">
          <span class="upload-item__name" :title="it.name">{{ it.name }}</span>
          <el-tag :type="tagType(it.status)" size="small">{{ statusText(it.status) }}</el-tag>
        </div>
        <el-progress
          :percentage="it.progress"
          :status="it.status === 'error' ? 'exception' : (it.status === 'done' ? 'success' : undefined)"
          :stroke-width="10"
        />
        <div v-if="it.stage" class="upload-item__stage">{{ it.stage }}</div>
        <div v-if="it.error" class="upload-item__error">{{ it.error }}</div>
      </div>
    </div>

    <template #footer>
      <el-button @click="close" :disabled="uploading">关闭</el-button>
      <el-button type="primary" :loading="uploading" @click="startAll" :disabled="!pendingCount">
        开始上传（{{ pendingCount }}）
      </el-button>
    </template>
  </el-dialog>
</template>

<script setup name="UploadDialog">
import { ref, computed } from 'vue'
import { ElMessage } from 'element-plus'
import { UploadFilled } from '@element-plus/icons-vue'
import { useUploader } from '@/composables/useUploader'

const props = defineProps({
  visible: { type: Boolean, default: false },
  /** 资产类型提示（可选）：SHP / CAD / ORTHO / IFC */
  assetType: { type: String, default: '' }
})

const emit = defineEmits(['update:visible', 'uploaded'])

const { uploading, progress, stage, upload } = useUploader()

/** 上传队列 */
const items = ref([])

const pendingCount = computed(() => items.value.filter((i) => i.status === 'pending').length)

/**
 * 选择文件后入队（不立即上传，由用户点"开始上传"）。
 *
 * @param {object} file el-upload 的文件对象
 */
function onFileChange(file) {
  const raw = file.raw || file
  if (!raw) return
  items.value.push({
    name: raw.name,
    raw,
    status: 'pending',
    progress: 0,
    stage: '',
    error: ''
  })
}

/**
 * 依次上传队列中的所有待上传文件。
 */
async function startAll() {
  const queue = items.value.filter((i) => i.status === 'pending')
  if (!queue.length) return
  for (const item of queue) {
    item.status = 'uploading'
    // 每项复用同一个 uploader 实例，通过监视 composable 的响应式状态同步进度
    const sync = window.setInterval(() => {
      item.progress = progress.value
      item.stage = stage.value
    }, 200)
    try {
      const result = await upload(item.raw, { assetType: props.assetType })
      item.status = 'done'
      item.progress = 100
      item.stage = '完成'
      emit('uploaded', result)
    } catch (e) {
      item.status = 'error'
      // 后端已按 §14.1 返回业务码与中文文案，直接展示
      item.error = e?.response?.data?.msg || e?.message || '上传失败'
      ElMessage.error(item.name + '：' + item.error)
    } finally {
      window.clearInterval(sync)
    }
  }
}

/**
 * 进度标签类型。
 *
 * @param {string} status 状态
 * @returns {string} el-tag type
 */
function tagType(status) {
  return { pending: 'info', uploading: 'warning', done: 'success', error: 'danger' }[status] || 'info'
}

/**
 * 状态文案。
 *
 * @param {string} status 状态
 * @returns {string} 文案
 */
function statusText(status) {
  return { pending: '待上传', uploading: '上传中', done: '已完成', error: '失败' }[status] || status
}

function close() {
  if (uploading.value) return
  emit('update:visible', false)
  // 保留已完成项，清空失败与待上传项
  items.value = items.value.filter((i) => i.status === 'done')
}
</script>

<style lang="scss" scoped>
.upload-tip {
  margin-top: 8px;
  font-size: 12px;
  color: #909399;
}

.upload-list {
  margin-top: 16px;
  max-height: 280px;
  overflow-y: auto;
}

.upload-item {
  padding: 10px 0;
  border-bottom: 1px solid #f0f2f5;

  &:last-child {
    border-bottom: 0;
  }

  &__head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    margin-bottom: 6px;
  }

  &__name {
    font-size: 13px;
    color: #303133;
    max-width: 380px;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  &__stage {
    margin-top: 4px;
    font-size: 12px;
    color: #909399;
  }

  &__error {
    margin-top: 4px;
    font-size: 12px;
    color: #f56c6c;
  }
}
</style>
