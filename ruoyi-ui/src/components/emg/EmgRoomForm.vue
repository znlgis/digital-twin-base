<template>
  <!--
    建房/改房表单抽屉（新版与编辑共用）。

    为什么做成受控组件而不是在页面里内联 v-model：
    「新建抽屉三段式（基础信息 / 模板 / 口令与有效期）」在房间页与监控页都要用，
    内联一份会有两个表单校验分支；这里所有字段由父组件传入，
    组件只负责渲染与本地校验，提交与否由父组件决定（业务组件不直接发请求）。
  -->
  <el-form ref="formRef" :model="modelValue" :rules="rules" label-width="96px" size="small">
    <el-divider content-position="left">基础信息</el-divider>
    <el-form-item label="事件名称" prop="eventName">
      <el-input v-model="form.eventName" maxlength="120" show-word-limit placeholder="如：XX 路火灾处置" />
    </el-form-item>
    <el-form-item label="事件类型" prop="eventType">
      <el-select v-model="form.eventType" style="width: 100%" placeholder="请选择事件类型">
        <el-option v-for="item in eventTypes" :key="item.value" :label="item.label" :value="item.value" />
      </el-select>
    </el-form-item>
    <el-form-item label="行政区划">
      <el-input v-model="form.regionCode" placeholder="6 位或 12 位行政区划码（可空）" />
    </el-form-item>

    <el-divider content-position="left">模板与容量</el-divider>
    <el-form-item label="事件模板">
      <el-select v-model="form.templateId" style="width: 100%" clearable placeholder="不选则使用默认图层结构">
        <el-option v-for="item in templates" :key="item.templateId"
                   :label="item.templateName" :value="item.templateId" />
      </el-select>
    </el-form-item>
    <el-form-item label="成员上限">
      <el-input-number v-model="form.maxMembers" :min="2" :max="50" />
    </el-form-item>

    <el-divider content-position="left">口令与有效期</el-divider>
    <el-form-item label="房间口令" prop="password">
      <el-input v-model="form.password" type="password" show-password
                placeholder="6—32 位且同时含字母与数字（可空）" />
    </el-form-item>
    <el-form-item label="有效期">
      <el-input-number v-model="form.expireHours" :min="1" :max="24" />
      <span class="emg-form__unit">小时</span>
    </el-form-item>
  </el-form>
</template>

<script setup name="EmgRoomForm">
import { computed, reactive, ref, watch } from 'vue'

const props = defineProps({
  /** 表单值（父组件持有，单向流入） */
  modelValue: { type: Object, default: () => ({}) },
  /** 可选的模板列表（由父组件查询，组件不取数） */
  templates: { type: Array, default: () => [] },
  /** 是否编辑态：编辑时不允许改口令（后端 E103 无 password 字段） */
  editing: { type: Boolean, default: false }
})

const emit = defineEmits(['update:modelValue'])

const formRef = ref(null)

/**
 * 事件类型字典。
 *
 * <p>为什么要写死而不读字典表：事件类型直接影响房间号的编码位（§5.2），
 * 类型集合必须与 EmgEventType 枚举一致；写死在这里能让前端在字典表缺失时仍然可用，
 * 而服务端以枚举为最终准绳（传错返回 6101）。</p>
 */
const eventTypes = [
  { value: 'FIRE', label: '火灾' },
  { value: 'RESCUE', label: '救援' },
  { value: 'FLOOD', label: '防汛' },
  { value: 'ACCIDENT', label: '事故灾难' },
  { value: 'SECURITY', label: '安保维稳' },
  { value: 'DRILL', label: '演练' }
]

/** 本地副本：避免直接改 props 对象（Vue 会警告 props 突变） */
const form = reactive({
  eventName: '',
  eventType: '',
  regionCode: '',
  templateId: undefined,
  maxMembers: 50,
  password: '',
  expireHours: 24
})

watch(
  () => props.modelValue,
  (value) => {
    Object.assign(form, {
      eventName: '',
      eventType: '',
      regionCode: '',
      templateId: undefined,
      maxMembers: 50,
      password: '',
      expireHours: 24,
      ...(value || {})
    })
  },
  { immediate: true, deep: true }
)

/** 口令规则与服务端 EmgRoomCreateDto 的 @Pattern 保持一致，避免「本地过、服务端 6101」 */
const passwordRule = (rule, value, callback) => {
  if (!value) {
    callback()
    return
  }
  if (!/^(?=.*[A-Za-z])(?=.*\d)[A-Za-z0-9_@.#$%^&*!?\-]{6,32}$/.test(value)) {
    callback(new Error('口令须为 6—32 位且同时包含字母与数字'))
    return
  }
  callback()
}

const rules = computed(() => ({
  eventName: [
    { required: true, message: '请输入事件名称', trigger: 'blur' },
    { min: 2, max: 120, message: '长度须在 2—120 字之间', trigger: 'blur' }
  ],
  eventType: [{ required: true, message: '请选择事件类型', trigger: 'change' }],
  password: props.editing ? [] : [{ validator: passwordRule, trigger: 'blur' }]
}))

watch(form, () => {
  emit('update:modelValue', { ...form })
})

/**
 * 供父组件在提交前触发一次校验。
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

defineExpose({ validate })
</script>

<style lang="scss" scoped>
.emg-form__unit {
  margin-left: 8px;
  color: #909399;
}
</style>
