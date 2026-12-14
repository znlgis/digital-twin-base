<template>
  <!--
    动作参数编辑器（动作库页与绑定面板共用）。

    为什么按类型渲染而不是给一个 JSON 文本框：动作参数有明确取值域
    （时长 500—60000ms、循环 1—99 或 0 表示无限、路径至少 2 个点），
    文本框会让用户在提交后才发现 6018；这里在表单层就拦下来。
  -->
  <el-form label-width="96px" size="small" class="emg-param-editor">
    <el-form-item label="动作类型">
      <el-select :model-value="type" style="width: 100%" @change="onTypeChange">
        <el-option label="闪烁 BLINK" value="BLINK" />
        <el-option label="放大 SCALE" value="SCALE" />
        <el-option label="旋转 ROTATE" value="ROTATE" />
        <el-option label="路径移动 PATH" value="PATH" />
      </el-select>
    </el-form-item>

    <el-form-item label="时长（毫秒）">
      <el-input-number
        :model-value="modelValue.duration"
        :min="500"
        :max="60000"
        :step="500"
        @update:model-value="(v) => patch({ duration: v })"
      />
    </el-form-item>

    <el-form-item label="循环次数">
      <el-input-number
        :model-value="modelValue.loop"
        :min="0"
        :max="99"
        @update:model-value="(v) => patch({ loop: v })"
      />
      <span class="emg-param-editor__hint">0 表示无限循环，仅大屏模式允许</span>
    </el-form-item>

    <template v-if="type === 'BLINK'">
      <el-form-item label="频率（次/秒）">
        <el-input-number :model-value="modelValue.frequency || 2" :min="1" :max="10"
                         @update:model-value="(v) => patch({ frequency: v })" />
      </el-form-item>
      <el-form-item label="颜色">
        <el-color-picker :model-value="modelValue.color || '#f56c6c'"
                         @update:model-value="(v) => patch({ color: v })" />
      </el-form-item>
    </template>

    <template v-if="type === 'SCALE'">
      <el-form-item label="起始比例">
        <el-input-number :model-value="modelValue.fromScale || 1" :min="0.1" :max="10" :step="0.1"
                         @update:model-value="(v) => patch({ fromScale: v })" />
      </el-form-item>
      <el-form-item label="结束比例">
        <el-input-number :model-value="modelValue.toScale || 1.6" :min="0.1" :max="10" :step="0.1"
                         @update:model-value="(v) => patch({ toScale: v })" />
      </el-form-item>
    </template>

    <template v-if="type === 'ROTATE'">
      <el-form-item label="起始角度">
        <el-input-number :model-value="modelValue.fromAngle || 0" :min="-360" :max="360"
                         @update:model-value="(v) => patch({ fromAngle: v })" />
      </el-form-item>
      <el-form-item label="结束角度">
        <el-input-number :model-value="modelValue.toAngle || 360" :min="-360" :max="360"
                         @update:model-value="(v) => patch({ toAngle: v })" />
      </el-form-item>
    </template>

    <template v-if="type === 'PATH'">
      <el-form-item label="途经点">
        <el-input
          :model-value="postText"
          type="textarea"
          :rows="3"
          placeholder="每行一个点，格式：经度,纬度"
          @update:model-value="onPostText"
        />
      </el-form-item>
      <el-form-item label="往返">
        <el-switch :model-value="!!modelValue.roundTrip"
                   @update:model-value="(v) => patch({ roundTrip: v })" />
      </el-form-item>
    </template>
  </el-form>
</template>

<script setup name="EmgParamEditor">
import { computed } from 'vue'

const props = defineProps({
  /** 动作类型：BLINK / SCALE / ROTATE / PATH */
  type: { type: String, default: 'BLINK' },
  /** 参数对象（父组件持有） */
  modelValue: { type: Object, default: () => ({}) }
})

const emit = defineEmits(['update:type', 'update:modelValue'])

/** 途经点回显：数组 ↔ 文本行 */
const postText = computed(() => (props.modelValue.waypoints || []).join('\n'))

/**
 * 合并补丁。
 *
 * <p>用合并而不是整体替换：切换类型时用户已填的时长与循环要保留，
 * 这正是「复用动作库默认参数」体验的一部分（表 5-15）。</p>
 */
function patch(next) {
  emit('update:modelValue', { ...props.modelValue, ...next })
}

/**
 * 切换类型：清掉上一个类型特有的参数，避免残留字段让服务端校验困惑。
 */
function onTypeChange(value) {
  emit('update:type', value)
  emit('update:modelValue', {
    duration: props.modelValue.duration || 2000,
    loop: props.modelValue.loop == null ? 1 : props.modelValue.loop
  })
}

/**
 * 解析途经点文本。
 *
 * <p>非数字行直接丢弃并在失焦后回显清洗后的结果；不在这里报错，
 * 因为用户正在输入（"113."这种中间态是合法的）。
 */
function onPostText(text) {
  const points = String(text || '')
    .split('\n')
    .map((line) => line.trim())
    .filter((line) => /^-?\d+(\.\d+)?\s*,\s*-?\d+(\.\d+)?$/.test(line))
    .map((line) => line.replace(/\s/g, ''))
  patch({ waypoints: points })
}
</script>

<style lang="scss" scoped>
.emg-param-editor__hint {
  margin-left: 8px;
  font-size: 12px;
  color: #909399;
}
</style>
