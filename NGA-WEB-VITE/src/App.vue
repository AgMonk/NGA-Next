<script setup lang="ts">
/**
 * 应用外壳
 *
 * 顶部导航的「提醒消息」入口**只要本地持有提醒消息即显示**（未读数由本地已读集合
 * 与服务端条目做差集得出，见 `src/stores/notices.ts`）。后台每 30 秒轮询一次
 * `noti get_all`，以侧边抽屉呈现提醒消息（不再是独立路由）。
 *
 * 「收藏夹」入口是主题收藏（`topic_favor_v2 list_folder`）的管理页 `/favor-topics`，
 * 与「版面」下拉里的「收藏版面」（`forum_favor2`，版面收藏）是两套数据，故单列图标入口。
 *
 * 「关注」入口（纸飞机图标）是 `/follows`：动态（`follow_v2 get_push_list`）与关注列表
 * （`get_follow`，可取消关注）两个标签页，见 `views/FollowView.vue`。
 *
 * 「道具商店」入口（购物袋图标）是 `/items`：商店（`func=item&act=store`）与自己道具仓库
 * （`act=list`），使用道具时在弹窗里手动填写目标用户 / 主题+回复，见 `views/ItemStoreView.vue`。
 *
 * 「签到 / 任务」入口（清单勾选图标）是 `/checkin`：签到状态 + 签到、可做的签到任务
 * （`check_in get_stat|check_in`、`mission get|checkin_count_add`），见
 * `views/CheckInView.vue`。自动签到 / 自动完成任务是**按账号**的开关（存在账号条目里），
 * 外壳在启动与账号列表变化时，对**所有开启开关的账号**各静默执行一次
 * （`utils/autoTask.ts`，对齐 nga-kot 的 AutoCheckIn/AutoMissionWorker）。
 */
import { computed, onBeforeUnmount, onMounted, ref, watch, watchEffect } from 'vue'
import { useRoute, useRouter, type RouteLocationRaw } from 'vue-router'
import { Bell, ChatDotRound, Checked, DataAnalysis, Download, Key, Link, Menu, Promotion, Search, Setting, ShoppingBag, Star } from '@element-plus/icons-vue'
import AccountSwitcher from '@/components/AccountSwitcher.vue'
import NoticesDrawer from '@/components/NoticesDrawer.vue'
import OpenOfficialLinkDialog from '@/components/OpenOfficialLinkDialog.vue'
import PidPeekDialog from '@/components/PidPeekDialog.vue'
import VideoPlayerDialog from '@/components/VideoPlayerDialog.vue'
import { useAccountsStore } from '@/stores/accounts'
import { useNoticesStore } from '@/stores/notices'
import { useSettingsStore } from '@/stores/settings'
import { useThemeStore } from '@/stores/theme'
import { runAutoTasksWithToast } from '@/utils/autoTask'
import { setImageMode } from '@/utils/imageSource'
import type { TopicSearchRouteQuery } from '@/api/search'

const route = useRoute()
const router = useRouter()
const accounts = useAccountsStore()
const notices = useNoticesStore()
const settings = useSettingsStore()
const themeStore = useThemeStore()

/**
 * 图片加载方式：设置 store（持久化 + 跨标签页同步）→ 图片源模块。
 *
 * `watchEffect` 立即执行一次，保证首屏渲染前就用上已保存的方式；
 * 切换时模块内部会清空失败记录（否则会带着旧方式的失败结论继续回退）。
 */
watchEffect(() => setImageMode(settings.imageMode))

const drawerVisible = ref(false)
/** 「打开官方链接」弹窗显隐 */
const openLinkVisible = ref(false)

/** 版面导航：三个路由入口（收进导航栏的版面图标按钮） */
const forumNavs = [
  { path: '/favor-forums', label: '收藏版面' },
  { path: '/forums-index', label: '全部版面' },
  { path: '/forum-search', label: '版面搜索' },
]
/** 当前是否处于版面导航的任一路由（触发器高亮依据） */
const forumNavActive = computed(() => forumNavs.some((n) => route.path === n.path))
/** 是否处于搜索页（搜索 icon 高亮依据；地址 `/search`） */
const searchNavActive = computed(() => route.path === '/search')
/** 是否处于收藏夹页（收藏夹 icon 高亮依据） */
const favorNavActive = computed(() => route.path === '/favor-topics')
/** 是否处于关注页（动态 icon 高亮依据） */
const followNavActive = computed(() => route.path === '/follows')
/** 是否处于道具商店页（道具 icon 高亮依据） */
const itemNavActive = computed(() => route.path === '/items')
/** 是否处于签到 / 任务页（签到 icon 高亮依据） */
const checkinNavActive = computed(() => route.path === '/checkin')
/** 是否处于私信页（信封 icon 高亮依据） */
const messageNavActive = computed(() => route.path === '/messages')
/** 是否处于用户画像分析页（图表 icon 高亮依据） */
const profileNavActive = computed(() => route.path === '/profile-analysis')

/**
 * 顶部搜索 icon：进入搜索页，按当前路由预选范围。
 *
 * - 主题列表 `/forum/:fid` → 预选当前版面（子版面在搜索页可再勾选）；
 * - 合集列表 `/set/:stid` → 预选该合集（stid 独占，实测不能与 fid 混用）；
 * - 其他路由 → 空范围，由用户在搜索页手动添加。
 *
 * **只带范围、不带 key**：搜索页据此不自动发起搜索请求（D7）。
 */
const topicSearchTo = computed<RouteLocationRaw>(() => {
  const query: TopicSearchRouteQuery = {}
  if (route.name === 'topic-list-set' && route.params.stid) {
    query.stid = String(route.params.stid)
  } else if (route.name === 'topic-list' && route.params.fid) {
    query.fid = String(route.params.fid)
  }
  return { name: 'topic-search', query }
})

/** 轮询：仅在已登录账号时启动 */
function syncPolling() {
  if (accounts.active) notices.startPolling()
  else notices.stopPolling()
}

onMounted(() => {
  // 首屏即应用已保存的界面主题（官方配色）
  themeStore.init()
  syncPolling()
  // 自动签到 / 自动任务：对**所有开启了开关的账号**各跑一次（与本标签页当前账号无关）
  void runAutoTasksWithToast()
})
// 账号列表或其中的自动开关变化（导入新账号、在签到页打开开关）→ 再跑一次；
// 已跑过的账号由 `utils/autoTask.ts` 内部按 uid 去重，不会重复签到。
watch(
  () =>
    accounts.accounts
      .map((a) => `${a.uid}:${a.autoCheckIn === true ? 1 : 0}${a.autoMission === true ? 1 : 0}`)
      .join(','),
  () => void runAutoTasksWithToast(),
)
onBeforeUnmount(() => {
  notices.stopPolling()
  notices.disposeStorageListener()
})
</script>

<template>
  <el-container class="app-shell">
    <el-header class="app-header">
      <!-- 品牌=仓库入口：点击在新标签页打开 GitHub 仓库（原「Web 客户端」副标题已移除） -->
      <a
        class="brand"
        href="https://github.com/AgMonk/NGA-Next"
        target="_blank"
        rel="noopener noreferrer"
        title="GitHub 仓库：AgMonk/NGA-Next"
      >
        <span class="logo-text">NGA-Next</span>
      </a>
      <nav class="main-nav">
        <!-- 版面导航：三个路由入口收进一个图标按钮，hover 展开菜单（风格对齐 AccountSwitcher） -->
        <el-dropdown trigger="hover" :hide-timeout="300">
          <button
            type="button"
            class="nav-item nav-forums"
            :class="{ 'is-forum-active': forumNavActive }"
            title="版面"
          >
            <el-icon><Menu /></el-icon>
          </button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item
                v-for="n in forumNavs"
                :key="n.path"
                @click="router.push(n.path)"
              >
                <span :class="{ 'is-current': route.path === n.path }">{{ n.label }}</span>
              </el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
        <!-- 主题/回复搜索入口：进入搜索页并预选当前范围，不在导航栏直接发请求 -->
        <router-link
          class="nav-item nav-search"
          :class="{ 'is-search-active': searchNavActive }"
          :to="topicSearchTo"
          title="主题/回复搜索"
        >
          <el-icon><Search /></el-icon>
        </router-link>
        <!-- 收藏夹（主题收藏）入口：管理收藏夹与夹内主题 -->
        <router-link
          class="nav-item nav-favor"
          :class="{ 'is-favor-active': favorNavActive }"
          to="/favor-topics"
          title="收藏夹（主题收藏）"
          aria-label="收藏夹"
        >
          <el-icon><Star /></el-icon>
        </router-link>
        <!-- 关注（动态 / 关注列表）入口：关注用户的新主题、回复、收藏，并管理关注列表 -->
        <router-link
          class="nav-item nav-follow"
          :class="{ 'is-follow-active': followNavActive }"
          to="/follows"
          title="关注（动态 / 关注列表）"
          aria-label="关注动态"
        >
          <el-icon><Promotion /></el-icon>
        </router-link>
        <!-- 私信中心：会话列表 + 阅读 + 回复 + 参与者管理 -->
        <router-link
          class="nav-item nav-messages"
          :class="{ 'is-message-active': messageNavActive }"
          to="/messages"
          title="私信"
          aria-label="私信"
        >
          <el-icon><ChatDotRound /></el-icon>
        </router-link>
        <!-- 用户画像分析：按时间范围统计指定用户的主题/回复版面分布，导出 BBCode/HTML/图片 -->
        <router-link
          class="nav-item nav-profile"
          :class="{ 'is-profile-active': profileNavActive }"
          to="/profile-analysis"
          title="用户画像分析"
          aria-label="用户画像分析"
        >
          <el-icon><DataAnalysis /></el-icon>
        </router-link>
        <!-- 道具商店（商店 / 我的道具）入口 -->
        <router-link
          class="nav-item nav-item-shop"
          :class="{ 'is-item-active': itemNavActive }"
          to="/items"
          title="道具商店（商店 / 我的道具）"
          aria-label="道具商店"
        >
          <el-icon><ShoppingBag /></el-icon>
        </router-link>
        <!-- 签到 / 任务：签到状态、立即签到、可做的签到任务 -->
        <button
          type="button"
          class="nav-item nav-checkin"
          :class="{ 'is-checkin-active': checkinNavActive }"
          title="签到 / 任务"
          aria-label="签到任务"
          @click="router.push('/checkin')"
        >
          <el-icon><Checked /></el-icon>
        </button>
        <!-- Base64 转换器：左右分布多行输入，编码/解码与 BBCode 复制 -->
        <router-link
          class="nav-item nav-base64"
          to="/base64"
          title="Base64 转换器"
          aria-label="Base64 转换器"
        >
          <el-icon><Key /></el-icon>
        </router-link>
        <!-- 打开官方链接：粘贴 NGA 官方地址，换算成本站路由后跳转 -->
        <button
          type="button"
          class="nav-item nav-open-link"
          title="打开官方链接"
          aria-label="打开官方链接"
          @click="openLinkVisible = true"
        >
          <el-icon><Link /></el-icon>
        </button>
        <!-- 提醒消息与设置已移到右侧主题选择按钮原位置 -->
      </nav>
      <div class="spacer" />
      <div class="header-right-actions">
        <button
          v-if="notices.items.length > 0"
          type="button"
          class="nav-item nav-bell"
          title="提醒消息"
          @click="drawerVisible = true"
        >
          <el-icon><Bell /></el-icon>
          <span v-if="notices.unreadCount > 0" class="badge">{{ notices.unreadCount > 99 ? '99+' : notices.unreadCount }}</span>
        </button>
        <router-link to="/install" class="nav-item nav-gear" title="安装 Windows 客户端">
          <el-icon><Download /></el-icon>
        </router-link>
        <router-link to="/settings" class="nav-item nav-gear" title="设置">
          <el-icon><Setting /></el-icon>
        </router-link>
      </div>
      <AccountSwitcher />
    </el-header>
    <el-main class="app-main">
      <router-view />
    </el-main>

    <!-- 全局回到顶部：el-main 为滚动容器（el-container 布局），target 指向它 -->
    <el-backtop target=".app-main" :right="28" :bottom="32" />

    <NoticesDrawer v-model="drawerVisible" />
    <!-- 「打开官方链接」弹窗：粘贴官方链接换算成本站路由跳转 -->
    <OpenOfficialLinkDialog v-model="openLinkVisible" />
    <!-- `[pid]` 回复速览弹窗：正文里任意 `[pid]` 的「+」都开这一个框 -->
    <PidPeekDialog />
    <!-- 正文视频（`[flash]`/`[media]`/`[img]` 里后缀为 mp4 等的地址）播放弹窗 -->
    <VideoPlayerDialog />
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
  text-decoration: none;
  cursor: pointer;
}
.brand:hover .logo-text {
  text-decoration: underline;
  text-underline-offset: 3px;
}
.logo-text {
  font-size: 20px;
  font-weight: 700;
  color: var(--nga-color-primary);
  letter-spacing: 0.04em;
}
.main-nav {
  display: flex;
  align-items: center;
  gap: 16px;
}
/* 右侧工具入口：提醒消息 + 设置（占用原主题选择按钮的位置） */
.header-right-actions {
  display: flex;
  align-items: center;
  gap: 12px;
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
/* 版面导航入口（图标按钮）：样式对齐铃铛，处于版面路由时高亮 */
.nav-forums {
  display: inline-flex;
  align-items: center;
  background: none;
  border: none;
  border-bottom: 2px solid transparent;
  cursor: pointer;
  font-family: inherit;
  outline: none;
}
.nav-forums:hover,
.nav-forums.is-forum-active {
  color: var(--nga-color-primary);
  border-bottom-color: var(--nga-color-primary);
}
/* 主题/回复搜索入口：样式对齐铃铛，处于搜索页时高亮 */
.nav-search {
  display: inline-flex;
  align-items: center;
  background: none;
  border: none;
  border-bottom: 2px solid transparent;
  cursor: pointer;
  font-family: inherit;
  outline: none;
}
.nav-search:hover,
.nav-search.is-search-active {
  color: var(--nga-color-primary);
  border-bottom-color: var(--nga-color-primary);
}
.nav-base64 {
  display: inline-flex;
  align-items: center;
  justify-content: center;
}
/* 收藏夹入口：样式对齐搜索/铃铛，处于收藏夹页时高亮 */
.nav-favor {
  display: inline-flex;
  align-items: center;
  background: none;
  border: none;
  border-bottom: 2px solid transparent;
  cursor: pointer;
  font-family: inherit;
  outline: none;
}
.nav-favor:hover,
.nav-favor.is-favor-active {
  color: var(--nga-color-primary);
  border-bottom-color: var(--nga-color-primary);
}
/* 关注入口：样式对齐收藏夹/铃铛，处于关注页时高亮 */
.nav-follow {
  display: inline-flex;
  align-items: center;
  background: none;
  border: none;
  border-bottom: 2px solid transparent;
  cursor: pointer;
  font-family: inherit;
  outline: none;
}
.nav-follow:hover,
.nav-follow.is-follow-active {
  color: var(--nga-color-primary);
  border-bottom-color: var(--nga-color-primary);
}
/* 用户画像分析入口：样式对齐私信/关注，处于该页时高亮 */
.nav-profile {
  display: inline-flex;
  align-items: center;
  background: none;
  border: none;
  border-bottom: 2px solid transparent;
  cursor: pointer;
  font-family: inherit;
  outline: none;
  text-decoration: none;
  color: inherit;
}
.nav-profile:hover,
.nav-profile.is-profile-active {
  color: var(--nga-color-primary);
  border-bottom-color: var(--nga-color-primary);
}
/* 道具商店入口：样式对齐关注/铃铛，处于道具页时高亮 */
.nav-item-shop {
  display: inline-flex;
  align-items: center;
  background: none;
  border: none;
  border-bottom: 2px solid transparent;
  cursor: pointer;
  font-family: inherit;
  outline: none;
}
.nav-item-shop:hover,
.nav-item-shop.is-item-active {
  color: var(--nga-color-primary);
  border-bottom-color: var(--nga-color-primary);
}
/* 签到 / 任务入口：样式对齐道具/铃铛，处于签到页时高亮 */
.nav-checkin {
  display: inline-flex;
  align-items: center;
  background: none;
  border: none;
  border-bottom: 2px solid transparent;
  cursor: pointer;
  font-family: inherit;
  outline: none;
}
.nav-checkin:hover,
.nav-checkin.is-checkin-active {
  color: var(--nga-color-primary);
  border-bottom-color: var(--nga-color-primary);
}
/* 打开官方链接入口：样式对齐签到/铃铛 */
.nav-open-link {
  display: inline-flex;
  align-items: center;
  background: none;
  border: none;
  border-bottom: 2px solid transparent;
  cursor: pointer;
  font-family: inherit;
  outline: none;
}
.nav-open-link:hover {
  color: var(--nga-color-primary);
  border-bottom-color: var(--nga-color-primary);
}
/* 下拉菜单项当前路由高亮：面板 teleport 到 body，但 span 由本组件渲染（slot 内容），scoped 规则可命中 */
.is-current {
  color: var(--nga-color-primary);
}
.nav-bell:hover {
  color: var(--nga-color-primary);
}
/* 私信入口：样式对齐收藏夹/铃铛（必须显式清掉 button 的 UA 默认边框与底色，
   否则会渲染成一个带描边的方框，与相邻的纯图标按钮不一致） */
.nav-messages {
  display: inline-flex;
  align-items: center;
  background: none;
  border: none;
  border-bottom: 2px solid transparent;
  cursor: pointer;
  font-family: inherit;
  outline: none;
}
.nav-messages:hover,
.nav-messages.is-message-active {
  color: var(--nga-color-primary);
  border-bottom-color: var(--nga-color-primary);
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
/* 设置 / 安装入口 */
.nav-gear {
  display: inline-flex;
  align-items: center;
}
.nav-gear:hover {
  color: var(--nga-color-primary);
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
