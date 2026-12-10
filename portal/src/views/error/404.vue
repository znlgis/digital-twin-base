<template>
  <!-- 404：门户只有固定几个页面，走到这里通常是手输或旧链接 -->
  <div class="not-found">
    <div class="not-found__code">404</div>
    <p>页面不存在，或该功能未对普通用户开放。</p>
    <el-button type="primary" @click="$router.push('/home')">返回首页</el-button>
  </div>
</template>

<script setup name="PortalNotFound"></script>

<style lang="scss" scoped>
.not-found {
  height: 100vh;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 14px;
  background: var(--portal-bg);
  color: var(--portal-text-secondary);

  &__code {
    font-size: 72px;
    font-weight: 700;
    color: #c3cddb;
    letter-spacing: 4px;
  }
}
</style>
