<template>
  <!--
    动态属性表单（P3 / §7.3：FeatureForm.vue）

    依据：属性模板 fieldDefs 动态渲染表单。
    fieldDefs 结构：[{key, label, type, required, options, validation, defaultValue}]
    type 取值：string / number / int / bool / date / enum / textarea

    设计取舍：
      1. 校验规则由 fieldDefs.validation 生成，不在前端硬编码业务规则；
      2. 字段类型未知时降级为文本输入并告警（避免整表不可用）；
      3. 提交前做必填与类型校验，服务端仍会二次校验（不信任前端）。
  -->
  <el-form
    ref="formRef"
    :model="formData"
    :rules="rules"
    label-width="110px"
    size="small"
    class="feature-form"
  >
    <el-form-item
      v-for="field in fields"
      :key="field.key"
      :label="field.label || field.key"
      :prop="field.key"
    >
      <!-- 枚举：下拉 -->
      <el-select
        v-if="field.type === 'enum'"
        v-model="formData[field.key]"
        :placeholder="placeholderOf(field)"
        clearable
        style="width: 100%"
      >
        <el-option
          v-for="opt in optionsOf(field)"
          :key="opt.value"
          :label="opt.label"
          :value="opt.value"
        />
      </el-select>

      <!-- 布尔 -->
      <el-switch v-else-if="field.type === 'bool'" v-model="formData[field.key]" />

      <!-- 数值 -->
      <el-input-number
        v-else-if="field.type === 'number' || field.type === 'int'"
        v-model="formData[field.key]"
        :precision="field.type === 'int' ? 0 : (field.precision ?? 2)"
        :placeholder="placeholderOf(field)"
        style="width: 100%"
      />

      <!-- 日期 -->
      <el-date-picker
        v-else-if="field.type === 'date'"
        v-model="formData[field.key]"
        type="date"
        value-format="YYYY-MM-DD"
        :placeholder="placeholderOf(field)"
        style="width: 100%"
      />

      <!-- 长文本 -->
      <el-input
        v-else-if="field.type === 'textarea'"
        v-model="formData[field.key]"
        type="textarea"
        :rows="3"
        :placeholder="placeholderOf(field)"
      />

      <!-- 默认：文本 -->
      <el-input
        v-else
        v-model="formData[field.key]"
        :placeholder="placeholderOf(field)"
        clearable
      />
    </el-form-item>

    <el-empty v-if="!fields.length" description="该图层未绑定属性模板" :image-size="60" />
  </el-form>
</template>

<script setup name="GisFeatureForm">
import { ref, computed, watch } from 'vue'

const props = defineProps({
  /** 字段定义数组（后端 fieldDefs 解析后） */
  fieldDefs: { type: [Array, String], default: () => [] },
  /** 初始值（编辑时传入要素 properties） */
  modelValue: { type: Object, default: () => ({}) }
})

const emit = defineEmits(['update:modelValue', 'change'])

const formRef = ref(null)
const formData = ref({})

/**
 * 解析字段定义（兼容字符串与数组两种入参）。
 */
const fields = computed(() => {
  let defs = props.fieldDefs
  if (typeof defs === 'string') {
    try {
      defs = JSON.parse(defs)
    } catch (e) {
      return []
    }
  }
  if (!Array.isArray(defs)) return []
  return defs.filter((f) => f && f.key)
})

/**
 * 动态校验规则。
 *
 * 规则来源：fieldDefs 的 required 与 validation。
 * 不在前端硬编码业务规则（§7.3 约束）。
 */
const rules = computed(() => {
  const r = {}
  for (const f of fields.value) {
    const list = []
    if (f.required) {
      list.push({
        required: true,
        message: (f.label || f.key) + '不能为空',
        trigger: ['blur', 'change']
      })
    }
    if (f.validation && typeof f.validation === 'object') {
      if (f.validation.pattern) {
        list.push({
          pattern: new RegExp(f.validation.pattern),
          message: f.validation.message || '格式不正确',
          trigger: 'blur'
        })
      }
      if (f.validation.min != null || f.validation.max != null) {
        list.push({
          validator: (rule, value, cb) => {
            if (value == null || value === '') return cb()
            const n = Number(value)
            if (f.validation.min != null && n < f.validation.min) {
              return cb(new Error('不能小于 ' + f.validation.min))
            }
            if (f.validation.max != null && n > f.validation.max) {
              return cb(new Error('不能大于 ' + f.validation.max))
            }
            cb()
          },
          trigger: ['blur', 'change']
        })
      }
    }
    if (list.length) r[f.key] = list
  }
  return r
})

/**
 * 枚举选项归一化（支持 [{value,label}] 与 ["a","b"] 两种写法）。
 *
 * @param field 字段定义
 * @returns {Array} 选项
 */
function optionsOf(field) {
  const opts = field.options || []
  return opts.map((o) => (typeof o === 'object' ? o : { value: o, label: String(o) }))
}

/**
 * 占位文案。
 *
 * @param field 字段定义
 * @returns {string} 占位
 */
function placeholderOf(field) {
  return '请输入' + (field.label || field.key)
}

/**
 * 按 fieldDefs 初始化表单数据（含默认值）。
 *
 * @param source 已有属性
 * @returns {object} 初始化后的表单数据
 */
function initForm(source) {
  const data = {}
  for (const f of fields.value) {
    if (source && source[f.key] !== undefined) {
      data[f.key] = source[f.key]
    } else if (f.defaultValue !== undefined) {
      data[f.key] = f.defaultValue
    } else {
      data[f.key] = f.type === 'bool' ? false : null
    }
  }
  return data
}

watch(
  () => [props.fieldDefs, props.modelValue],
  () => {
    formData.value = initForm(props.modelValue)
  },
  { immediate: true, deep: true }
)

watch(
  formData,
  (v) => {
    emit('update:modelValue', v)
    emit('change', v)
  },
  { deep: true }
)

/**
 * 校验表单。
 *
 * @returns {Promise<boolean>} 是否通过
 */
async function validate() {
  if (!formRef.value) return true
  try {
    await formRef.value.validate()
    return true
  } catch (e) {
    return false
  }
}

/**
 * 获取表单数据。
 *
 * @returns {object} 数据
 */
function getData() {
  return { ...formData.value }
}

defineExpose({ validate, getData, initForm })
</script>

<style lang="scss" scoped>
.feature-form {
  padding: 8px 16px 0 0;
}
</style>
