<script setup lang="ts">
/**
 * 应用外壳
 *
 * 顶部导航的「提醒消息」入口**仅在有未读消息时显示**（未读数由本地已读集合
 * 与服务端条目做差集得出，见 `src/stores/notices.ts`）。后台每 30 秒轮询一次
 * `noti get_all`，以侧边抽屉呈现提醒消息（不再是独立路由）。
 */
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { Bell, Setting } from '@element-plus/icons-vue'
import AccountSwitcher from '@/components/AccountSwitcher.vue'
import NoticesDrawer from '@/components/NoticesDrawer.vue'
import ThemeSwitcher from '@/components/ThemeSwitcher.vue'
import { useAccountsStore } from '@/stores/accounts'
import { useNoticesStore } from '@/stores/notices'
import { useThemeStore } from '@/stores/theme'

const accounts = useAccountsStore()
const notices = useNoticesStore()
const themeStore = useThemeStore()

const drawerVisible = ref(false)

/** 轮询：仅在已登录账号时启动 */
function syncPolling() {
  if (accounts.active) notices.startPolling()
  else notices.stopPolling()
}

onMounted(() => {
  // 首屏即应用已保存的界面主题（官方配色）
  themeStore.init()
  syncPolling()
})
onBeforeUnmount(() => {
  notices.stopPolling()
  notices.disposeStorageListener()
})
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
        <!-- 未读数不为 0 时才显示提醒消息入口 -->
        <button
          v-if="notices.unreadCount > 0"
          type="button"
          class="nav-item nav-bell"
          title="提醒消息"
          @click="drawerVisible = true"
        >
          <el-icon><Bell /></el-icon>
          <span class="badge">{{ notices.unreadCount > 99 ? '99+' : notices.unreadCount }}</span>
        </button>
        <!-- 设置入口（行为等设置项） -->
        <router-link to="/settings" class="nav-item nav-gear" title="设置">
          <el-icon><Setting /></el-icon>
        </router-link>
      </nav>
      <div class="spacer" />
      <ThemeSwitcher />
      <AccountSwitcher />
    </el-header>
    <el-main class="app-main">
      <router-view />
    </el-main>

    <NoticesDrawer v-model="drawerVisible" />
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
  align-items: center;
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
/* 铃铛入口（提醒消息） */
.nav-bell {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  background: none;
  border: none;
  border-bottom: 2px solid transparent;
  cursor: pointer;
  font-family: inherit;
}
.nav-bell:hover {
  color: var(--nga-color-primary);
}
.nav-bell .badge {
  min-width: 16px;
  height: 16px;
  padding: 0 4px;
  border-radius: 8px;
  background: var(--nga-color-danger);
  color: var(--nga-invert1);
  font-size: 11px;
  line-height: 16px;
  text-align: center;
}
/* 设置入口 */
.nav-gear {
  display: inline-flex;
  align-items: center;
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
