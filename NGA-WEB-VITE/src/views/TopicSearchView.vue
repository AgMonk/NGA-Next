<script setup lang="ts">
/**
 * 主题/回复搜索页
 *
 * 本页是搜索请求的唯一执行页：
 * - 顶部导航 icon 进入时只带范围（fid/stid），**不执行搜索请求**，用户填写后再搜；
 *   此时还会把当前账号收藏的版面/合集默认列为备选范围（打「收藏」小标）；
 * - 主题列表页弹窗确认后带完整 query（key/type/recommend/范围），挂载即执行。
 *
 * 契约见 src/api/search.ts 与 NGA-WEB-API/documents/TopicListApi.md §3/§3.1。
 */
import { computed, onMounted, ref } from 'vue'
import { onBeforeRouteUpdate, useRoute, useRouter, type RouteLocationRaw } from 'vue-router'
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
</script>

<template>
  <div v-loading="loading" class="topic-search-view">
    <div class="page-head">
      <h2>主题/回复搜索</h2>
      <span v-if="searched" class="head-meta">当前类型：{{ typeLabel }}</span>
    </div>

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
.subject.red { color: #c58080; }
.subject.blue { color: #8080c5; }
.subject.green { color: #80c080; }
.subject.orange { color: #ffd280; }
.subject.silver { color: #b6b9c7; }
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
</style>
