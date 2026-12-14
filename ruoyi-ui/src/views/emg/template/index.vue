<template>
  <!--
    模板管理（§7.5 表 7-6 /emg/template；§5.7 F7-09、§5.10 F7-13/F7-14）。

    三类模板共用一页三页签：它们的管理动作都是「列表 + 编辑 + 预览」，
    拆成三个路由会让符号管理员在配置一次事件时来回切三次页面；
    同时保留各自独立的新增/保存接口（E602 / E606 / E608），不做一个通用 save。
  -->
  <div class="emg-template-page">
    <el-card shadow="never">
      <el-tabs v-model="activeTab">
        <!-- ============================ 事件模板 ============================ -->
        <el-tab-pane label="事件模板" name="room">
          <div class="emg-template-page__bar">
            <el-button v-hasPermi="['emg:template:add']" size="small" type="primary"
                       @click="openRoomEditor(null)">新建模板</el-button>
            <el-button size="small" @click="loadRoom" :loading="loading">刷新</el-button>
          </div>
          <el-table :data="roomTemplates" v-loading="loading" size="small" border>
            <el-table-column prop="templateName" label="模板名称" min-width="160" show-overflow-tooltip />
            <el-table-column prop="eventType" label="事件类型" width="110">
              <template #default="{ row }">{{ eventTypeLabel(row.eventType) }}</template>
            </el-table-column>
            <el-table-column label="图标分类" min-width="180" show-overflow-tooltip>
              <template #default="{ row }">{{ categoryName(row.iconCategoryId) || '—' }}</template>
            </el-table-column>
            <el-table-column label="配色" width="160">
              <template #default="{ row }">
                <span v-for="(color, key) in (row.colorScheme || {})" :key="key"
                      class="emg-template-page__swatch" :style="{ background: color }" :title="key + ' ' + color" />
                <span v-if="!row.colorScheme" class="emg-template-page__muted">—</span>
              </template>
            </el-table-column>
            <el-table-column label="默认" width="66">
              <template #default="{ row }">
                <el-tag v-if="row.isDefault" size="small" type="success">默认</el-tag>
                <span v-else class="emg-template-page__muted">—</span>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="176" fixed="right">
              <template #default="{ row }">
                <el-button v-hasPermi="['emg:template:edit']" link type="primary" size="small"
                           @click="openRoomEditor(row)">编辑</el-button>
                <el-button link type="primary" size="small" @click="previewRoom(row)">预览</el-button>
                <el-button v-hasPermi="['emg:template:remove']" link type="danger" size="small"
                           @click="removeRoom(row)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
          <pagination v-show="roomTotal > 0" :total="roomTotal"
                      v-model:page="roomQuery.pageNum" v-model:limit="roomQuery.pageSize"
                      @pagination="loadRoom" />
        </el-tab-pane>

        <!-- ============================ 文本模板 ============================ -->
        <el-tab-pane label="文本模板" name="text">
          <div class="emg-template-page__bar">
            <el-button v-hasPermi="['emg:template:add']" size="small" type="primary"
                       @click="openTextEditor(null)">新建文本模板</el-button>
            <el-button size="small" @click="loadText" :loading="loading">刷新</el-button>
          </div>
          <el-row :gutter="12">
            <el-col :span="14">
              <el-table :data="textTemplates" v-loading="loading" size="small" border>
                <el-table-column prop="tplName" label="名称" min-width="140" show-overflow-tooltip />
                <el-table-column label="类型" width="92">
                  <template #default="{ row }">{{ textTypeLabel(row.textType) }}</template>
                </el-table-column>
                <el-table-column label="样式" min-width="150">
                  <template #default="{ row }">
                    {{ row.fontFamily }} {{ row.fontSize }}px / {{ row.fontColor }}
                  </template>
                </el-table-column>
                <el-table-column label="操作" width="140" fixed="right">
                  <template #default="{ row }">
                    <el-button v-hasPermi="['emg:template:edit']" link type="primary" size="small"
                               @click="openTextEditor(row)">编辑</el-button>
                    <el-button link type="primary" size="small" @click="selectText(row)">预览</el-button>
                  </template>
                </el-table-column>
              </el-table>
              <pagination v-show="textTotal > 0" :total="textTotal"
                          v-model:page="textQuery.pageNum" v-model:limit="textQuery.pageSize"
                          @pagination="loadText" />
            </el-col>
            <el-col :span="10">
              <div class="emg-template-page__section-head">样式预览（1:1）</div>
              <div class="emg-template-page__canvas">
                <span :style="previewTextStyle">{{ textPreview.content || '示例文字预览' }}</span>
              </div>
            </el-col>
          </el-row>
        </el-tab-pane>

        <!-- ============================ 卡片模板 ============================ -->
        <el-tab-pane label="卡片模板" name="card">
          <div class="emg-template-page__bar">
            <el-button v-hasPermi="['emg:template:add']" size="small" type="primary"
                       @click="openCardEditor(null)">新建卡片模板</el-button>
            <el-button size="small" @click="loadCard" :loading="loading">刷新</el-button>
          </div>
          <el-row :gutter="12">
            <el-col :span="14">
              <el-table :data="cardTemplates" v-loading="loading" size="small" border>
                <el-table-column prop="tplName" label="模板名称" min-width="140" show-overflow-tooltip />
                <el-table-column prop="eventType" label="事件类型" width="104">
                  <template #default="{ row }">{{ eventTypeLabel(row.eventType) }}</template>
                </el-table-column>
                <el-table-column label="字段数" width="76">
                  <template #default="{ row }">{{ (row.fields || []).length }}</template>
                </el-table-column>
                <el-table-column label="操作" width="140" fixed="right">
                  <template #default="{ row }">
                    <el-button v-hasPermi="['emg:template:edit']" link type="primary" size="small"
                               @click="openCardEditor(row)">编辑</el-button>
                    <el-button link type="primary" size="small" @click="selectCard(row)">预览</el-button>
                  </template>
                </el-table-column>
              </el-table>
              <pagination v-show="cardTotal > 0" :total="cardTotal"
                          v-model:page="cardQuery.pageNum" v-model:limit="cardQuery.pageSize"
                          @pagination="loadCard" />
            </el-col>
            <el-col :span="10">
              <div class="emg-template-page__section-head">卡片预览（320×400）</div>
              <div class="emg-template-page__card">
                <div class="emg-template-page__card-title">{{ cardPreview.tplName || '信息卡片' }}</div>
                <div class="emg-template-page__card-body">
                  <div v-for="(field, index) in cardPreview.fields || []" :key="index" class="emg-template-page__card-row">
                    <span class="emg-template-page__muted">{{ field.displayName }}</span>
                    <span>{{ field.sample || '—' }}</span>
                  </div>
                  <el-empty v-if="!(cardPreview.fields || []).length" description="尚未配置字段" :image-size="48" />
                </div>
                <div class="emg-template-page__card-footer">
                  <span class="emg-template-page__muted">跳转模板：{{ cardPreview.jumpUrlTpl || '未配置' }}</span>
                </div>
              </div>
            </el-col>
          </el-row>
        </el-tab-pane>
      </el-tabs>
    </el-card>

    <!-- 事件模板编辑 -->
    <el-dialog v-model="roomVisible" :title="roomForm.id ? '编辑事件模板' : '新建事件模板'" width="620px">
      <el-form label-width="104px" size="small">
        <el-form-item label="模板名称" required>
          <el-input v-model="roomForm.templateName" maxlength="80" />
        </el-form-item>
        <el-form-item label="事件类型" required>
          <el-select v-model="roomForm.eventType" style="width: 100%">
            <el-option v-for="item in eventTypes" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="图标分类">
          <!-- 数据模型是单分类（iconCategoryId），不是多选：详设「勾选常用分类」在实现上取主分类 -->
          <el-tree-select
            v-model="roomForm.iconCategoryId"
            :data="iconCatalogTree"
            :props="{ label: 'categoryName', children: 'children', value: 'categoryId' }"
            check-strictly
            clearable
            style="width: 100%"
            placeholder="选择默认展开的图标分类"
          />
        </el-form-item>
        <el-form-item label="图层结构">
          <el-input v-model="roomForm.layerSchemaText" type="textarea" :rows="4"
                    placeholder='JSON，如 {"groups":[{"name":"处置力量","visible":true}]}' />
        </el-form-item>
        <el-form-item label="配色">
          <div class="emg-template-page__colors">
            <label>主色 <el-color-picker v-model="roomForm.colorScheme.primary" /></label>
            <label>辅色 <el-color-picker v-model="roomForm.colorScheme.secondary" /></label>
            <label>底色 <el-color-picker v-model="roomForm.colorScheme.label" /></label>
          </div>
        </el-form-item>
        <el-form-item label="设为默认">
          <el-switch v-model="roomForm.isDefault" />
          <span class="emg-template-page__muted">同事件类型只允许一个默认模板</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="roomVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitRoom">保存</el-button>
      </template>
    </el-dialog>

    <!-- 文本模板编辑 -->
    <el-dialog v-model="textVisible" :title="textForm.textId ? '编辑文本模板' : '新建文本模板'" width="760px">
      <el-row :gutter="16">
        <el-col :span="13">
          <el-form label-width="92px" size="small">
            <el-form-item label="名称" required>
              <el-input v-model="textForm.tplName" maxlength="60" />
            </el-form-item>
            <el-form-item label="文本类型">
              <el-select v-model="textForm.textType" style="width: 100%">
                <el-option label="标题 TITLE" value="TITLE" />
                <el-option label="说明 NOTE" value="NOTE" />
                <el-option label="标注 LABEL" value="LABEL" />
                <el-option label="图名 MAPNAME" value="MAPNAME" />
              </el-select>
            </el-form-item>
            <el-form-item label="字体">
              <el-select v-model="textForm.fontFamily" style="width: 100%">
                <el-option v-for="item in fonts" :key="item" :label="item" :value="item" />
              </el-select>
            </el-form-item>
            <el-form-item label="字号">
              <el-input-number v-model="textForm.fontSize" :min="8" :max="72" />
            </el-form-item>
            <el-form-item label="文字颜色">
              <el-color-picker v-model="textForm.fontColor" />
            </el-form-item>
            <el-form-item label="边框">
              <el-select v-model="textForm.borderStyle" style="width: 100%">
                <el-option label="实线" value="solid" />
                <el-option label="虚线" value="dashed" />
                <el-option label="无" value="none" />
              </el-select>
            </el-form-item>
            <el-form-item label="背景色">
              <el-color-picker v-model="textForm.bgColor" show-alpha />
            </el-form-item>
            <el-form-item label="背景透明度">
              <el-slider v-model="textForm.bgAlpha" :min="0" :max="100" show-input />
            </el-form-item>
            <el-form-item label="对齐">
              <el-radio-group v-model="textForm.align">
                <el-radio value="left">左</el-radio>
                <el-radio value="center">中</el-radio>
                <el-radio value="right">右</el-radio>
              </el-radio-group>
            </el-form-item>
            <el-form-item label="示例文字">
              <el-input v-model="textForm.sample" maxlength="60" />
            </el-form-item>
          </el-form>
        </el-col>
        <el-col :span="11">
          <div class="emg-template-page__section-head">实时预览</div>
          <div class="emg-template-page__canvas">
            <span :style="editorTextStyle">{{ textForm.sample || '示例文字预览' }}</span>
          </div>
        </el-col>
      </el-row>
      <template #footer>
        <el-button @click="textVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitText">保存</el-button>
      </template>
    </el-dialog>

    <!-- 卡片模板编辑 -->
    <el-dialog v-model="cardVisible" :title="cardForm.cardTplId ? '编辑卡片模板' : '新建卡片模板'" width="760px">
      <el-row :gutter="16">
        <el-col :span="13">
          <el-form label-width="92px" size="small">
            <el-form-item label="名称" required>
              <el-input v-model="cardForm.tplName" maxlength="60" />
            </el-form-item>
            <el-form-item label="事件类型">
              <el-select v-model="cardForm.eventType" style="width: 100%" clearable>
                <el-option v-for="item in eventTypes" :key="item.value" :label="item.label" :value="item.value" />
              </el-select>
            </el-form-item>
            <el-form-item label="跳转模板">
              <el-input v-model="cardForm.jumpUrlTpl" placeholder="/emg/scheme/{schemeId} 或 https://…" />
            </el-form-item>
          </el-form>
          <div class="emg-template-page__section-head">
            字段（最多 12 个）
            <el-button size="small" @click="addField">添加字段</el-button>
          </div>
          <el-table :data="cardForm.fields" size="small" border>
            <el-table-column label="显示名" width="110">
              <template #default="{ row }"><el-input v-model="row.displayName" size="small" maxlength="12" /></template>
            </el-table-column>
            <el-table-column label="字段编码" width="120">
              <template #default="{ row }"><el-input v-model="row.code" size="small" /></template>
            </el-table-column>
            <el-table-column label="来源" width="130">
              <template #default="{ row }">
                <el-select v-model="row.source" size="small">
                  <el-option label="图形属性" value="PLOT" />
                  <el-option label="平台要素属性" value="FEATURE" />
                </el-select>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="64">
              <template #default="{ $index }">
                <el-button link type="danger" size="small" @click="cardForm.fields.splice($index, 1)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-col>
        <el-col :span="11">
          <div class="emg-template-page__section-head">字段预览</div>
          <div class="emg-template-page__card">
            <div class="emg-template-page__card-title">{{ cardForm.tplName || '信息卡片' }}</div>
            <div class="emg-template-page__card-body">
              <div v-for="(field, index) in cardForm.fields" :key="index" class="emg-template-page__card-row">
                <span class="emg-template-page__muted">{{ field.displayName || '字段' + (index + 1) }}</span>
                <span>{{ field.sample || '—' }}</span>
              </div>
              <el-empty v-if="!cardForm.fields.length" description="尚未配置字段" :image-size="48" />
            </div>
            <div class="emg-template-page__card-footer">
              <span class="emg-template-page__muted">跳转模板：{{ cardForm.jumpUrlTpl || '未配置' }}</span>
            </div>
          </div>
        </el-col>
      </el-row>
      <template #footer>
        <el-button @click="cardVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitCard">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="EmgTemplate">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  listRoomTemplate, addRoomTemplate, updateRoomTemplate, delRoomTemplate,
  listTextTemplate, saveTextTemplate, listCardTemplate, saveCardTemplate,
  previewTemplateApply
} from '@/api/emg/template'
import { listIconCatalogTree } from '@/api/emg/icon'

const activeTab = ref('room')
const loading = ref(false)
const saving = ref(false)

const eventTypes = [
  { value: 'FIRE', label: '火灾' },
  { value: 'RESCUE', label: '救援' },
  { value: 'FLOOD', label: '防汛' },
  { value: 'ACCIDENT', label: '事故灾难' },
  { value: 'SECURITY', label: '安保维稳' },
  { value: 'DRILL', label: '演练' }
]

/** 字体受限集合：跨端渲染一致性要求（§5.10 表 5-16） */
const fonts = ['SimHei', 'Microsoft YaHei', 'SimSun', 'KaiTi', 'Arial']

function eventTypeLabel(value) {
  const hit = eventTypes.find((item) => item.value === value)
  return hit ? hit.label : (value || '—')
}

function textTypeLabel(value) {
  return { TITLE: '标题', NOTE: '说明', LABEL: '标注', MAPNAME: '图名' }[value] || value || '—'
}

/* ------------------------------ 事件模板 ------------------------------ */
const roomTemplates = ref([])
const roomTotal = ref(0)
const roomQuery = reactive({ pageNum: 1, pageSize: 20 })
const roomVisible = ref(false)
const roomForm = reactive({
  id: null, templateName: '', eventType: 'FIRE', iconCategoryId: undefined,
  layerSchemaText: '', colorScheme: { primary: '#f56c6c', secondary: '#409eff', label: '#ffffff' },
  isDefault: false
})
const iconCatalogTree = ref([])
/** categoryId → categoryName（列表展示用） */
const iconCategoryNames = ref({})

async function loadRoom() {
  loading.value = true
  try {
    const res = await listRoomTemplate(roomQuery)
    roomTemplates.value = res.data?.rows || []
    roomTotal.value = res.data?.total || 0
  } catch (e) {
    roomTemplates.value = []
  } finally {
    loading.value = false
  }
}

async function loadIconCatalogs() {
  try {
    const res = await listIconCatalogTree()
    iconCatalogTree.value = res.data || []
    const names = {}
    const walk = (nodes) => {
      for (const node of nodes || []) {
        names[node.categoryId] = node.categoryName
        walk(node.children)
      }
    }
    walk(iconCatalogTree.value)
    iconCategoryNames.value = names
  } catch (e) {
    iconCatalogTree.value = []
    iconCategoryNames.value = {}
  }
}

/** 分类 ID → 名称 */
function categoryName(id) {
  return id == null ? '' : (iconCategoryNames.value[id] || ('分类 ' + id))
}

function openRoomEditor(row) {
  Object.assign(roomForm, {
    id: row ? (row.templateId || row.id) : null,
    templateName: row?.templateName || '',
    eventType: row?.eventType || 'FIRE',
    iconCategoryId: row?.iconCategoryId ?? undefined,
    layerSchemaText: row?.layerSchema ? JSON.stringify(row.layerSchema, null, 2) : '',
    colorScheme: {
      primary: row?.colorScheme?.primary || '#f56c6c',
      secondary: row?.colorScheme?.secondary || '#409eff',
      label: row?.colorScheme?.label || '#ffffff'
    },
    isDefault: !!row?.isDefault
  })
  roomVisible.value = true
}

/** 解析图层结构 JSON：格式错误时明确提示，不静默丢弃 */
function parseLayerSchema() {
  const text = String(roomForm.layerSchemaText || '').trim()
  if (!text) return {}
  try {
    return JSON.parse(text)
  } catch (e) {
    ElMessage.error('图层结构不是合法 JSON：' + e.message)
    return null
  }
}

async function submitRoom() {
  if (!roomForm.templateName) {
    ElMessage.warning('请填写模板名称')
    return
  }
  const layerSchema = parseLayerSchema()
  if (layerSchema === null) return
  saving.value = true
  try {
    const payload = {
      templateId: roomForm.id || undefined,
      templateName: roomForm.templateName,
      eventType: roomForm.eventType,
      iconCategoryId: roomForm.iconCategoryId,
      layerSchema,
      colorScheme: roomForm.colorScheme,
      isDefault: roomForm.isDefault
    }
    if (roomForm.id) {
      await updateRoomTemplate(roomForm.id, payload)
    } else {
      await addRoomTemplate(payload)
    }
    ElMessage.success('已保存')
    roomVisible.value = false
    await loadRoom()
  } catch (e) {
    // 6023/6024 由拦截器提示
  } finally {
    saving.value = false
  }
}

async function removeRoom(row) {
  try {
    await ElMessageBox.confirm('系统预置模板不可删除，只能停用。确认删除？', '删除模板', { type: 'warning' })
    await delRoomTemplate(row.templateId || row.id)
    ElMessage.success('已删除')
    await loadRoom()
  } catch (e) {
    // 取消
  }
}

/** 应用预览（E610）：展示该模板将加载的分类/图层/配色，不落库 */
async function previewRoom(row) {
  // 预览接口要求 roomNo（用于计算「已存在数量」）；没有房间上下文时先提示，不猜一个房间号
  const roomNo = window.prompt('预览需要房间上下文：请输入房间号')
  if (!roomNo) return
  try {
    const res = await previewTemplateApply(roomNo.trim(), row.templateId || row.id)
    const data = res.data || {}
    ElMessageBox.alert(
      '模板：' + (data.templateName || '') +
        '\n将生成图形：' + (data.plotCount ?? 0) + ' 个（已存在 ' + (data.existingPlotCount ?? 0) + '）' +
        '\n图层分组：' + ((data.layers || []).map((g) => g.name || g.groupName).join('、') || '无') +
        '\n配色：' + JSON.stringify(data.colorScheme || {}),
      '模板预览',
      { customClass: 'emg-template-page__preview-box' }
    )
  } catch (e) {
    // 6119/6111 由拦截器提示
  }
}

/* ------------------------------ 文本模板 ------------------------------ */
const textTemplates = ref([])
const textTotal = ref(0)
const textQuery = reactive({ pageNum: 1, pageSize: 20 })
const textVisible = ref(false)
const textForm = reactive({
  textTplId: null, tplName: '', textType: 'TITLE', fontFamily: 'Microsoft YaHei',
  fontSize: 16, fontColor: '#ffffff', borderStyle: 'solid', bgColor: '#1b6eff',
  bgAlpha: 60, align: 'center', sample: '示例文字'
})
const textPreview = ref({ content: '', style: {} })

async function loadText() {
  loading.value = true
  try {
    const res = await listTextTemplate(textQuery)
    textTemplates.value = res.data?.rows || []
    textTotal.value = res.data?.total || 0
    if (!textPreview.value.content && textTemplates.value.length) {
      selectText(textTemplates.value[0])
    }
  } catch (e) {
    textTemplates.value = []
  } finally {
    loading.value = false
  }
}

/** 由模板字段生成 CSS：预览与落图必须用同一套字段，否则「预览与实际不一致」（ACB-17） */
function styleOf(tpl) {
  if (!tpl) return {}
  const alpha = tpl.bgAlpha == null ? 1 : Number(tpl.bgAlpha) / 100
  return {
    fontFamily: tpl.fontFamily || 'Microsoft YaHei',
    fontSize: (tpl.fontSize || 16) + 'px',
    color: tpl.fontColor || '#333',
    border: (tpl.borderStyle || 'none') === 'none' ? 'none' : '1px ' + tpl.borderStyle + ' currentColor',
    background: hexToRgba(tpl.bgColor || '#ffffff', alpha),
    textAlign: tpl.align || 'center',
    padding: '6px 10px',
    display: 'inline-block'
  }
}

/** 十六进制转 rgba：背景透明度 0—100 是独立字段，不能靠 CSS opacity（会连文字一起透明） */
function hexToRgba(hex, alpha) {
  const value = String(hex || '#ffffff').replace('#', '')
  if (value.length !== 6) return 'rgba(255,255,255,' + alpha + ')'
  const r = parseInt(value.slice(0, 2), 16)
  const g = parseInt(value.slice(2, 4), 16)
  const b = parseInt(value.slice(4, 6), 16)
  return 'rgba(' + r + ',' + g + ',' + b + ',' + alpha + ')'
}

const previewTextStyle = computed(() => textPreview.value.style || {})
const editorTextStyle = computed(() => styleOf(textForm))

function selectText(row) {
  textPreview.value = { content: row.sample || row.tplName || '示例文字预览', style: styleOf(row) }
}

function openTextEditor(row) {
  Object.assign(textForm, {
    textTplId: row ? (row.textTplId ?? null) : null,
    tplName: row?.tplName || '',
    textType: row?.textType || 'TITLE',
    fontFamily: row?.fontFamily || 'Microsoft YaHei',
    fontSize: row?.fontSize || 16,
    fontColor: row?.fontColor || '#ffffff',
    borderStyle: row?.borderStyle || 'solid',
    bgColor: row?.bgColor || '#1b6eff',
    bgAlpha: row?.bgAlpha == null ? 60 : row.bgAlpha,
    align: row?.align || 'center',
    sample: row?.sample || '示例文字'
  })
  textVisible.value = true
}

async function submitText() {
  if (!textForm.tplName) {
    ElMessage.warning('请填写模板名称')
    return
  }
  saving.value = true
  try {
    await saveTextTemplate({ ...textForm })
    ElMessage.success('已保存')
    textVisible.value = false
    await loadText()
  } catch (e) {
    // 6024 由拦截器提示
  } finally {
    saving.value = false
  }
}

/* ------------------------------ 卡片模板 ------------------------------ */
const cardTemplates = ref([])
const cardTotal = ref(0)
const cardQuery = reactive({ pageNum: 1, pageSize: 20 })
const cardVisible = ref(false)
const cardForm = reactive({ cardTplId: null, tplName: '', eventType: 'FIRE', jumpUrlTpl: '', fields: [] })
const cardPreview = ref({ tplName: '', fields: [], jumpUrlTpl: '' })

async function loadCard() {
  loading.value = true
  try {
    const res = await listCardTemplate(cardQuery)
    cardTemplates.value = res.data?.rows || []
    cardTotal.value = res.data?.total || 0
    if (!cardPreview.value.fields.length && cardTemplates.value.length) {
      selectCard(cardTemplates.value[0])
    }
  } catch (e) {
    cardTemplates.value = []
  } finally {
    loading.value = false
  }
}

function selectCard(row) {
  cardPreview.value = {
    tplName: row.tplName,
    fields: row.fields || [],
    jumpUrlTpl: row.jumpUrlTpl
  }
}

function openCardEditor(row) {
  Object.assign(cardForm, {
    cardTplId: row ? (row.cardTplId ?? null) : null,
    tplName: row?.tplName || '',
    eventType: row?.eventType || 'FIRE',
    jumpUrlTpl: row?.jumpUrlTpl || '',
    fields: (row?.fields || []).map((field) => ({ ...field }))
  })
  cardVisible.value = true
}

function addField() {
  if (cardForm.fields.length >= 12) {
    ElMessage.warning('字段最多 12 个')
    return
  }
  cardForm.fields.push({ displayName: '', code: '', source: 'PLOT', sample: '' })
}

/** 跳转地址安全校验：禁止 javascript: 伪协议（§5.10 关键规则） */
function validJumpUrl(url) {
  const value = String(url || '').trim()
  if (!value) return true
  if (/^javascript:/i.test(value)) return false
  return value.startsWith('/') || /^https:\/\//i.test(value)
}

async function submitCard() {
  if (!cardForm.tplName) {
    ElMessage.warning('请填写模板名称')
    return
  }
  if (!validJumpUrl(cardForm.jumpUrlTpl)) {
    ElMessage.warning('跳转地址必须为站内相对路径或以 https:// 开头')
    return
  }
  const invalid = cardForm.fields.find((field) => !field.displayName || !field.code)
  if (invalid) {
    ElMessage.warning('每个字段都需要显示名与字段编码')
    return
  }
  saving.value = true
  try {
    await saveCardTemplate({ ...cardForm })
    ElMessage.success('已保存')
    cardVisible.value = false
    await loadCard()
  } catch (e) {
    // 6024 由拦截器提示
  } finally {
    saving.value = false
  }
}

onMounted(() => {
  loadIconCatalogs()
  loadRoom()
  loadText()
  loadCard()
})
</script>

<style lang="scss" scoped>
.emg-template-page {
  padding: 12px;

  &__bar {
    display: flex;
    align-items: center;
    gap: 8px;
    margin-bottom: 8px;
  }

  &__section-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    font-weight: 600;
    margin: 8px 0;
  }

  &__muted {
    color: #909399;
    font-size: 12px;
    margin-left: 8px;
  }

  &__swatch {
    display: inline-block;
    width: 18px;
    height: 18px;
    border-radius: 4px;
    margin-right: 4px;
    border: 1px solid var(--el-border-color);
  }

  &__colors {
    display: flex;
    gap: 18px;
    align-items: center;
  }

  &__canvas {
    border: 1px dashed var(--el-border-color);
    border-radius: 6px;
    min-height: 160px;
    display: flex;
    align-items: center;
    justify-content: center;
    background: #2b3a4a;
    padding: 16px;
  }

  &__card {
    width: 320px;
    height: 400px;
    border: 1px solid var(--el-border-color);
    border-radius: 8px;
    display: flex;
    flex-direction: column;
    overflow: hidden;
  }

  &__card-title {
    padding: 10px 12px;
    font-weight: 600;
    background: var(--el-fill-color-light);
  }

  &__card-body {
    flex: 1;
    overflow-y: auto;
    padding: 8px 12px;
  }

  &__card-row {
    display: flex;
    justify-content: space-between;
    padding: 6px 0;
    border-bottom: 1px dashed var(--el-border-color-lighter);
    font-size: 13px;
  }

  &__card-footer {
    padding: 8px 12px;
    border-top: 1px solid var(--el-border-color-lighter);
  }
}
</style>