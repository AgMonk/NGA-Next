<script setup lang="ts">
import AccountSwitcher from '@/components/AccountSwitcher.vue'
</script>

<template>
  <el-container class="app-shell">
    <el-header class="app-header">
      <div class="brand">
        <span class="logo-text">NGA-Next</span>
        <span class="logo-sub">Web 客户端</span>
      </div>
      <nav class="main-nav">
        <router-link to="/favor-forums" class="nav-item">收藏版面</router-link>
        <router-link to="/forums-index" class="nav-item">全部版面</router-link>
        <router-link to="/forum-search" class="nav-item">版面搜索</router-link>
        <router-link to="/notices" class="nav-item">提醒消息</router-link>
      </nav>
      <div class="spacer" />
      <AccountSwitcher />
    </el-header>
    <el-main class="app-main">
      <router-view />
    </el-main>
  </el-container>
</template>

<style scoped>
.app-shell {
  height: 100%;
  background: var(--nga-bg0);
}
.app-header {
  display: flex;
  align-items: center;
  gap: 24px;
  background: var(--nga-bg1);
  border-bottom: 1px solid var(--nga-border1);
}
.brand {
  display: flex;
  align-items: baseline;
  gap: 8px;
}
.logo-text {
  font-size: 20px;
  font-weight: 700;
  color: var(--nga-color-primary);
  letter-spacing: 0.04em;
}
.logo-sub {
  font-size: 12px;
  color: var(--nga-txt2);
}
.main-nav {
  display: flex;
  gap: 16px;
}
.nav-item {
  color: var(--nga-txt1);
  font-size: 14px;
  padding: 4px 2px;
  border-bottom: 2px solid transparent;
}
.nav-item.router-link-active {
  color: var(--nga-color-primary);
  border-bottom-color: var(--nga-color-primary);
}
.spacer {
  flex: 1;
}
.app-main {
  margin: 0 auto;
  width: 100%;
}
@media (max-width: 768px) {
  .app-header {
    gap: 12px;
  }
  .logo-sub {
    display: none;
  }
}
</style>
