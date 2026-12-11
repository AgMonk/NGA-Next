<script setup lang="ts">
/**
 * 关注页（动态 + 关注列表）
 *
 * 对应功能点：追踪表 8.12 / 10.8（关注 / 取消关注、关注列表、关注动态）、16.1（顶部导航入口）。
 *
 * - **动态**（`follow_v2&__act=get_push_list`）：关注用户「发布主题 / 发布回复 / 收藏」的流水，
 *   服务端 35 条/页并返回总页数（`data[2]`），分页用路由 `?tab=feeds&page=N`；
 * - **关注列表**（`follow_v2&__act=get_follow`）：当前账号关注的人，可逐个取消关注（`type=8`）。
 *   该接口**不返回总数也不返回页数上限**（超出末页返回空对象），故翻页做成
 *   「请求下一页 → 空则提示没有更多并停在本页」，页码用组件内状态，不进路由。
 *
 * 契约见 `api/follow.ts` 与 `NGA-WEB-API/documents/FollowApi.md`。
 */
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter, type RouteLocationRaw } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  fetchFollowDynamics,
  fetchFollowList,
  unfollowUser,
  type FollowDynamic,
  type FollowedUser,
} from '@/api/follow'
import { NgaApiError, NgaRateLimitError } from '@/api/http'
import { useAccountsStore } from '@/stores/accounts'
import { fmtRelative, fmtUnixTime } from '@/utils/format'
import { accountStatusOf } from '@/utils/accountStatus'
import { avatarUrlsOf } from '@/utils/imageUrl'
import { displaySrc, reportImageError } from '@/utils/imageSource'
import BbsCodeRender from '@/components/BbsCodeRender.vue'

type Tab = 'feeds' | 'list'

const route = useRoute()
const router = useRouter()
const accounts = useAccountsStore()

/** 当前标签页（路由 `tab`，缺省「动态」） */
const tab = computed<Tab>(() => (route.query.tab === 'list' ? 'list' : 'feeds'))
/** 动态页码（路由 `page`） */
const feedPage = computed(() => {
  const p = Number(route.query.page)
  return Number.isInteger(p) && p > 0 ? p : 1
})

/** 错误文案归一：限流 / 业务错误优先用服务端原文 */
function errText(e: unknown): string {
  if (e instanceof NgaRateLimitError || e instanceof NgaApiError) return e.message
  return e instanceof Error ? e.message : String(e)
}

/* ---------------- 动态 ---------------- */

const feedItems = ref<FollowDynamic[]>([])
const feedTotalPages = ref(1)
const feedLoading = ref(false)
const feedError = ref('')

async function loadFeeds() {
  if (!accounts.active) {
    feedError.value = '请先在右上角导入账号 Cookie'
    feedItems.value = []
    return
  }
  feedLoading.value = true
  feedError.value = ''
  try {
    const data = await fetchFollowDynamics(feedPage.value)
    feedItems.value = data.items
    feedTotalPages.value = data.totalPages
  } catch (e) {
    feedItems.value = []
    feedTotalPages.value = 1
    feedError.value = `加载失败：${errText(e)}`
  } finally {
    feedLoading.value = false
  }
}

function onFeedPage(p: number) {
  void router.replace({ name: 'follows', query: { tab: 'feeds', page: String(p) } })
}

/** 动态动作文案（官方 `_TYPE_USER_*` 三型） */
function actionOf(d: FollowDynamic): string {
  if (d.type === 1) return '发布了主题'
  if (d.type === 2) return '回复了主题'
  return d.replyId ? '收藏了回复' : '收藏了主题'
}

/** 类型角标 */
function typeLabel(d: FollowDynamic): string {
  if (d.type === 1) return '主题'
  if (d.type === 2) return '回复'
  return '收藏'
}

/**
 * 动态指向的主题链接（回复 / 楼层收藏带 `pid`，详情页按 `to=1` 定位该楼）。
 * 无 `topicId` 时返回当前路由，链接仍可点但原位不动（原 `openFeed` 直接 return 的观感）。
 */
function feedLink(d: FollowDynamic): RouteLocationRaw {
  if (!d.topicId) return { name: route.name ?? 'follows', params: route.params, query: route.query }
  return {
    name: 'topic-read',
    params: { tid: String(d.topicId) },
    query: d.replyId ? { pid: String(d.replyId) } : {},
  }
}

/* ---------------- 关注列表 ---------------- */

const listItems = ref<FollowedUser[]>([])
/** 关注列表页码（接口无总数，页码只存组件内） */
const listPage = ref(1)
const listLoading = ref(false)
const listError = ref('')
/** 正在取消关注的 uid（按钮 loading 用） */
const busyUid = ref(0)

async function loadList() {
  if (!accounts.active) {
    listError.value = '请先在右上角导入账号 Cookie'
    listItems.value = []
    return
  }
  listLoading.value = true
  listError.value = ''
  try {
    listItems.value = await fetchFollowList(listPage.value)
  } catch (e) {
    listItems.value = []
    listError.value = `加载失败：${errText(e)}`
  } finally {
    listLoading.value = false
  }
}

/**
 * 翻一页：先请求目标页，拿到条目才切页码。
 *
 * 服务端不返回页数上限，超出末页时 `data[0]` 是空对象（`{"0":{}}`），
 * 这里据此拦截「下一页」，避免停在一个空页上。官方 JS 同款语义（空列表即「没有更多」）。
 */
async function stepList(delta: number) {
  const target = listPage.value + delta
  if (target < 1 || listLoading.value) return
  listLoading.value = true
  listError.value = ''
  try {
    const items = await fetchFollowList(target)
    if (!items.length) {
      ElMessage.info(delta > 0 ? '没有更多关注了' : '已经是第一页')
      return
    }
    listPage.value = target
    listItems.value = items
  } catch (e) {
    listError.value = `加载失败：${errText(e)}`
  } finally {
    listLoading.value = false
  }
}

/** 取消关注：需二次确认；成功后本地移除，整页清空且非首页时回退一页 */
async function removeFollow(u: { uid?: number; username?: string }) {
  const uid = u.uid
  if (!uid) return
  const name = u.username || `UID ${uid}`
  try {
    await ElMessageBox.confirm(`确定取消关注「${name}」？`, '取消关注', {
      type: 'warning',
      confirmButtonText: '取消关注',
      confirmButtonClass: 'el-button--danger',
    })
  } catch {
    return
  }
  busyUid.value = uid
  try {
    const msg = await unfollowUser(uid)
    ElMessage.success(msg)
    listItems.value = listItems.value.filter((x) => x.uid !== uid)
    if (!listItems.value.length && listPage.value > 1) {
      listPage.value -= 1
      await loadList()
    }
  } catch (e) {
    ElMessage.error(errText(e))
  } finally {
    busyUid.value = 0
  }
}

/** 账号状态徽章（已注销 / 锁定 / NUKED） */
function statusOf(u: { bitData?: number }) {
  return accountStatusOf(u.bitData)
}

/* ---------------- 头像 ---------------- */

/** 头像原始地址（多图 `|` 分隔）取首个 → 按设置选直连/站内，失败自动换路 */
function avatarSrc(raw?: string): string | undefined {
  return displaySrc(avatarUrlsOf(raw)[0])
}
function avatarErr(raw?: string) {
  reportImageError(avatarUrlsOf(raw)[0])
}

/* ---------------- 路由 / 账号变化 ---------------- */

function switchTab(v: string | number | boolean | undefined) {
  const next: Tab = v === 'list' ? 'list' : 'feeds'
  if (next === tab.value) return
  // 切标签页不带 page：动态回到第一页
  void router.replace({ name: 'follows', query: { tab: next } })
}

function refresh() {
  if (tab.value === 'feeds') void loadFeeds()
  else void loadList()
}

// 动态：账号 / 页变化重载
watch(
  [() => accounts.activeUid, tab, feedPage],
  () => {
    if (tab.value === 'feeds') void loadFeeds()
  },
  { immediate: true },
)

// 关注列表：进入标签页 / 换账号时回到第一页重载
watch(
  [tab, () => accounts.activeUid],
  () => {
    listPage.value = 1
    if (tab.value === 'list') void loadList()
  },
  { immediate: true },
)
</script>

<template>
  <div class="follow-page">
    <div class="toolbar">
      <span class="page-title">关注</span>
      <el-radio-group :model-value="tab" size="small" @update:model-value="switchTab">
        <el-radio-button value="feeds">动态</el-radio-button>
        <el-radio-button value="list">关注列表</el-radio-button>
      </el-radio-group>
      <span class="hint">
        {{ tab === 'feeds' ? '关注用户的新主题 / 回复 / 收藏' : '管理已关注的用户，可在此取消关注' }}
      </span>
      <div class="spacer" />
      <el-button
        size="small"
        :disabled="(tab === 'feeds' ? feedLoading : listLoading) || !accounts.active"
        @click="refresh"
      >
        刷新
      </el-button>
    </div>

    <!-- 动态 -->
    <template v-if="tab === 'feeds'">
      <el-alert v-if="feedError" :title="feedError" type="error" show-icon :closable="false" />
      <el-empty
        v-else-if="!feedLoading && !feedItems.length"
        description="暂无关注动态（关注用户后，其发帖 / 回复 / 收藏会出现在这里）"
      />
      <template v-else>
        <ul v-loading="feedLoading" class="feed-list">
          <li v-for="d in feedItems" :key="d.id" class="feed">
            <el-avatar
              :size="34"
              shape="square"
              :src="avatarSrc(d.avatar)"
              @error="avatarErr(d.avatar)"
            >
              {{ (d.username ?? '?').slice(0, 1) }}
            </el-avatar>
            <div class="feed-main">
              <div class="feed-line">
                <router-link
                  v-if="d.userId"
                  class="uname"
                  :to="`/user/${d.userId}`"
                >{{ d.username || `UID ${d.userId}` }}</router-link>
                <span class="action">{{ actionOf(d) }}</span>
                <router-link
                  v-if="d.subject"
                  class="subject nga-link"
                  :title="d.subject"
                  :to="feedLink(d)"
                >{{ d.subject }}</router-link>
                <!-- 主题表里查不到（主题被删/权限不足）时回落到服务端摘要，里面自带 uid/tid 站内链接 -->
                <BbsCodeRender v-else-if="d.summary" :bbcode="d.summary" class="summary-fallback" />
              </div>
              <div class="feed-meta">
                <span class="badge" :class="`t${d.type}`">{{ typeLabel(d) }}</span>
                <el-tooltip :content="fmtUnixTime(d.time)" placement="top">
                  <span class="muted">{{ fmtRelative(d.time) }}</span>
                </el-tooltip>
                <span v-if="d.replyId" class="muted">楼层 {{ d.replyId }}</span>
                <span v-if="d.topicAuthor" class="muted">主题作者 {{ d.topicAuthor }}</span>
                <span v-if="d.replies !== undefined" class="muted">{{ d.replies }} 回复</span>
              </div>
            </div>
          </li>
        </ul>
        <div v-if="feedTotalPages > 1" class="pager">
          <el-pagination
            :current-page="feedPage"
            :page-count="feedTotalPages"
            background
            layout="prev, pager, next, jumper"
            @current-change="onFeedPage"
          />
        </div>
      </template>
    </template>

    <!-- 关注列表 -->
    <template v-else>
      <el-alert v-if="listError" :title="listError" type="error" show-icon :closable="false" />
      <el-empty
        v-else-if="!listLoading && !listItems.length"
        description="还没有关注任何用户（在用户中心关注后会出现在这里）"
      />
      <template v-else>
        <el-table v-loading="listLoading" :data="listItems" stripe style="width: 100%">
          <el-table-column label="用户" min-width="60%">
            <template #default="{ row }">
              <div class="user-cell">
                <el-avatar
                  :size="32"
                  shape="square"
                  :src="avatarSrc(row.avatar)"
                  @error="avatarErr(row.avatar)"
                >
                  {{ (row.username ?? '?').slice(0, 1) }}
                </el-avatar>
                <div class="user-main">
                  <router-link class="uname" :to="`/user/${row.uid}`">{{ row.username }}</router-link>
                  <div class="user-meta">
                    <span class="muted">UID {{ row.uid }}</span>
                    <span
                      v-if="statusOf(row)"
                      class="status-badge"
                      :title="statusOf(row)?.title"
                    >{{ statusOf(row)?.label }}</span>
                  </div>
                </div>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="100" align="center">
            <template #default="{ row }">
              <el-button
                link
                type="danger"
                size="small"
                :loading="busyUid === row.uid"
                @click="removeFollow(row)"
              >
                取消关注
              </el-button>
            </template>
          </el-table-column>
        </el-table>
        <div class="pager">
          <el-button size="small" :disabled="listPage <= 1 || listLoading" @click="stepList(-1)">
            上一页
          </el-button>
          <span class="muted">第 {{ listPage }} 页</span>
          <el-button size="small" :disabled="listLoading || !listItems.length" @click="stepList(1)">
            下一页
          </el-button>
        </div>
        <p class="tip">关注列表接口不返回总人数，翻到末页后再点「下一页」会提示没有更多。</p>
      </template>
    </template>
  </div>
</template>

<style scoped>
.follow-page {
  min-height: 200px;
}
.toolbar {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 12px;
}
.page-title {
  font-size: 16px;
  font-weight: 600;
  color: var(--nga-txt0);
}
.toolbar .hint {
  font-size: 12px;
  color: var(--nga-txt2);
}
.spacer {
  flex: 1;
}
.feed-list {
  list-style: none;
  margin: 0;
  padding: 0;
  border: 1px solid var(--nga-border1);
  border-radius: 6px;
  background: var(--nga-bg1);
  min-height: 120px;
}
.feed {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 10px 12px;
  border-bottom: 1px solid var(--nga-border1);
}
.feed:last-child {
  border-bottom: none;
}
.feed-main {
  flex: 1;
  min-width: 0;
}
.feed-line {
  font-size: 14px;
  line-height: 1.6;
  color: var(--nga-txt1);
  word-break: break-word;
}
.uname {
  color: var(--nga-color-link);
  text-decoration: none;
  margin-right: 4px;
}
.uname:hover {
  text-decoration: underline;
}
.action {
  color: var(--nga-txt2);
  margin-right: 4px;
}
.subject {
  cursor: pointer;
}
.summary-fallback {
  display: inline;
}
.feed-meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  margin-top: 4px;
  font-size: 12px;
  color: var(--nga-txt2);
}
.muted {
  font-size: 12px;
  color: var(--nga-txt2);
}
.badge {
  padding: 0 4px;
  font-size: 11px;
  line-height: 1.5;
  border: 1px solid currentColor;
  border-radius: 3px;
}
.badge.t1 {
  color: var(--nga-color-primary);
}
.badge.t2 {
  color: var(--nga-color-link);
}
.badge.t3 {
  color: var(--nga-color-highlight);
}
.pager {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 12px;
  margin-top: 14px;
}
.tip {
  margin: 8px 0 0;
  text-align: center;
  font-size: 12px;
  color: var(--nga-txt2);
}
.user-cell {
  display: flex;
  align-items: center;
  gap: 10px;
}
.user-main {
  min-width: 0;
}
.user-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 2px;
}
.status-badge {
  padding: 0 4px;
  font-size: 11px;
  line-height: 1.5;
  color: var(--el-color-danger);
  border: 1px solid currentColor;
  border-radius: 3px;
}
@media (max-width: 768px) {
  .toolbar {
    flex-wrap: wrap;
  }
  .toolbar .hint {
    display: none;
  }
}
</style>
