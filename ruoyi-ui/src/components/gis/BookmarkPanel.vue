<template>
  <!--
    书签面板（P310 / §6.10）

    职责：保存/恢复地图视图状态。
    后端 API-601~605 已完成，本组件只做交互。

    设计取舍：
      1. 保存时从 embed 读取当前视图状态（center/zoom/pitch/bearing/engine/layers），
         与「地图工程文件」结构保持一致，便于将来直接以工程文件加载；
      2. 恢复时调用 embed.setView，失败回滚不做（视图操作无副作用）；
      3. 私有/部门/公开三级可见性交给后端过滤，前端不做二次裁剪（§7.3.2 原则）。
  -->
  <div class="bookmark-panel">
    <div class="bookmark-panel__head">
      <span class="bookmark-panel__title">书签</span>
      <div>
        <el-button link size="small" type="primary" @click="onSave">保存当前视图</el-button>
        <el-button link size="small" :loading="loading" @click="load">刷新</el-button>
      </div>
    </div>

    <el-scrollbar max-height="360px">
      <div
        v-for="b in list"
        :key="b.bookmarkId"
        class="bookmark-item"
        @click="onRestore(b)"
      >
        <div class="bookmark-item__main">
          <div class="bookmark-item__name">{{ b.bookmarkName }}</div>
          <div v-if="b.description" class="bookmark-item__desc">{{ b.description }}</div>
          <div class="bookmark-item__meta">
            <el-tag size="small" :type="scopeType(b.scopeType)">{{ scopeText(b.scopeType) }}</el-tag>
            <span class="bookmark-item__time">{{ b.createTime }}</span>
          </div>
        </div>
        <el-dropdown trigger="click" @command="(c) => onCommand(c, b)" @click.stop>
          <el-icon class="bookmark-item__more" @click.stop><more-filled /></el-icon>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="restore">恢复视图</el-dropdown-item>
              <el-dropdown-item command="delete" divided>删除</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
      </div>

      <el-empty v-if="!loading && !list.length" description="暂无书签" :image-size="60" />
    </el-scrollbar>

    <!-- 保存对话框 -->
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

<script setup name="GisBookmarkPanel">
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { MoreFilled } from '@element-plus/icons-vue'
import { listBookmark, addBookmark, delBookmark } from '@/api/gis/bookmark'

const props = defineProps({
  /** 地图 embed 客户端（需提供 getViewState / setView） */
  embedClient: { type: Object, default: null }
})

const loading = ref(false)
const saving = ref(false)
const list = ref([])
const saveVisible = ref(false)
const form = ref({ bookmarkName: '', description: '', scopeType: '0' })

/**
 * 加载书签列表。
 */
async function load() {
  loading.value = true
  try {
    const res = await listBookmark({ pageNum: 1, pageSize: 100 })
    const data = res.data || res
    list.value = data.rows || []
  } catch (e) {
    ElMessage.error('书签加载失败：' + (e?.response?.data?.msg || e?.message || ''))
    list.value = []
  } finally {
    loading.value = false
  }
}

/**
 * 打开保存对话框。
 */
function onSave() {
  form.value = { bookmarkName: '', description: '', scopeType: '0' }
  saveVisible.value = true
}

/**
 * 保存书签：从 embed 读取当前视图状态。
 */
async function doSave() {
  if (!form.value.bookmarkName.trim()) {
    ElMessage.warning('请输入书签名称')
    return
  }
  saving.value = true
  try {
    const client = props.embedClient
    let viewState = {}
    if (client && typeof client.getViewState === 'function') {
      viewState = await client.getViewState()
    }
    await addBookmark({
      bookmarkName: form.value.bookmarkName,
      description: form.value.description,
      scopeType: form.value.scopeType,
      viewState: JSON.stringify(viewState || {})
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
 * @param {object} b 书签
 */
async function onRestore(b) {
  const client = props.embedClient
  if (!client || typeof client.setView !== 'function') {
    ElMessage.warning('地图尚未就绪')
    return
  }
  try {
    let vs = b.viewState
    if (typeof vs === 'string') {
      vs = JSON.parse(vs)
    }
    await client.setView(vs)
  } catch (e) {
    ElMessage.error('恢复视图失败：' + (e?.message || '视图状态格式不正确'))
  }
}

/**
 * 删除书签。
 *
 * @param {object} b 书签
 */
async function onDelete(b) {
  try {
    await ElMessageBox.confirm('确认删除书签「' + b.bookmarkName + '」？', '删除书签', { type: 'warning' })
    await delBookmark(b.bookmarkId)
    ElMessage.success('已删除')
    await load()
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') {
      ElMessage.error('删除失败：' + (e?.response?.data?.msg || ''))
    }
  }
}

/**
 * 下拉菜单命令。
 *
 * @param {string} cmd 命令
 * @param {object} b   书签
 */
function onCommand(cmd, b) {
  if (cmd === 'restore') {
    void onRestore(b)
  } else if (cmd === 'delete') {
    void onDelete(b)
  }
}

/**
 * 可见性标签类型。
 *
 * @param {string} s 可见性
 * @returns {string} el-tag type
 */
function scopeType(s) {
  return { '0': 'info', '1': 'warning', '2': 'success' }[s] || 'info'
}

/**
 * 可见性文案。
 *
 * @param {string} s 可见性
 * @returns {string} 文案
 */
function scopeText(s) {
  return { '0': '私有', '1': '部门', '2': '公开' }[s] || '私有'
}

onMounted(() => {
  void load()
})

defineExpose({ load })
</script>

<style lang="scss" scoped>
.bookmark-panel {
  display: flex;
  flex-direction: column;
  height: 100%;

  &__head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    padding: 8px 12px;
    border-bottom: 1px solid #f0f2f5;
  }

  &__title {
    font-size: 13px;
    font-weight: 600;
    color: #303133;
  }
}

.bookmark-item {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  padding: 10px 12px;
  cursor: pointer;
  border-bottom: 1px solid #f5f7fa;

  &:hover {
    background: #f5f7fa;
  }

  &__main {
    flex: 1;
    min-width: 0;
  }

  &__name {
    font-size: 13px;
    color: #303133;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  &__desc {
    margin-top: 2px;
    font-size: 12px;
    color: #909399;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  &__meta {
    display: flex;
    align-items: center;
    gap: 8px;
    margin-top: 6px;
  }

  &__time {
    font-size: 11px;
    color: #c0c4cc;
  }

  &__more {
    color: #909399;
    cursor: pointer;
  }
}
</style>
