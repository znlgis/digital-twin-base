<template>
  <!--
    书签面板：保存/恢复/删除地图视图。viewState 解析与可见性文案在
    utils/bookmarkView.js（纯函数，可单测），本组件只做交互。
  -->
  <div class="bookmark-panel">
    <div class="bookmark-panel__head portal-panel-head">
      <span class="bookmark-panel__title portal-panel-title">书签</span>
      <div>
        <el-button link size="small" type="primary" @click="openSave">保存当前视图</el-button>
        <el-button link size="small" :loading="loading" @click="load">刷新</el-button>
      </div>
    </div>

    <el-scrollbar max-height="360px">
      <div v-for="b in list" :key="b.bookmarkId" class="bookmark-item" @click="restore(b)">
        <div class="bookmark-item__main">
          <div class="bookmark-item__name">{{ b.bookmarkName }}</div>
          <div v-if="b.description" class="bookmark-item__desc">{{ b.description }}</div>
          <div class="bookmark-item__meta">
            <el-tag size="small" :type="scopeTagType(b.scopeType)">{{ scopeText(b.scopeType) }}</el-tag>
            <span>{{ b.createTime }}</span>
          </div>
        </div>
        <el-button link type="danger" size="small" @click.stop="removeBookmark(b)">删除</el-button>
      </div>
      <el-empty v-if="!loading && !list.length" description="暂无书签" :image-size="60" />
    </el-scrollbar>

    <el-dialog v-model="saveVisible" title="保存书签" width="420px" append-to-body>
      <el-form :model="form" label-width="80px" size="small">
        <el-form-item label="名称" required>
          <el-input v-model="form.bookmarkName" placeholder="如：季华路风险段" />
        </el-form-item>
        <el-form-item label="描述">
          <el-input v-model="form.description" type="textarea" :rows="2" />
        </el-form-item>
        <el-form-item label="可见性">
          <el-select v-model="form.scopeType" style="width: 100%">
            <el-option label="私有（仅自己）" value="0" />
            <el-option label="部门可见" value="1" />
            <el-option label="公开" value="2" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="saveVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="doSave">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="PortalBookmarkPanel">
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { listBookmark, addBookmark, delBookmark } from '@/api/gis/bookmark'
import { hasUsableView, parseViewState, scopeTagType, scopeText, toViewStatePayload } from '@/utils/bookmarkView'

const props = defineProps({
  /** MapFrame 暴露的 embed 客户端 */
  embedClient: { type: Object, default: null }
})

const loading = ref(false)
const saving = ref(false)
const list = ref([])
const saveVisible = ref(false)
const form = ref({ bookmarkName: '', description: '', scopeType: '0' })

/** 拉取书签（后端按当前用户可见性过滤） */
async function load() {
  loading.value = true
  try {
    const res = await listBookmark({ pageNum: 1, pageSize: 100 })
    list.value = (res.data || res).rows || []
  } catch (e) {
    ElMessage.error('书签加载失败：' + (e?.response?.data?.msg || e?.message || ''))
    list.value = []
  } finally {
    loading.value = false
  }
}

/** 打开保存对话框 */
function openSave() {
  form.value = { bookmarkName: '', description: '', scopeType: '0' }
  saveVisible.value = true
}

/** 保存书签：从 embed 读当前视图 */
async function doSave() {
  if (!form.value.bookmarkName.trim()) {
    ElMessage.warning('请输入书签名称')
    return
  }
  saving.value = true
  try {
    const client = props.embedClient
    const viewport = client && typeof client.getViewport === 'function' ? await client.getViewport() : {}
    await addBookmark({
      bookmarkName: form.value.bookmarkName,
      description: form.value.description,
      scopeType: form.value.scopeType,
      viewState: JSON.stringify(toViewStatePayload(viewport))
    })
    ElMessage.success('书签已保存')
    saveVisible.value = false
    await load()
  } catch (e) {
    ElMessage.error('保存失败：' + (e?.response?.data?.msg || e?.message || ''))
  } finally {
    saving.value = false
  }
}

/**
 * 恢复视图。
 *
 * @param {object} bookmark 书签
 */
async function restore(bookmark) {
  const client = props.embedClient
  if (!client || typeof client.setView !== 'function') {
    ElMessage.warning('地图尚未就绪')
    return
  }
  const view = parseViewState(bookmark.viewState)
  if (!hasUsableView(view)) {
    ElMessage.warning('该书的视图状态为空或格式不兼容')
    return
  }
  try {
    await client.setView(view)
  } catch (e) {
    ElMessage.error('恢复视图失败：' + (e?.message || '视图状态格式不正确'))
  }
}

/**
 * 删除书签。
 *
 * @param {object} bookmark 书签
 */
async function removeBookmark(bookmark) {
  try {
    await ElMessageBox.confirm('确认删除书签「' + bookmark.bookmarkName + '」？', '删除书签', { type: 'warning' })
    await delBookmark(bookmark.bookmarkId)
    ElMessage.success('已删除')
    await load()
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') {
      ElMessage.error('删除失败：' + (e?.response?.data?.msg || ''))
    }
  }
}

onMounted(load)
</script>

<style lang="scss" scoped>
.bookmark-panel {
  display: flex;
  flex-direction: column;
  height: 100%;

}

.bookmark-item {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  padding: 10px 6px;
  border-bottom: 1px dashed #eef1f6;
  cursor: pointer;

  &:hover {
    background: #f7f9fc;
  }

  &__main {
    flex: 1;
    min-width: 0;
  }

  &__name {
    font-size: 13px;
    font-weight: 500;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  &__desc {
    margin-top: 4px;
    font-size: 12px;
    color: var(--portal-text-secondary);
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  &__meta {
    margin-top: 6px;
    display: flex;
    align-items: center;
    gap: 8px;
    font-size: 11px;
    color: #9aa7b8;
  }
}
</style>