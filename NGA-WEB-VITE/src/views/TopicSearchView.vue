<script setup lang="ts">
/**
 * 主题/回复搜索页
 *
 * 本页是搜索请求的唯一执行页：
 * - 顶部导航 icon 进入时只带范围（fid/stid），**不执行搜索请求**，用户填写后再搜；
 *   此时还会把当前账号收藏的版面/合集默认列为备选范围（打「收藏」小标）；
 * - 主题列表页弹窗确认后带完整 query（key/type/recommend/范围），挂载即执行。
 *
 * 页面地址 `/search`（原 `/topic-search`）。页面用标签分成两个互不干扰的入口：
 * - 「搜贴」：原有的主题/回复搜索（表单 + 结果）；
 * - 「搜人」：用户名 / UID 由用户显式选择，**不做形态自动判断**
 *   （NGA 用户名允许纯数字，与 uid 重叠，自动猜会跳错人）。
 *
 * 契约见 src/api/search.ts 与 NGA-WEB-API/documents/TopicListApi.md §3/§3.1。
 */
import { computed, onMounted, ref } from 'vue'
import { onBeforeRouteUpdate, useRoute, useRouter, type RouteLocationRaw } from 'vue-router'
import { ElMessage } from 'element-plus'
import TopicSearchForm from '@/components/TopicSearchForm.vue'
import BbsCodeRender from '@/components/BbsCodeRender.vue'
import {
  isExecutableQuery,
  parseSearchQuery,
  searchTopics,
  toSearchQuery,
  type SearchScopeOption,
  type SearchTopicRow,
  type TopicSearchParams,
  type TopicSearchRouteQuery,
} from '@/api/search'
import { fetchForumList } from '@/api/topicList'
import { parseSubForums } from '@/api/forum'
import { NgaApiError, NgaRateLimitError } from '@/api/http'
import { resolveUidByUsername } from '@/api/user'
import { useAccountsStore } from '@/stores/accounts'
import { useFavorForumsStore } from '@/stores/favorForums'
import { decodeHtmlEntities } from '@/utils/html'
import { fmtRelative, fmtUnixTime, isStaleDate } from '@/utils/format'
import { titleStyleFromBit1, typeBadges, unpackTopicMisc } from '@/utils/topicMisc'
import { authorDisplayName, isAnonymousAuthor } from '@/utils/anonymous'

const route = useRoute()
const router = useRouter()
const accounts = useAccountsStore()

const PAGE_SIZE = 35

const current = ref<TopicSearchParams>(parseSearchQuery(route.query as TopicSearchRouteQuery))
const scopeOptions = ref<SearchScopeOption[]>([])
const rows = ref<SearchTopicRow[]>([])
const total = ref<number | null>(null)
const page = ref(current.value.page ?? 1)
const loading = ref(false)
const searched = ref(false)
const errorText = ref('')
let lastQueryKey = ''
/**
 * 是否「从顶部导航进入」（首帧 query 无关键词）。
 *
 * 收藏候选项只在导航入口保留：弹窗入口进来就有明确关键词+范围，
 * 再铺一屏收藏只会干扰；而导航入口后续连续搜索时，收藏列表继续可用。
 */
const enteredWithoutKey = !current.value.key

/** 页面标题：依据 query 的搜索类型 */
const typeLabel = computed(() =>
  current.value.type === 'reply' ? '回复' : current.value.type === 'content' ? '正文' : '标题',
)

/** 根据范围 query 拉取候选名称（当前版面 + 子版面 + 子合集）；不触发搜索请求 */
async function loadScopeOptions(params: TopicSearchParams) {
  // 顶部导航进入时，当前账号收藏的版面/合集默认作为备选范围
  const favOpts = enteredWithoutKey ? await loadFavorScopeOptions() : []
  const favOf = (id: string, kind: 'forum' | 'set') => favOpts.find((o) => o.id === id && o.kind === kind)
  const opts: SearchScopeOption[] = []
  const stid = params.scope.stid
  if (stid) {
    try {
      const d = await fetchForumList({ stid }, 1)
      const f = d.__F as { name?: string; set_topic_subject?: string } | undefined
      const name = decodeHtmlEntities(f?.set_topic_subject) || decodeHtmlEntities(f?.name) || `合集 ${stid}`
      opts.push({ id: stid, name, kind: 'set', fromFavor: !!favOf(stid, 'set') })
    } catch {
      opts.push({ id: stid, name: `合集 ${stid}`, kind: 'set', fromFavor: !!favOf(stid, 'set') })
    }
  } else if (params.scope.fids.length) {
    const first = params.scope.fids[0]
    try {
      const d = await fetchForumList({ fid: first }, 1)
      const f = d.__F as { name?: string; sub_forums?: unknown } | undefined
      opts.push({
        id: first,
        name: decodeHtmlEntities(f?.name) || `版面 ${first}`,
        kind: 'forum',
        fromFavor: !!favOf(first, 'forum'),
      })
      for (const s of parseSubForums(f?.sub_forums)) {
        opts.push({
          id: String(s.id),
          name: s.name,
          kind: s.isSet ? 'set' : 'forum',
          fromFavor: !!favOf(String(s.id), s.isSet ? 'set' : 'forum'),
        })
      }
    } catch {
      opts.push({ id: first, name: `版面 ${first}`, kind: 'forum', fromFavor: !!favOf(first, 'forum') })
    }
    for (const fid of params.scope.fids.slice(1)) {
      if (!opts.some((o) => o.id === fid)) {
        const fav = favOf(fid, 'forum')
        opts.push({ id: fid, name: fav?.name ?? `版面 ${fid}`, kind: 'forum', fromFavor: !!fav })
      }
    }
  }
  for (const o of favOpts) {
    if (!opts.some((x) => x.id === o.id && x.kind === o.kind)) opts.push(o)
  }
  scopeOptions.value = opts
}

/**
 * 当前账号收藏的版面/合集 → 备选搜索范围。
 *
 * 收藏条目形态（`api/forum.ts: FavorForum`，实测）：版面 `{id, fid, name}`、合集 `{id, stid, name}`
 * （合集不带 `fid`）。这里按 `stid` 有无判 kind，`id` 统一转字符串（fid 可为负，个人版面）。
 * 未登录 / 拉取失败时返回空数组——搜索页不因收藏拉不到而报错。
 */
async function loadFavorScopeOptions(): Promise<SearchScopeOption[]> {
  const uid = accounts.activeUid
  if (!uid) return []
  const favorites = useFavorForumsStore()
  if (!favorites.cached(uid)) {
    try {
      await favorites.fetch()
    } catch {
      return []
    }
  }
  const groups = favorites.cached(uid) ?? []
  const out: SearchScopeOption[] = []
  for (const group of groups) {
    for (const f of group) {
      const isSet = f.stid !== undefined && f.stid !== null && String(f.stid) !== ''
      const id = String(isSet ? f.stid : f.fid ?? '')
      if (!id || id === 'undefined') continue
      const kind: SearchScopeOption['kind'] = isSet ? 'set' : 'forum'
      if (out.some((o) => o.id === id && o.kind === kind)) continue
      const name = decodeHtmlEntities(f.name) || `${isSet ? '合集' : '版面'} ${id}`
      out.push({ id, name, kind, fromFavor: true })
    }
  }
  return out
}

async function doSearch(params: TopicSearchParams) {
  if (!accounts.active) {
    errorText.value = '请先在右上角导入账号 Cookie'
    return
  }
  loading.value = true
  errorText.value = ''
  searched.value = true
  try {
    const res = await searchTopics({ ...params, page: page.value })
    rows.value = res.rows
    total.value = res.total
  } catch (e) {
    if (e instanceof NgaRateLimitError) errorText.value = e.message
    else if (e instanceof NgaApiError) errorText.value = `搜索失败：${e.message}`
    else errorText.value = `搜索失败：${String(e)}`
  } finally {
    loading.value = false
  }
}

/** query 变化：恢复表单状态；仅「关键字 + 范围」齐全时执行搜索 */
function applyQuery(q: TopicSearchRouteQuery) {
  const params = parseSearchQuery(q)
  current.value = params
  page.value = params.page ?? 1
  void loadScopeOptions(params)
  if (!isExecutableQuery(q)) {
    searched.value = false
    rows.value = []
    total.value = null
    lastQueryKey = ''
    return
  }
  const key = JSON.stringify(toSearchQuery(params))
  if (key === lastQueryKey) return
  lastQueryKey = key
  void doSearch(params)
}

onMounted(() => applyQuery(route.query as TopicSearchRouteQuery))
onBeforeRouteUpdate((to) => {
  applyQuery(to.query as TopicSearchRouteQuery)
})

function onSubmit(params: TopicSearchParams) {
  const q = toSearchQuery(params)
  // 先登记 key，避免 router.replace 触发 onBeforeRouteUpdate 时重复请求
  lastQueryKey = JSON.stringify(q)
  page.value = 1
  void doSearch({ ...params, page: 1 })
  void router.replace({ name: 'topic-search', query: q })
}

function onPageChange(p: number) {
  void router.replace({
    name: 'topic-search',
    query: { ...(route.query as TopicSearchRouteQuery), page: String(p) },
  })
}

function titleClass(row: { topic_misc?: string | number }): string {
  const st = titleStyleFromBit1(unpackTopicMisc(row.topic_misc).bit1)
  return [st.color ?? '', st.bold ? 't-bold' : ''].join(' ').trim()
}

function rowSubject(row: {
  subject?: unknown
  parent?: { '0'?: number; '1'?: number; '2'?: string } | (number | string)[]
}): string {
  if (typeof row.subject === 'string' && row.subject && row.subject !== 'false') return row.subject
  const p = row.parent
  const pName = Array.isArray(p) ? p[2] : p?.['2']
  return (pName && String(pName)) || '[合集子主题]'
}

/**
 * 回复命中摘要：`__P.content` 为 BBCode 原文，交给 BbsCodeRender 渲染
 * （纯文本截断会把加粗/引用/表情/图片全丢掉，用户要求渲染原样）。
 */
function replyContent(row: { __P?: { content?: string } }): string {
  return row.__P?.content ? String(row.__P.content) : ''
}

/** 回复命中的 pid（跳转到该回复用） */
function replyPid(row: { __P?: { pid?: number } }): number | undefined {
  const pid = Number(row.__P?.pid)
  return Number.isFinite(pid) && pid > 0 ? pid : undefined
}

/**
 * 主题标题点击 → 站内详情页。
 *
 * - 回复命中（`__P.pid` 存在）：带 `pid` query，详情页经官方 `to=1` 定位换算页码；
 * - 主题命中：直接进详情页第一页。
 * 原 `tpcurl` 外链行为废弃（tpcurl 仅入口行出现，站内语义由 type 位/路由承担）。
 */
/** 标题与「跳转到该回复」共用的导航目标（命中回复带 pid，详情页走 to=1 定位） */
function topicLink(row: { tid?: number; __P?: { pid?: number } }): RouteLocationRaw {
  if (!row.tid) return { name: route.name ?? 'topic-search', params: route.params, query: route.query }
  const pid = Number(row.__P?.pid)
  return {
    name: 'topic-read',
    params: { tid: String(row.tid) },
    ...(Number.isFinite(pid) && pid > 0 ? { query: { pid: String(pid) } } : {}),
  }
}

function openTopic(row: { tid?: number; __P?: { pid?: number } }) {
  if (!row.tid) return
  void router.push(topicLink(row))
}

/** 「跳转到该回复」：与点标题同一条 to=1 路径，语义上明确指向楼层 */
function openReply(row: { tid?: number; __P?: { pid?: number } }) {
  openTopic(row)
}

/**
 * 分页总数：回复搜索服务端不返回 `__ROWS`（total 为 null），
 * 但 el-pagination 需要 total 才能算页数。此时按「已知页 + 是否满页」推出下界，
 * 保证上/下一页与页码可用（末页仍显示为当前页+1，点进去为空即到底）。
 */
const pagerTotal = computed(() => {
  if (total.value !== null) return total.value
  const hasNext = rows.value.length >= PAGE_SIZE
  return (page.value + (hasNext ? 1 : 0)) * PAGE_SIZE
})

/* ── 找人（用户名 / UID 由用户显式选择，不做形态判断）──────────────── */

/**
 * 查找方式：`username` 走 `ucp get&username=` 反查 uid；`uid` 直接跳转。
 *
 * **必须由用户选择**：NGA 用户名允许纯数字，与 uid 形态完全重叠，自动判断
 * （`/^\d+$/` 当 uid）会把数字用户名的输入当 uid 直接跳错人。因此这里
 * 一律按所选方式解释输入，不做任何推断或兜底改判。
 */
/** 当前标签：搜贴 / 搜人（本地状态，不写进 query，避免污染搜索条件） */
const activeTab = ref<'topic' | 'user'>('topic')

const findMode = ref<'username' | 'uid'>('username')
const findInput = ref('')
const findBusy = ref(false)

const findPlaceholder = computed(() =>
  findMode.value === 'uid' ? '输入数字 UID，如 39841854' : '输入用户名（中文 / 英文 / 纯数字均可）',
)

async function onFind() {
  const value = findInput.value.trim()
  if (!value) {
    ElMessage.warning(findMode.value === 'uid' ? '请输入 UID' : '请输入用户名')
    return
  }
  if (findBusy.value) return
  if (findMode.value === 'uid') {
    // UID 只能是数字；纯数字用户名请切到「用户名」，这里不自动改判
    if (!/^\d+$/.test(value)) {
      ElMessage.error('UID 只能是纯数字；纯数字用户名请先切到「用户名」')
      return
    }
    void router.push({ name: 'user-center', params: { uid: value } })
    return
  }
  // 用户名反查走 ucp get（需登录态），频率受限：api/user.ts 内已做缓存与在途复用
  if (!accounts.active) {
    ElMessage.warning('按用户名查找需要登录态：请先在右上角导入账号 Cookie（按 UID 查找不需要）')
    return
  }
  findBusy.value = true
  try {
    const uid = await resolveUidByUsername(value)
    void router.push({ name: 'user-center', params: { uid } })
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : String(e))
  } finally {
    findBusy.value = false
  }
}
</script>

<template>
  <div v-loading="loading" class="topic-search-view">
    <div class="page-head">
      <h2>搜索</h2>
      <span v-if="searched && activeTab === 'topic'" class="head-meta">当前类型：{{ typeLabel }}</span>
    </div>

    <!-- 搜贴 / 搜人 用标签分开：两者互不干扰，搜贴保留原有「导航进只有范围、不自动请求」的行为 -->
    <el-tabs v-model="activeTab" class="search-tabs">
      <el-tab-pane label="搜贴" name="topic">
        <TopicSearchForm :initial="current" :options="scopeOptions" :submitting="loading" @submit="onSubmit" />

        <el-alert v-if="errorText" type="warning" :title="errorText" show-icon :closable="false" class="result-alert" />

        <template v-if="searched && !errorText">
          <div class="result-head">
            <span v-if="total !== null">共 {{ total }} 条结果</span>
            <span v-else>回复搜索不提供总数</span>
          </div>
          <el-table v-if="rows.length" :data="rows" stripe style="width: 100%">
            <el-table-column label="回复" width="76" prop="replies" align="center" />
            <el-table-column label="主题" min-width="55%">
              <template #default="{ row }">
                <div class="subj-row">
                  <router-link class="subject nga-link" :class="titleClass(row)" :to="topicLink(row)">
                    {{ rowSubject(row) }}
                  </router-link>
                  <span v-if="row.recommend" class="tag">精</span>
                  <span
                    v-for="b in typeBadges(row.type)"
                    :key="b.key"
                    class="st-badge"
                    :class="b.kind"
                  >{{ b.label }}</span>
                </div>
                <div v-if="current.type === 'reply' && replyContent(row)" class="reply-block">
                  <div class="reply-block-head">
                    <span class="muted">回复 {{ replyPid(row) ? `#${row.__P?.pid}` : '' }}</span>
                    <el-button link type="primary" size="small" class="reply-jump" @click.stop="openReply(row)">
                      跳转到该回复
                    </el-button>
                  </div>
                  <div class="reply-body">
                    <BbsCodeRender :bbcode="replyContent(row)" />
                  </div>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="作者" width="150">
              <template #default="{ row }">
                <!-- 匿名作者（authorid<0 / author 仍是 #anony_*）：换成中文匿名名并标注，不可点 -->
                <span v-if="isAnonymousAuthor(row)" class="author anon-author" title="匿名作者">
                  {{ authorDisplayName(row) }}
                  <span class="st-badge anon">匿名</span>
                </span>
                <router-link
                  v-else
                  class="author u-link"
                  :to="{ name: 'user-center', params: { uid: String(row.authorid) } }"
                >{{ row.author }}</router-link>
                <div class="muted time" :class="{ 'stale-date': isStaleDate(row.postdate) }">
                  <el-tooltip :content="`发布：${fmtUnixTime(row.postdate)}`" placement="top">
                    <span>{{ fmtRelative(row.postdate) }}</span>
                  </el-tooltip>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="最后回复" width="150">
              <template #default="{ row }">
                <span class="muted">{{ row.lastposter || '—' }}</span>
                <div class="muted time" :class="{ 'stale-date': isStaleDate(row.lastpost) }">
                  <el-tooltip :content="`最后回复：${fmtUnixTime(row.lastpost)}`" placement="top">
                    <span>{{ fmtRelative(row.lastpost) }}</span>
                  </el-tooltip>
                </div>
              </template>
            </el-table-column>
          </el-table>
          <el-empty v-else description="无匹配结果" />

          <div class="pager">
            <el-pagination
              v-model:current-page="page"
              :page-size="PAGE_SIZE"
              :total="pagerTotal"
              :layout="total !== null ? 'prev, pager, next, total' : 'prev, pager, next'"
              background
              @current-change="onPageChange"
            />
          </div>
        </template>

        <el-empty v-else-if="!searched" description="填写条件后点击搜索" />
      </el-tab-pane>

      <!-- 搜人：方式由用户显式选择（用户名允许纯数字，不做自动判断） -->
      <el-tab-pane label="搜人" name="user">
        <div class="find-user">
          <div class="find-row">
            <el-radio-group v-model="findMode" size="small">
              <el-radio-button value="username">用户名</el-radio-button>
              <el-radio-button value="uid">UID</el-radio-button>
            </el-radio-group>
            <el-input
              v-model="findInput"
              class="find-input"
              size="small"
              :placeholder="findPlaceholder"
              clearable
              @keyup.enter="onFind"
            >
              <template #append>
                <el-button :loading="findBusy" @click="onFind">找人</el-button>
              </template>
            </el-input>
          </div>
          <div class="find-hint muted">
            用户名允许纯数字，系统不会替你猜：数字要当 UID 用请先切到「UID」，否则一律按用户名反查。
            按用户名查找需登录态（走 <code>ucp get&username=</code>），按 UID 查找不需要。
          </div>
        </div>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<style scoped>
.topic-search-view {
  min-height: 200px;
}
.page-head {
  display: flex;
  align-items: baseline;
  gap: 12px;
  margin-bottom: 12px;
}
.page-head h2 {
  margin: 0;
  font-size: 18px;
}
.head-meta,
.result-head {
  font-size: 12px;
  color: var(--nga-txt2);
}
.result-alert,
.result-head {
  margin-top: 12px;
}
.result-head {
  margin-bottom: 8px;
}
.subject {
  cursor: pointer;
  font-size: 14px;
}
.subject.red { color: var(--nga-title-red, #d00); }
.subject.blue { color: var(--nga-title-blue, #06b); }
.subject.green { color: var(--nga-title-green, #3d9f0e); }
.subject.orange { color: var(--nga-title-orange, #a06700); }
.subject.silver { color: var(--nga-title-silver, #888); }
.subject.t-bold { font-weight: 700; }
.subj-row {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 6px;
}
.tag {
  font-size: 12px;
  border: 1px solid var(--nga-color-highlight);
  border-radius: 3px;
  padding: 0 4px;
}
.st-badge {
  font-size: 11px;
  border: 1px solid;
  border-radius: 3px;
  padding: 0 4px;
}
.st-badge.warn { color: var(--nga-color-danger); border-color: var(--nga-color-danger); }
.st-badge.info { color: var(--nga-color-primary); border-color: var(--nga-color-primary); }
.st-badge.mute { color: var(--nga-txt2); border-color: var(--nga-txt2); }
/* 回复命中的正文：渲染 BBCode 原文（引用/加粗/表情/图片都能看到） */
.reply-block {
  margin-top: 6px;
  padding: 6px 8px;
  border-left: 2px solid var(--el-border-color);
  background: var(--el-fill-color-lighter);
  border-radius: 3px;
}
.reply-block-head {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 2px;
}
.reply-jump {
  font-size: 12px;
  padding: 0;
  height: auto;
}
.reply-body {
  font-size: 13px;
  line-height: 1.6;
  color: var(--nga-txt1, #f0edf2);
  word-break: break-word;
}
.author {
  color: var(--nga-txt1);
}
/* 匿名作者：名字不可点 + 小徽章 */
.author.anon-author {
  cursor: default;
}
.st-badge.anon {
  margin-left: 4px;
  padding: 0 3px;
  font-size: 11px;
  color: var(--nga-color-highlight, #efb973);
  border: 1px solid currentColor;
  border-radius: 3px;
}
.u-link {
  cursor: pointer;
}
.u-link:hover {
  text-decoration: underline;
}
.stale-date { color: var(--nga-color-danger); }
.muted { color: var(--nga-txt2); font-size: 12px; }
.muted.time { margin-top: 2px; }
.pager {
  display: flex;
  justify-content: center;
  margin-top: 16px;
}
/* 搜人：标签页内的单行查询栏（标签已把「搜贴 / 搜人」分开，不再套独立卡片） */
.find-user {
  padding: 4px 0 0;
}
.find-row {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.find-input {
  width: 340px;
  max-width: 100%;
}
.find-hint {
  margin-top: 6px;
  line-height: 1.5;
}
</style>
