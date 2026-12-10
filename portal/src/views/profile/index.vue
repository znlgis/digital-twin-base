<template>
  <!--
    个人中心（门户版）。

    只保留普通用户需要的两件事：看账号信息、改密码。
    头像上传、部门/角色维护等留在管理端，避免与 RuoYi 的 profile 页面重复。
  -->
  <div class="portal-main--scroll profile">
    <h2 class="portal-page-title">个人中心</h2>
    <p class="portal-page-desc">查看账号信息并修改登录密码。</p>

    <div class="profile__grid">
      <section class="portal-card profile__card">
        <div class="profile__head">
          <el-avatar :size="56" :src="avatar || undefined">{{ avatarText }}</el-avatar>
          <div class="profile__head-text">
            <h3>{{ userStore.nickName || userStore.name }}</h3>
            <p>{{ roleText }}</p>
          </div>
        </div>
        <el-descriptions :column="1" size="small" border class="profile__desc">
          <el-descriptions-item label="账号">{{ userStore.name || '—' }}</el-descriptions-item>
          <el-descriptions-item label="昵称">{{ userStore.nickName || '—' }}</el-descriptions-item>
          <el-descriptions-item label="角色">{{ roleText }}</el-descriptions-item>
          <el-descriptions-item label="可用功能">{{ permText }}</el-descriptions-item>
        </el-descriptions>
      </section>

      <section class="portal-card profile__card">
        <h3 class="profile__section-title">修改密码</h3>
        <el-form ref="pwdRef" :model="pwdForm" :rules="pwdRules" label-width="90px" size="default">
          <el-form-item label="原密码" prop="oldPassword">
            <el-input v-model="pwdForm.oldPassword" type="password" show-password placeholder="请输入原密码" />
          </el-form-item>
          <el-form-item label="新密码" prop="newPassword">
            <el-input v-model="pwdForm.newPassword" type="password" show-password placeholder="8-20 位，建议包含大小写与数字" />
          </el-form-item>
          <el-form-item label="确认密码" prop="confirmPassword">
            <el-input v-model="pwdForm.confirmPassword" type="password" show-password placeholder="请再次输入新密码" />
          </el-form-item>
          <el-form-item>
            <el-button type="primary" :loading="saving" @click="submitPwd">保存</el-button>
            <el-button @click="resetPwdForm">重置</el-button>
          </el-form-item>
        </el-form>
      </section>
    </div>
  </div>
</template>

<script setup name="PortalProfile">
import { computed, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { updateUserPwd } from '@/api/system/user'
import useUserStore from '@/store/modules/user'

const userStore = useUserStore()
const pwdRef = ref(null)
const saving = ref(false)

const avatar = computed(() => {
  const a = userStore.avatar
  return a && (a.startsWith('http') || a.startsWith('/')) ? a : ''
})
const avatarText = computed(() => (userStore.nickName || userStore.name || 'U').slice(0, 1))
const roleText = computed(() => {
  if (userStore.roles.includes('admin')) return '系统管理员'
  if (userStore.roles.includes('gis_viewer')) return '地图用户'
  return (userStore.roles || []).join('、') || '—'
})
const permText = computed(() => {
  const p = userStore.permissions || []
  const labels = []
  if (p.some(k => k.startsWith('gis:search:'))) labels.push('空间检索')
  if (p.includes('gis:bookmark:list')) labels.push('书签')
  if (p.includes('gis:print:export')) labels.push('出图导出')
  if (p.includes('gis:feature:query')) labels.push('要素属性')
  return labels.length ? labels.join(' / ') : '仅地图浏览'
})

const pwdForm = reactive({ oldPassword: '', newPassword: '', confirmPassword: '' })

const validateConfirm = (rule, value, callback) => {
  if (value !== pwdForm.newPassword) {
    callback(new Error('两次输入的密码不一致'))
  } else {
    callback()
  }
}

const pwdRules = {
  oldPassword: [{ required: true, trigger: 'blur', message: '请输入原密码' }],
  newPassword: [
    { required: true, trigger: 'blur', message: '请输入新密码' },
    { min: 8, max: 20, trigger: 'blur', message: '密码长度需为 8-20 位' }
  ],
  confirmPassword: [
    { required: true, trigger: 'blur', message: '请再次输入新密码' },
    { validator: validateConfirm, trigger: 'blur' }
  ]
}

/**
 * 提交改密。
 */
function submitPwd() {
  pwdRef.value.validate(async (valid) => {
    if (!valid) {
      return
    }
    saving.value = true
    try {
      await updateUserPwd(pwdForm.oldPassword, pwdForm.newPassword)
      ElMessage.success('密码修改成功，请重新登录')
      resetPwdForm()
      setTimeout(() => {
        userStore.logOut().finally(() => {
          window.location.href = import.meta.env.BASE_URL + 'login'
        })
      }, 800)
    } catch (e) {
      // 具体错误由请求拦截器提示
    } finally {
      saving.value = false
    }
  })
}

/** 重置表单 */
function resetPwdForm() {
  pwdForm.oldPassword = ''
  pwdForm.newPassword = ''
  pwdForm.confirmPassword = ''
  pwdRef.value && pwdRef.value.clearValidate()
}
</script>

<style lang="scss" scoped>
.profile {
  max-width: 1080px;
  margin: 0 auto;
}

.profile__grid {
  display: grid;
  grid-template-columns: 360px minmax(0, 1fr);
  gap: 16px;
  align-items: start;

  @media (max-width: 960px) {
    grid-template-columns: 1fr;
  }
}

.profile__card {
  padding: 20px;
}

.profile__head {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-bottom: 18px;
}

.profile__head-text {
  min-width: 0;

  h3 {
    margin: 0 0 4px;
    font-size: 17px;
  }

  p {
    margin: 0;
    font-size: 12px;
    color: var(--portal-text-secondary);
  }
}

.profile__section-title {
  margin: 0 0 16px;
  font-size: 15px;
}

.profile__desc {
  :deep(.el-descriptions__label) {
    width: 96px;
    color: var(--portal-text-secondary);
  }
}
</style>
