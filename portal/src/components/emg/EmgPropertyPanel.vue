<template>
  <!--
    属性面板（表 7-2 右侧；§7.4 要求「三步内完成录入」）。

    三种状态：未选中（提示）、多选（展示共同操作）、单选（编辑表单）。
    「锁定」时除房主/授权者外禁用所有输入——锁定的语义是阻止他人修改，
    如果面板还能保存，用户会以为是权限系统坏了（§5.5 表 5-6）。
  -->
  <div class="emg-property-panel">
    <div class="emg-property-panel__head">
      <span>属性</span>
      <el-tag v-if="plot?.locked" size="small" type="warning">已锁定</el-tag>
    </div>

    <div v-if="!plot" class="emg-property-panel__empty">未选中图形，点击地图上的图形查看属性</div>

    <template v-else>
      <el-form label-width="78px" size="small" class="emg-property-panel__form">
        <el-form-item label="名称">
          <el-input
            v-model="form.label"
            :disabled="disabled"
            maxlength="40"
            @change="emitSave({ style: { ...plot.style, label: form.label } })"
          />
        </el-form-item>
        <el-form-item label="类型">
          <el-tag size="small">{{ typeLabel(plot.plotType) }}</el-tag>
        </el-form-item>
        <el-form-item label="层级">
          <el-input-number
            v-model="form.zindex"
            :min="0"
            :max="9999"
            :disabled="disabled"
            @change="onZindexChange"
          />
        </el-form-item>
        <el-form-item label="颜色">
          <el-color-picker
            v-model="form.color"
            :disabled="disabled"
            @change="(value) => emitSave({ style: { ...plot.style, color: value } })"
          />
        </el-form-item>
        <el-form-item label="卡片模板">
          <el-input-number v-model="form.cardTplId" :min="1" :controls="false"
                           :disabled="disabled" placeholder="模板 ID"
                           @change="(v) => emitSave({ cardTplId: v || null })" />
        </el-form-item>
        <el-form-item label="可见">
          <el-switch :model-value="plot.visible !== false" :disabled="disabled"
                     @update:model-value="(v) => emit('toggleVisible', plot, v)" />
        </el-form-item>
        <el-form-item label="锁定">
          <el-switch :model-value="!!plot.locked" :disabled="disabled"
                     @update:model-value="(v) => emit('toggleLock', plot, v)" />
        </el-form-item>
      </el-form>

      <div class="emg-property-panel__actions">
        <el-button size="small" @click="emit('openCard', plot)">信息卡片</el-button>
        <el-button size="small" :disabled="disabled" @click="emit('bindAction', plot)">绑定动作</el-button>
        <el-button size="small" type="danger" plain :disabled="disabled"
                   @click="emit('delete', plot)">删除</el-button>
      </div>

      <div v-if="(bindings || []).length" class="emg-property-panel__bindings">
        <div class="emg-property-panel__section">已绑定动作</div>
        <div v-for="binding in bindings" :key="binding.bindId" class="emg-property-panel__binding">
          <span>{{ binding.actionName || ('动作 ' + binding.actionId) }}</span>
          <el-button link type="danger" size="small" @click="emit('unbindAction', plot, binding)">解绑</el-button>
        </div>
      </div>

      <div class="emg-property-panel__meta">
        <div>plotId：{{ plot.plotId }}</div>
        <div>版本：{{ plot.versionNo ?? 1 }}</div>
      </div>
    </template>
  </div>
</template>

<script setup name="EmgPropertyPanel">
import { reactive, watch } from 'vue'
import { ElMessage } from 'element-plus'

const props = defineProps({
  /** 选中图形 */
  plot: { type: Object, default: null },
  /** 选中图形的动作绑定 */
  bindings: { type: Array, default: () => [] },
  /** 只读（VIEW 或回放中，或图形被他人锁定） */
  disabled: { type: Boolean, default: false }
})

const emit = defineEmits(['save', 'toggleVisible', 'toggleLock', 'delete', 'openCard', 'bindAction', 'unbindAction', 'zindexChange'])

const form = reactive({ label: '', zindex: 100, color: '#f56c6c', cardTplId: null })

watch(
  () => props.plot,
  (plot) => {
    if (!plot) return
    form.label = plot.style?.label || plot.style?.text || ''
    form.zindex = Number(plot.zindex ?? 100)
    form.color = plot.style?.color || '#f56c6c'
    form.cardTplId = plot.cardTplId || null
  },
  { immediate: true, deep: true }
)

function typeLabel(type) {
  return { ICON: '图标', LINE: '折线', AREA: '多边形', TEXT: '文本' }[String(type || 'ICON').toUpperCase()] || type
}

function emitSave(patch) {
  if (props.disabled) {
    ElMessage.warning('当前为只读态，无法修改')
    return
  }
  emit('save', patch)
}

/** 层级单独走 E307（批量接口），与属性保存分开：一次拖拽只发一条请求 */
function onZindexChange(value) {
  if (props.disabled) return
  emit('zindexChange', props.plot, value)
}
</script>

<style lang="scss" scoped>
.emg-property-panel {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;

  &__head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    padding: 8px 12px;
    font-weight: 600;
    font-size: 13px;
    border-bottom: 1px solid var(--el-border-color-lighter);
  }

  &__empty {
    padding: 24px 12px;
    color: #909399;
    font-size: 12px;
    text-align: center;
  }

  &__form {
    padding: 10px 12px 0;
  }

  &__actions {
    display: flex;
    gap: 6px;
    padding: 0 12px 10px;
    flex-wrap: wrap;
  }

  &__bindings {
    padding: 0 12px 10px;
  }

  &__section {
    font-size: 12px;
    color: #909399;
    margin-bottom: 4px;
  }

  &__binding {
    display: flex;
    align-items: center;
    justify-content: space-between;
    font-size: 12px;
    padding: 2px 0;
  }

  &__meta {
    margin-top: auto;
    padding: 8px 12px;
    font-size: 11px;
    color: #c0c4cc;
    border-top: 1px solid var(--el-border-color-lighter);
    word-break: break-all;
  }
}
</style>
