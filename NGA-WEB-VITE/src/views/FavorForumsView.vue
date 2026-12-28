<script setup lang="ts">
/**
 * 收藏版面 / 合集
 *
 * 未登录时不再只给一句「暂无收藏」：改为展示登录引导（`CookieGuide`，三种取 Cookie 方式 +
 * 直接导入），导入第一个 Cookie 即成为默认账号（见 `stores/accounts.ts` 的 `upsert`），
 * `activeUid` 变化后本页自动拉取收藏（下方 watch）。
 */
import { computed, onMounted, ref, watch } from 'vue'

import { ElMessage, ElMessageBox } from 'element-plus'
import { StarFilled } from '@element-plus/icons-vue'
import { favorDel, type FavorForum } from '@/api/forum'
import { useAccountsStore } from '@/stores/accounts'
import { useFavorForumsStore } from '@/stores/favorForums'
import { forumRouteOf, isForumSet } from '@/utils/forumLink'
import ForumIcon from '@/components/ForumIcon.vue'
import AccountLoginGuide from '@/components/AccountLoginGuide.vue'
import AccountImportDialog from '@/components/AccountImportDialog.vue'


const accounts = useAccountsStore()
const store = useFavorForumsStore()
/** 未登录引导里的导入弹窗 */
const importVisible = ref(false)

/**
 * 服务端按收藏夹分组返回，页面改按「版面 / 合集」两类展示。
 * 合集判据统一用 isForumSet（只看 stid），与跳转路由同一口径。
 */
const items = computed<FavorForum[]>(() => (store.cached(accounts.activeUid) ?? []).flat())
const sections = computed(() => {
  const forums = items.value.filter((f) => !isForumSet(f))
  const sets = items.value.filter(isForumSet)
  return [
    { key: 'forum', title: `版面（${forums.length}）`, items: forums },
    { key: 'set', title: `合集（${sets.length}）`, items: sets },
  ]
})
const hasItems = computed(() => sections.value.some((s) => s.items.length > 0))

/**
 * 合集条目服务端返回 `fid` 缺失、`stid`=合集 id（实测 2026-12-09），必须走独立 stid 路由，
 * 否则 thread.php 报「56:版面ID<stid>不存在」——该规则由 `forumRouteOf` 承担，
 * 模板里 `router-link :to="forumRouteOf(f)"` 直接复用。
 */

/** 账号导入/切换后自动加载（有账号缓存则走缓存） */
function load() {
  if (accounts.active) void store.fetch()
}

async function refresh() {
  await store.fetch(true)
}

async function unfavor(f: FavorForum) {
  try {
    await ElMessageBox.confirm(`确定取消收藏「${f.name}」？`, '取消收藏', { type: 'warning' })
  } catch {
    return
  }
  try {
    // 合集收藏条目的 `fid` 缺失、`stid`=合集 id（实测 2026-12-09）
    const target = f.stid ? { stid: f.stid } : { fid: f.fid ?? '' }
    await favorDel(target)
    store.drop(accounts.activeUid) // 变更后缓存失效重拉
    await store.fetch(true)
    ElMessage.success('已取消收藏')
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : String(e))
  }
}

watch(
  () => accounts.activeUid,
  (uid, old) => {
    if (uid && uid !== old) load()
  },
)

onMounted(load)
</script>

<template>
  <div v-loading="store.loading && !!accounts.active" class="favor-forums">
    <!-- 未登录：显示取 Cookie 的方法（三种可选）＋ 导入入口 -->
    <AccountLoginGuide v-if="!accounts.active" @import-cookie="importVisible = true" />

    <template v-else>
      <div class="toolbar">
        <span class="hint">数据按账号缓存于内存</span>
        <div class="spacer" />
        <el-button size="small" :disabled="store.loading" @click="refresh">刷新</el-button>
      </div>

      <el-alert v-if="store.error" type="warning" :title="store.error" show-icon :closable="false" />

      <el-empty
        v-else-if="!store.loading && !hasItems"
        description="暂无收藏版面或合集"
      />

      <section v-for="s in sections" :key="s.key" class="group" v-show="s.items.length > 0">
        <h3 class="group-title">{{ s.title }}</h3>
        <div class="forum-grid">
          <router-link
            v-for="f in s.items"
            :key="`${s.key}-${f.id}`"
            custom
            :to="forumRouteOf(f)"
            v-slot="{ navigate }"
          >
            <div class="forum-card" @click="navigate">
              <div class="forum-head">
                <!-- 合集收藏条目无 fid，回退用 stid 占位（图标按 id 查表，无图时显示占位块） -->
                <ForumIcon :fid="f.fid ?? f.stid ?? f.id" />
                <div class="forum-name">{{ f.name }}</div>
                <!-- 与主题列表页收藏按钮同款：星形图标 + tooltip，避免文字挤占版面名 -->
                <el-tooltip content="取消收藏" placement="top">
                  <span class="unfavor-wrap">
                    <el-button
                      class="unfavor-icon-btn"
                      link
                      size="small"
                      type="danger"
                      aria-label="取消收藏"
                      @click.stop="unfavor(f)"
                    >
                      <el-icon :size="16"><StarFilled /></el-icon>
                    </el-button>
                  </span>
                </el-tooltip>
              </div>
              <div v-if="f.info" class="forum-info">{{ f.info }}</div>
              <div class="forum-fid">
                <template v-if="f.stid">stid {{ f.stid }}</template>
                <template v-else>fid {{ f.fid }}</template>
              </div>
            </div>
          </router-link>
        </div>
      </section>
    </template>

    <!-- 登录引导里的导入弹窗（与右上角账号菜单共用同一组件） -->
    <AccountImportDialog v-model="importVisible" />
  </div>
</template>

<style scoped>
.favor-forums {
  min-height: 200px;
}
.toolbar {
  display: flex;
  align-items: center;
  margin-bottom: 12px;
}
.toolbar .hint {
  font-size: 12px;
  color: var(--nga-txt2);
}
.toolbar .spacer {
  flex: 1;
}
.group {
  margin-bottom: 24px;
}
.group-title {
  margin: 8px 0 12px;
  font-size: 14px;
  color: var(--nga-txt1);
  border-left: 3px solid var(--nga-color-primary);
  padding-left: 8px;
}
.forum-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(200px, 1fr));
  gap: 12px;
}
.forum-card {
  background: var(--nga-bg1);
  border: 1px solid var(--nga-border1);
  border-radius: 6px;
  padding: 14px;
  cursor: pointer;
  transition: border-color 0.15s, background 0.15s;
}
.forum-card:hover {
  border-color: var(--nga-color-primary);
  background: var(--nga-bg2);
}
.forum-head {
  display: flex;
  /* 名称可占两行：图标与取消按钮对齐首行，不随文字块居中 */
  align-items: flex-start;
  gap: 8px;
}
.forum-name {
  flex: 1;
  min-width: 0;
  text-align: left;
  color: var(--nga-txt0);
  font-size: 15px;
  font-weight: 600;
  line-height: 1.35;
  /* 最多两行，超出才省略；单行名称保持原样不截断 */
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  overflow: hidden;
  white-space: normal;
  word-break: break-word;
}
.unfavor-wrap {
  display: inline-flex;
  flex-shrink: 0;
}
.unfavor-icon-btn.el-button {
  padding: 4px;
  height: auto;
}
.forum-info {
  margin-top: 6px;
  font-size: 12px;
  color: var(--nga-txt1);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.forum-fid {
  margin-top: 6px;
  font-size: 12px;
  color: var(--nga-txt2);
}
@media (max-width: 768px) {
  .forum-grid {
    grid-template-columns: repeat(auto-fill, minmax(140px, 1fr));
  }
}
</style>
