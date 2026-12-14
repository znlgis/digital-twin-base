<template>
  <!--
    信息卡片浮层（表 7-2；§5.10 F7-14）。

    卡片尺寸 320×400 起步、内容超长滚动（表 5-17）。
    字段为空时显示占位符而不是空白行：空白行会让用户以为「数据没取到」，
    而占位符说明「该字段本来就没有值」。
  -->
  <div class="emg-card-viewer">
    <div class="emg-card-viewer__mask" @click.self="emit('close')">
      <div class="emg-card-viewer__card">
        <div class="emg-card-viewer__title">
          <span>{{ card?.tplName || '信息卡片' }}</span>
          <el-button link size="small" @click="emit('close')">关闭</el-button>
        </div>

        <div class="emg-card-viewer__body">
          <div v-for="(field, index) in fields" :key="index" class="emg-card-viewer__row">
            <span class="emg-card-viewer__label">{{ field.displayName || field.fieldName || field.label }}</span>
            <span class="emg-card-viewer__value" :class="{ 'is-empty': isEmpty(field) }">
              {{ isEmpty(field) ? '—' : (field.value ?? field.fieldValue ?? field.sample) }}
            </span>
          </div>
          <el-empty v-if="!fields.length" description="模板未配置字段" :image-size="56" />
        </div>

        <div class="emg-card-viewer__footer">
          <span v-if="card?.eventType" class="emg-card-viewer__muted">{{ card.eventType }}</span>
          <el-button
            size="small"
            type="primary"
            :disabled="!safeJump"
            @click="jump"
          >查看详情</el-button>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup name="EmgCardViewer">
import { computed } from 'vue'
import { ElMessage } from 'element-plus'

const props = defineProps({
  /** 卡片数据（E310 出参） */
  card: { type: Object, default: null }
})

const emit = defineEmits(['close'])

const fields = computed(() => props.card?.fields || [])

function isEmpty(field) {
  const value = field?.value ?? field?.fieldValue ?? field?.sample
  return value == null || value === ''
}

/**
 * 跳转地址安全校验（§5.10：禁止 javascript: 伪协议）。
 *
 * <p>用 URL 解析而不是 startsWith('http')：'https://evil' 与 'httpsx://' 都能被朴素判断放过，
 * 而 new URL 会拒绝后者。站内路径必须以单个 / 开头，排除 protocol-relative '//evil'。</p>
 */
const safeJump = computed(() => {
  const url = String(props.card?.jumpUrl || '').trim()
  if (!url) return ''
  if (url.startsWith('/') && !url.startsWith('//')) return url
  try {
    const parsed = new URL(url)
    return parsed.protocol === 'https:' ? parsed.toString() : ''
  } catch (e) {
    return ''
  }
})

function jump() {
  if (!safeJump.value) {
    ElMessage.warning('跳转地址不可用')
    return
  }
  if (safeJump.value.startsWith('https://')) {
    window.open(safeJump.value, '_blank', 'noopener')
  } else {
    window.location.href = safeJump.value
  }
}
</script>

<style lang="scss" scoped>
.emg-card-viewer {
  &__mask {
    position: fixed;
    inset: 0;
    background: rgba(0, 0, 0, 0.45);
    display: flex;
    align-items: center;
    justify-content: center;
    z-index: 3000;
  }

  &__card {
    width: 320px;
    min-height: 400px;
    max-height: 80vh;
    background: #fff;
    border-radius: 10px;
    display: flex;
    flex-direction: column;
    overflow: hidden;
    box-shadow: 0 12px 40px rgba(0, 0, 0, 0.3);
  }

  &__title {
    display: flex;
    align-items: center;
    justify-content: space-between;
    padding: 10px 14px;
    font-weight: 600;
    background: var(--el-fill-color-light);
  }

  &__body {
    flex: 1;
    overflow-y: auto;
    padding: 8px 14px;
  }

  &__row {
    display: flex;
    justify-content: space-between;
    gap: 8px;
    padding: 7px 0;
    border-bottom: 1px dashed var(--el-border-color-lighter);
    font-size: 13px;
  }

  &__label {
    color: #909399;
    flex: 0 0 auto;
  }

  &__value {
    text-align: right;
    word-break: break-all;

    &.is-empty {
      color: #c0c4cc;
    }
  }

  &__footer {
    display: flex;
    align-items: center;
    justify-content: space-between;
    padding: 10px 14px;
    border-top: 1px solid var(--el-border-color-lighter);
  }

  &__muted {
    font-size: 12px;
    color: #909399;
  }
}
</style>