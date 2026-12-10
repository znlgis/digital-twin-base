<template>
  <!--
    门户外壳（顶栏版式）。

    与管理端 layout 的差异：
      - 没有侧边栏、没有 tagsView、没有主题设置/锁屏；
      - 导航是固定的四项使用功能，写死而不是读 sys_menu；
      - 地图页要满屏，因此主内容区高度固定为 100vh - 顶栏。
  -->
  <div class="portal-layout">
    <header class="portal-header">
      <div class="portal-header__brand" @click="go('/home')">
        <span class="portal-header__logo">孪</span>
        <span class="portal-header__title">{{ APP_TITLE }}</span>
        <span class="portal-header__sub">{{ PORTAL_TITLE }}</span>
      </div>

      <nav class="portal-header__nav">
        <router-link
          v-for="item in navs"
          :key="item.path"
          :to="item.path"
          class="portal-header__nav-item"
          :class="{ 'is-active': isActive(item.path) }"
        >{{ item.label }}</router-link>
      </nav>

      <div class="portal-header__user">
        <el-dropdown trigger="click" @command="onUserCommand">
          <span class="portal-header__user-trigger">
            <el-avatar :size="26" :src="avatar || undefined">{{ avatarText }}</el-avatar>
            <span class="portal-header__user-name">{{ displayName }}</span>
            <el-icon><arrow-down /></el-icon>
          </span>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="profile">个人中心</el-dropdown-item>
              <el-dropdown-item command="logout" divided>退出登录</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
      </div>
    </header>

    <main class="portal-content">
      <router-view />
    </main>
  </div>
</template>

<script setup name="PortalLayout">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import { ArrowDown } from '@element-plus/icons-vue'
import useUserStore from '@/store/modules/user'
import { APP_TITLE, PORTAL_TITLE } from '@/config'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

/** 固定导航项：只包含「使用」能力，不含任何管理入口 */
const navs = [
  { path: '/home', label: '首页' },
  // 二三维一体化：一个地图页，引擎在页面右上角切换（原「三维浏览」已并入）
  { path: '/map', label: '地图' },
  { path: '/search', label: '空间检索' }
]

const displayName = computed(() => userStore.nickName || userStore.name || '用户')
const avatar = computed(() => {
  const a = userStore.avatar
  return a && (a.startsWith('http') || a.startsWith('/')) ? a : ''
})
const avatarText = computed(() => (displayName.value || 'U').slice(0, 1))

/**
 * 当前导航是否高亮。
 *
 * @param {string} path 路径
 * @returns {boolean} 是否命中
 */
function isActive(path) {
  return route.path === path || route.path.startsWith(path + '/')
}

/**
 * 跳转。
 *
 * @param {string} path 路径
 */
function go(path) {
  router.push(path)
}

/**
 * 用户菜单命令。
 *
 * @param {string} cmd 命令
 */
async function onUserCommand(cmd) {
  if (cmd === 'profile') {
    router.push('/profile')
    return
  }
  if (cmd === 'logout') {
    try {
      await ElMessageBox.confirm('确认退出登录？', '提示', { type: 'warning' })
      await userStore.logOut()
      router.push('/login')
    } catch (e) {
      // 取消退出，无需处理
    }
  }
}
</script>

<style lang="scss" scoped>
.portal-layout {
  height: 100vh;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.portal-header {
  flex: 0 0 var(--portal-header-height);
  height: var(--portal-header-height);
  display: flex;
  align-items: center;
  gap: 28px;
  padding: 0 20px;
  background: linear-gradient(90deg, #0f3a7a, #1b6eff 60%, #2fb8ff);
  color: #fff;
  box-shadow: 0 2px 10px rgba(15, 34, 64, 0.18);
  z-index: 20;

  &__brand {
    display: flex;
    align-items: center;
    gap: 10px;
    cursor: pointer;
    user-select: none;
    min-width: 0;
  }

  &__logo {
    width: 30px;
    height: 30px;
    border-radius: 8px;
    background: rgba(255, 255, 255, 0.18);
    display: flex;
    align-items: center;
    justify-content: center;
    font-weight: 600;
    font-size: 16px;
  }

  &__title {
    font-size: 17px;
    font-weight: 600;
    letter-spacing: 0.5px;
    white-space: nowrap;
  }

  &__sub {
    font-size: 12px;
    color: rgba(255, 255, 255, 0.72);
    border-left: 1px solid rgba(255, 255, 255, 0.3);
    padding-left: 10px;
    white-space: nowrap;

    @media (max-width: 900px) {
      display: none;
    }
  }

  &__nav {
    display: flex;
    gap: 6px;
    flex: 1;
    min-width: 0;
  }

  &__nav-item {
    padding: 7px 16px;
    border-radius: 999px;
    color: rgba(255, 255, 255, 0.82);
    font-size: 14px;
    transition: background 0.15s ease, color 0.15s ease;

    &:hover {
      color: #fff;
      background: rgba(255, 255, 255, 0.12);
    }

    &.is-active {
      color: #0f3a7a;
      background: #fff;
      font-weight: 600;
    }
  }

  &__user {
    margin-left: auto;
  }

  &__user-trigger {
    display: flex;
    align-items: center;
    gap: 8px;
    cursor: pointer;
    color: #fff;
    padding: 4px 8px;
    border-radius: 8px;

    &:hover {
      background: rgba(255, 255, 255, 0.12);
    }
  }

  &__user-name {
    font-size: 13px;
    max-width: 140px;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
}

.portal-content {
  flex: 1;
  min-height: 0;
  position: relative;
}
</style>
