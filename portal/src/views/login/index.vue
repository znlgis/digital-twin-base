<template>
  <!--
    门户登录页。

    与管理端登录页的差异：
      - 品牌与文案面向普通用户，不出现「后台管理」字样；
      - 只保留账号/密码/验证码，不提供注册入口（账号由管理员开通）；
      - 记住密码只在本地记住用户名，不存密码密文（门户无需 jsencrypt 依赖）。
  -->
  <div class="login">
    <div class="login__panel">
      <div class="login__brand">
        <div class="login__logo">孪</div>
        <div class="login__brand-text">
          <h1>{{ APP_TITLE }}</h1>
          <p>{{ PORTAL_TITLE }}</p>
        </div>
      </div>

      <div class="login__form-wrap">
        <h2 class="login__welcome">欢迎登录</h2>
        <p class="login__tip">本门户提供地图浏览、空间检索与三维场景查看服务；账号由管理员开通。</p>

        <el-form ref="loginRef" :model="form" :rules="rules" size="large" @keyup.enter="handleLogin">
          <el-form-item prop="username">
            <el-input v-model="form.username" placeholder="请输入账号" auto-complete="off">
              <template #prefix><el-icon><user /></el-icon></template>
            </el-input>
          </el-form-item>
          <el-form-item prop="password">
            <el-input v-model="form.password" type="password" placeholder="请输入密码" show-password>
              <template #prefix><el-icon><lock /></el-icon></template>
            </el-input>
          </el-form-item>
          <el-form-item v-if="captchaEnabled" prop="code">
            <div class="login__captcha">
              <el-input v-model="form.code" placeholder="验证码">
                <template #prefix><el-icon><key /></el-icon></template>
              </el-input>
              <img v-if="codeUrl" :src="codeUrl" class="login__captcha-img" title="点击刷新" @click="getCode" />
            </div>
          </el-form-item>
          <el-form-item>
            <el-checkbox v-model="form.rememberMe">记住账号</el-checkbox>
          </el-form-item>
          <el-button type="primary" class="login__submit" :loading="loading" @click="handleLogin">
            {{ loading ? '登录中…' : '登 录' }}
          </el-button>
        </el-form>
      </div>
    </div>

    <div class="login__footer">
      <span>{{ APP_TITLE }} · {{ PORTAL_TITLE }}</span>
      <span class="login__footer-sep">|</span>
      <span>仅限授权用户使用</span>
    </div>
  </div>
</template>

<script setup name="PortalLogin">
import { ref, reactive, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { User, Lock, Key } from '@element-plus/icons-vue'
import Cookies from 'js-cookie'
import { getCodeImg } from '@/api/login'
import useUserStore from '@/store/modules/user'
import { APP_TITLE, PORTAL_TITLE } from '@/config'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const loginRef = ref(null)
const loading = ref(false)
const captchaEnabled = ref(false)
const codeUrl = ref('')

const form = reactive({
  username: '',
  password: '',
  rememberMe: false,
  code: '',
  uuid: ''
})

const rules = {
  username: [{ required: true, trigger: 'blur', message: '请输入账号' }],
  password: [{ required: true, trigger: 'blur', message: '请输入密码' }],
  code: [{ required: true, trigger: 'change', message: '请输入验证码' }]
}

/**
 * 拉取验证码；后端关闭验证码时不展示该项。
 */
async function getCode() {
  try {
    const res = await getCodeImg()
    captchaEnabled.value = res.captchaEnabled === undefined ? true : res.captchaEnabled
    if (captchaEnabled.value) {
      codeUrl.value = 'data:image/gif;base64,' + res.img
      form.uuid = res.uuid
    }
  } catch (e) {
    // 验证码接口不可用时降级为「只输账号密码」，由后端最终判定
    captchaEnabled.value = false
  }
}

/**
 * 登录。
 */
function handleLogin() {
  loginRef.value.validate(async (valid) => {
    if (!valid) {
      return
    }
    loading.value = true
    try {
      await userStore.login(form)
      if (form.rememberMe) {
        Cookies.set('portal-username', form.username, { expires: 30 })
      } else {
        Cookies.remove('portal-username')
      }
      const redirect = route.query && route.query.redirect
      router.push(redirect && typeof redirect === 'string' ? redirect : '/home')
    } catch (e) {
      ElMessage.error(typeof e === 'string' ? e : (e?.message || '登录失败，请检查账号密码'))
      if (captchaEnabled.value) {
        getCode()
      }
    } finally {
      loading.value = false
    }
  })
}

onMounted(() => {
  const saved = Cookies.get('portal-username')
  if (saved) {
    form.username = saved
    form.rememberMe = true
  }
  getCode()
})
</script>

<style lang="scss" scoped>
.login {
  position: relative;
  min-height: 100vh;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 22px;
  padding: 24px;
  background:
    radial-gradient(1100px 520px at 12% 18%, rgba(47, 184, 255, 0.32), transparent 60%),
    radial-gradient(900px 520px at 88% 82%, rgba(27, 110, 255, 0.3), transparent 60%),
    linear-gradient(135deg, #0b2547, #123a6b 55%, #0f52c9);
  overflow: hidden;

  &::after {
    content: '';
    position: absolute;
    inset: 0;
    background-image: url('@/assets/images/login-background.jpg');
    background-size: cover;
    background-position: center;
    opacity: 0.2;
    pointer-events: none;
  }
}

.login__panel {
  position: relative;
  z-index: 1;
  display: flex;
  width: min(880px, 100%);
  border-radius: 18px;
  overflow: hidden;
  box-shadow: 0 24px 60px rgba(3, 18, 44, 0.45);

  @media (max-width: 760px) {
    flex-direction: column;
  }
}

.login__brand {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  justify-content: center;
  gap: 18px;
  padding: 40px 36px;
  background: linear-gradient(160deg, rgba(15, 58, 122, 0.96), rgba(27, 110, 255, 0.92));
  color: #fff;

  h1 {
    margin: 0 0 6px;
    font-size: 24px;
    font-weight: 600;
  }

  p {
    margin: 0;
    font-size: 13px;
    color: rgba(255, 255, 255, 0.78);
  }
}

.login__logo {
  width: 48px;
  height: 48px;
  border-radius: 12px;
  background: rgba(255, 255, 255, 0.18);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 24px;
  font-weight: 600;
}

.login__form-wrap {
  flex: 1.15;
  min-width: 0;
  padding: 40px 36px;
  background: #fff;
}

.login__welcome {
  margin: 0 0 8px;
  font-size: 20px;
  font-weight: 600;
}

.login__tip {
  margin: 0 0 22px;
  font-size: 12px;
  line-height: 1.7;
  color: var(--portal-text-secondary);
}

.login__captcha {
  display: flex;
  gap: 10px;
  width: 100%;
}

.login__captcha-img {
  width: 118px;
  height: 40px;
  border-radius: 6px;
  cursor: pointer;
  border: 1px solid var(--portal-border);
}

.login__submit {
  width: 100%;
  height: 42px;
  font-size: 15px;
  letter-spacing: 2px;
}

.login__footer {
  position: relative;
  z-index: 1;
  display: flex;
  gap: 10px;
  font-size: 12px;
  color: rgba(255, 255, 255, 0.6);
}
</style>
