<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter, type RouteLocationRaw } from 'vue-router'
import {
  fetchAuthorTopics,
  fetchForumList,
  normalizeTopicRows,
  type AuthorReplyExcerpt,
  type ForumListData,
  type ForumTarget,
  type OrderBy,
  type TopicRow,
} from '@/api/topicList'
import { NgaApiError, NgaRateLimitError } from '@/api/http'
import { useAccountsStore } from '@/stores/accounts'
import { useSettingsStore } from '@/stores/settings'
import { fetchTopic } from '@/api/topicRead'
import { fetchUcpUsername, resolveUidByUsername } from '@/api/user'
import { fmtRelative, fmtUnixTime, isStaleDate } from '@/utils/format'
import { decodeHtmlEntities } from '@/utils/html'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Star, StarFilled } from '@element-plus/icons-vue'
import ForumIcon from '@/components/ForumIcon.vue'
import SubForumsDialog from '@/components/SubForumsDialog.vue'
import PrivilegeDialog from '@/components/PrivilegeDialog.vue'
import TopicSearchDialog from '@/components/TopicSearchDialog.vue'
import BbsCodeRender from '@/components/BbsCodeRender.vue'
import { toSearchQuery, type SearchScopeOption, type TopicSearchParams } from '@/api/search'
import { topicRowBadges, isEntryRow, isSetEntryRow, titleStyleFromBit1, unpackTopicMisc } from '@/utils/topicMisc'
import { authorDisplayName, isAnonymousAuthor } from '@/utils/anonymous'
import { useForumNamesStore } from '@/stores/forumNames'
import { useFavorForumsStore } from '@/stores/favorForums'
import { favorAdd, favorDel, parseSubForums, type SubForumEntry } from '@/api/forum'
import BlockedPlaceholder from '@/components/BlockedPlaceholder.vue'
import { useBlockFilterStore } from '@/stores/blockFilter'
import { stripSubjectTags } from '@/utils/subjectTags'

/** 表格行：作者回复检索会多带 `__P`（命中的那条回复） */
type Row = TopicRow & { __P?: AuthorReplyExcerpt }

const route = useRoute()
const router = useRouter()
const accounts = useAccountsStore()
const settings = useSettingsStore()
const forumNames = useForumNamesStore()

/**
 * 当前定位目标：普通版面用 `route.params.fid`，合集用 `route.params.stid`
 * （合集必须走独立 stid 参数，见 api/topicList.ts 的 ForumTarget 说明）。
 */
const fid = computed(() => String(route.params.fid ?? ''))
const stid = computed(() => String(route.params.stid ?? ''))
/** 是否为合集主题 */
const isSet = computed(() => !!stid.value)

/* ── 作者发言列表模式（楼层「用户」下拉：用户主题/用户回复/本版主题/本版精华/本版回复）── */
/** 作者 uid（`/user/:uid/topics|replies`）；普通版面/合集页为空 */
const authorUid = computed(() => String(route.params.uid ?? ''))
/** 回复视角（searchpost=1）：行是「该用户回复过的主题」 */
const isAuthorReplies = computed(() => route.name === 'user-replies')
const isAuthorMode = computed(
  () => !!authorUid.value && (route.name === 'user-topics' || route.name === 'user-replies'),
)
/** 作者模式限定的版面（本版主题/本版精华/本版回复带 fid） */
const authorFid = computed(() => (typeof route.query.fid === 'string' ? route.query.fid : ''))
/** 作者模式「仅精华」 */
const authorRecommend = computed(() => route.query.recommend === '1')
/** 作者模式版面名（作者检索响应不带 __F，按 fid 单独查一次） */
const authorForumName = ref('')
/** 作者用户名（路由只有 uid；用与 IP 属地相同的 ucp 请求回填，取不到回退显示 UID） */
const authorName = ref('')
const authorLabel = computed(() => authorName.value || `UID ${authorUid.value}`)
/** 定位参数：合集用 stid，否则用 fid */
const target = computed<ForumTarget>(() =>
  isSet.value ? { stid: stid.value } : { fid: fid.value },
)
/** 用于展示与收藏判定的标识 */
const targetId = computed(() => (isSet.value ? stid.value : fid.value))
const forumName = ref('')
/**
 * 合集页的父版面（thread.php?stid=X 的 __F.fid / __F.name），用于面包屑「版面」级。
 * 官方导航同款：fid=541「游戏专版/合集」 → stid=35925536「独立游戏」（实测 2026-12-09）。
 * 普通版面页不需要父级，parentFid 为空。
 */
const parentFid = ref('')
const parentName = ref('')
/** 面包屑跳转目标：点当前层级回到列表第一页；合集多一级父版面 */
const parentCrumbTo = computed<RouteLocationRaw>(() => ({
  name: 'topic-list', params: { fid: parentFid.value }, query: {},
}))
const currentCrumbTo = computed<RouteLocationRaw>(() => (isSet.value
  ? { name: 'topic-list-set', params: { stid: stid.value }, query: {} }
  : { name: 'topic-list', params: { fid: fid.value }, query: {} }))
const topics = ref<Row[]>([])
/**
 * 本地屏蔽过滤（`ucp get_block_word` 的两行规则，服务端不下发过滤结果）：
 * 表格只渲染未命中项，命中项在表格上方的折叠条里按「已屏蔽」列出，可一次性展开。
 * 原始 `topics` 不动，保证回复数、分页与服务端一致。
 */
const blockFilter = useBlockFilterStore()
const showBlocked = ref(false)
/**
 * 用户页（该用户的主题 / 该用户的回复）不做本地屏蔽：
 * 进这两个页面就是为了看这个人在发什么，折叠掉他的内容等于把页面清空。
 */
const blockEnabled = computed(() => route.name !== 'user-topics' && route.name !== 'user-replies')
const topicViews = computed(() =>
  topics.value.map((row, i) => ({
    key: `${row.tid}-${i}`,
    row,
    // 版面/合集入口行不是主题，按关键词屏蔽没有意义，直接放行
    hits: !blockEnabled.value || isEntryRow(row.type) ? [] : blockFilter.matchTopic(row),
  })),
)
const visibleTopics = computed(() => topicViews.value.filter((v) => !v.hits.length).map((v) => v.row))
const blockedTopicViews = computed(() => topicViews.value.filter((v) => v.hits.length))
function exemptTopic(v: { row: Row }) {
  blockFilter.exemptOnce(`tid:${v.row.tid}`)
}
function openBlockRules() {
  void router.push({ name: 'settings', query: { tab: 'privacy' } })
}
/** 版面列表的默认页大小（服务端 `__T__ROWS_PAGE` 缺失时兜底） */
const PAGE_SIZE = 35
/** 总条数：作者回复检索不返回 __ROWS → null（分页按已知页推下界） */
const total = ref<number | null>(0)
// 官方默认按最后回复降序展示（thread.php 不带 order_by 的自然序）
const page = ref(Number(route.query.page ?? 1) || 1)
const orderBy = ref<OrderBy>((route.query.order_by as OrderBy) || 'lastpostdesc')
// 精华区模式（版面：thread.php?recommend=1；合集：thread.php?key=&content=36&stid=）
const recommend = ref(route.query.recommend === '1')
/**
 * 合集精华模式（官方 `common.js:166 digest(fid,stid)`：合集没有 `recommend` 语义，
 * 用 `key=&content=36&stid=` 过滤精华）。URL 用 `content=36` 表达，便于分享/回退。
 */
const contentDigest = ref(route.query.content === '36')
/** 服务端页大小（`__T__ROWS_PAGE`）：作者检索/回复检索不一定等于版面的 35 */
const pageSize = ref(PAGE_SIZE)
// 子版面列表与弹窗（__F.sub_forums）
const subForums = ref<SubForumEntry[]>([])
const subDialogVisible = ref(false)
// 权限信息弹窗
const privDialogVisible = ref(false)
// 主题/回复搜索弹窗（确认后跳转到搜索页执行）
const searchDialogVisible = ref(false)
/** 搜索范围候选：当前版面/合集 + 已加载的子版面/子合集；合集按实测为独占模式 */
const searchScopeOptions = computed<SearchScopeOption[]>(() => {
  if (isSet.value) {
    return [{ id: stid.value, name: forumName.value || `合集 ${stid.value}`, kind: 'set' }]
  }
  const opts: SearchScopeOption[] = [
    { id: fid.value, name: forumName.value || `版面 ${fid.value}`, kind: 'forum' },
  ]
  for (const s of subForums.value) {
    opts.push({ id: String(s.id), name: s.name, kind: s.isSet ? 'set' : 'forum' })
  }
  return opts
})
/** 弹窗默认值：默认勾选当前版面/合集 */
const searchInitial = computed<TopicSearchParams>(() => ({
  key: '',
  type: 'title',
  recommend: false,
  scope: isSet.value ? { stid: stid.value, fids: [] } : { fids: fid.value ? [fid.value] : [] },
}))
function onSearchSubmit(params: TopicSearchParams) {
  void router.push({ name: 'topic-search', query: toSearchQuery(params) })
}
// 收藏状态（favorForums store 缓存判定）
const favorStore = useFavorForumsStore()
const favored = computed(() => favorStore.isFavored(accounts.activeUid, targetId.value))
const favorBusy = ref(false)
/** 图标化收藏按钮的提示文案：合集/版面分别表述 */
const favorTip = computed(() => `${favored.value ? '取消收藏' : '收藏'}${isSet.value ? '合集' : '版面'}`)

async function toggleFavor() {
  if (favorBusy.value) return
  // 取消收藏为破坏性操作，需二次确认（与「收藏版面」页保持一致）
  if (favored.value) {
    try {
      await ElMessageBox.confirm(
        `确定取消收藏「${forumName.value || `fid ${targetId.value}`}」？`,
        '取消收藏',
        { type: 'warning' },
      )
    } catch {
      return
    }
  }
  favorBusy.value = true
  try {
    // 合集用 stid=，普通/个人版面（含负 fid=-uid）用 fid=
    // （ucp.js:385 个人版面权威形态；负 fid 曾被误判为合集传 stid=，个人版面收藏会出错）
    const favTarget = isSet.value ? { stid: stid.value } : { fid: fid.value }
    const msg = favored.value
      ? await favorDel(favTarget)
      : await favorAdd(favTarget)
    favorStore.invalidate(accounts.activeUid)
    void favorStore.fetch()
    ElMessage.success(msg)
  } catch (e) {
    const msg = e instanceof Error ? e.message : String(e)
    // "你已经收藏了这个版面"：重复收藏提示（非致命），刷新缓存使按钮态对齐
    if (msg.includes('已经收藏')) {
      favorStore.invalidate(accounts.activeUid)
      void favorStore.fetch()
      ElMessage.info('该版面已在收藏中')
      return
    }
    ElMessage.error(msg)
  } finally {
    favorBusy.value = false
  }
}
const loading = ref(false)
const errorText = ref('')

/**
 * 版头主题（`__F.topped_topic` 是版头主题的 tid，列表接口本身不带标题/正文）。
 * 标题与主楼 BBCode 需再取一次 `read.php?tid=`；失败不阻塞列表，只是不显示折叠框。
 */
interface ForumHeaderTopic {
  tid: number
  subject: string
  content: string
}
const forumHeader = ref<ForumHeaderTopic | null>(null)
/** 版头当前是否展开（初始值由设置「版头折叠」决定） */
const forumHeaderExpanded = ref(false)
/** 请求序号：翻页/切版面时丢弃迟到的旧版头响应 */
let forumHeaderSeq = 0
/**
 * 版头内容的内存缓存（tid → 标题/正文）。
 *
 * 版头是版面级配置，翻页、切排序都不会变，而 `read.php?tid=` 是一次完整楼层请求。
 * 缓存后：翻页只复用内存里的内容，**只有工具条「刷新」/ Shift+R 才重新拉取**（见 `load` 的 force 参数）。
 * 只存内存（刷新页面即丢），不落 localStorage——版头是可变内容，不该跨会话陈旧。
 */
const forumHeaderCache = new Map<number, ForumHeaderTopic>()

/** 撤掉当前版头（切版面时用，避免上一版的版头短暂留在新版面列表上） */
function clearForumHeader() {
  forumHeaderSeq++
  forumHeader.value = null
  forumHeaderExpanded.value = false
}

function toggleForumHeader() {
  if (forumHeader.value) forumHeaderExpanded.value = !forumHeaderExpanded.value
}

/**
 * 取版头内容：命中缓存直接复用（不闪、不发请求）；`force` 时强制重取（用户主动刷新）。
 */
async function loadForumHeader(tidValue: unknown, force = false) {
  const tid = Number(tidValue) || 0
  const seq = ++forumHeaderSeq
  if (!tid) {
    forumHeader.value = null
    forumHeaderExpanded.value = false
    return
  }
  // 换了版面：先撤掉上一版的版头（同版面翻页则原样保留，不闪）
  const sameAsBefore = forumHeader.value?.tid === tid
  if (!sameAsBefore) {
    forumHeader.value = null
    forumHeaderExpanded.value = false
  }
  const cached = forumHeaderCache.get(tid)
  if (cached && !force) {
    if (seq === forumHeaderSeq) forumHeader.value = cached
    return
  }
  try {
    // 版头主题通常只有主楼；这里取第 1 页即可，不跟随分页
    const detail = await fetchTopic(tid, 1)
    if (seq !== forumHeaderSeq) return
    const main = detail.items.find((i) => i.lou === 0) ?? detail.items[0]
    const header: ForumHeaderTopic = {
      tid,
      subject: detail.subject || `主题 ${tid}`,
      content: main?.content ?? '',
    }
    forumHeaderCache.set(tid, header)
    forumHeader.value = header
    // 「版头折叠」只决定初始状态；用户手动展开/折叠后不再被设置强制覆盖
    if (!sameAsBefore) forumHeaderExpanded.value = !settings.settings.forumHeaderCollapsed
  } catch {
    if (seq !== forumHeaderSeq) return
    // 版头是附加信息：取不到（无权限/主题已删/限流）时优先用旧缓存，否则静默隐藏
    forumHeader.value = forumHeaderCache.get(tid) ?? null
  }
}

/**
 * @param forceRefresh 重新拉取版头（工具条「刷新」/ Shift+R）；翻页、切排序走缓存
 */
async function load(forceRefresh = false) {
  if (isAuthorMode.value) {
    await loadAuthor()
    return
  }
  if (!targetId.value) return
  if (!accounts.active) {
    errorText.value = '请先在右上角导入账号 Cookie'
    return
  }
  // 屏蔽规则随账号拉取（同一账号只请求一次）
  void blockFilter.ensure(accounts.activeUid)
  loading.value = true
  errorText.value = ''
  try {
const data: ForumListData = recommend.value
      ? await fetchForumList(target.value, page.value, orderBy.value, true)
      : contentDigest.value
        ? await fetchForumList(target.value, page.value, orderBy.value, false, 36)
        : await fetchForumList(target.value, page.value, orderBy.value)
    // __output=8 的 __T 可能是对象键形态（{"0":row,...}），归一为数组并对文本字段反转义
    const rows: TopicRow[] = normalizeTopicRows(data.__T)
    topics.value = dedupByTid(rows)
    total.value = data.__ROWS ?? 0
    pageSize.value = Number(data.__T__ROWS_PAGE) > 0 ? Number(data.__T__ROWS_PAGE) : 35
    const f = data.__F as {
      name?: string
      fid?: number | string
      set_topic_subject?: string
      set_topic_tid?: number
      topped_topic?: number | string
      sub_forums?: unknown
    } | undefined
    const fName = decodeHtmlEntities(f?.name)
    const setSubject = decodeHtmlEntities(f?.set_topic_subject)
    if (isSet.value) {
      // 合集：__F 描述的是父版面（fid/name），真正的合集名在 set_topic_subject
      parentFid.value = f?.fid ? String(f.fid) : ''
      parentName.value = fName || (parentFid.value ? `版面 ${parentFid.value}` : '版面')
      forumName.value = setSubject || fName || `stid ${stid.value}`
    } else {
      parentFid.value = ''
      parentName.value = ''
      forumName.value = fName || `fid ${fid.value}`
    }
    // 标签页标题：显示版面/合集名称（router afterEach 默认写的是「主题列表」，此处覆盖；
    // 离开本页时 afterEach 会按目标路由 meta.title 重置，无残留）
    document.title = `${forumName.value} · NGA-Next Web`
    // 子版面列表（含合集条目；bit 判定可配置/合并状态）
    subForums.value = parseSubForums(f?.sub_forums)
    // 版头主题：列表响应只给 tid，标题与主楼正文再单独取（命中缓存则不发请求）
    void loadForumHeader(f?.topped_topic, forceRefresh)
    // 当前列表本身是合集（stid 进入）：合集名直接来自 __F，写入映射
    const setTid = f?.set_topic_tid
    if (setSubject && setTid) forumNames.setStidName(setTid, setSubject)
    // 行内 _STID 未命中的合集：按需查询（去重）
    void fetchMissingStidNames()
  } catch (e) {
    if (e instanceof NgaRateLimitError) errorText.value = e.message
    else if (e instanceof NgaApiError) errorText.value = e.message
    else errorText.value = `请求失败：${String(e)}`
  } finally {
    loading.value = false
  }
}

/**
 * 工具条「刷新」/ Shift+R：列表与版头内容都强制重取（版头平时走内存缓存）。
 */
function refresh() {
  if (loading.value) return
  void load(true)
}

/**
 * 作者发言列表：`thread.php?authorid=<uid>[&searchpost=1][&fid=][&recommend=1]`。
 * 与版面列表的差异（实测 2026-12-10）：
 * - 响应 `__F` 为空对象，版面名无从取得 → 有 fid 时另查一次版面名（失败不阻塞）；
 * - 回复检索不返回 `__ROWS`（total=null），分页按「已知页 + 是否满页」推下界；
 * - 回复检索每行带 `__P`（命中的那条回复），表格里渲染摘要 + 「跳转到该回复」。
 */
async function loadAuthor() {
  if (!accounts.active) {
    errorText.value = '请先在右上角导入账号 Cookie'
    return
  }
  void blockFilter.ensure(accounts.activeUid)
  loading.value = true
  errorText.value = ''
  // 用户名/版面名与列表请求无关：放在请求之前发起，查询失败（如「没有符合条件的结果」）时面包屑照样完整
  void loadAuthorName(authorUid.value)
  if (authorFid.value) void loadAuthorForumName(authorFid.value)
  try {
    const data = await fetchAuthorTopics({
      uid: authorUid.value,
      replies: isAuthorReplies.value,
      fid: authorFid.value || undefined,
      recommend: authorRecommend.value,
      page: page.value,
      orderBy: orderBy.value,
    })
    // 回复检索（searchpost=1）每行是一条回复（同一主题可连续出现多行、各带不同 `__P.pid`），
    // 不能按 tid / 标题+作者+发帖时间 去重——否则同一主题的回复会被折叠成一行（实测 uid=42997099
    // 第 1 页 20 条回复只被折叠成 2 个主题）。
    topics.value = (isAuthorReplies.value ? dedupReplyRows(data.rows) : dedupByTid(data.rows)) as Row[]
    total.value = data.total
    pageSize.value = data.pageSize
    subForums.value = []
    parentFid.value = ''
    parentName.value = ''
    forumName.value = authorForumName.value || (authorFid.value ? `版面 ${authorFid.value}` : '')
    const label = isAuthorReplies.value ? '回复过的话题' : '发布的主题'
    document.title = `${authorLabel.value} ${label}${authorFid.value ? ` · ${forumName.value}` : ''} · NGA-Next Web`
    void fetchMissingStidNames()
  } catch (e) {
    if (e instanceof NgaRateLimitError) errorText.value = e.message
    else if (e instanceof NgaApiError) errorText.value = e.message
    else errorText.value = `请求失败：${String(e)}`
  } finally {
    loading.value = false
  }
}

/** 作者名回填（同一 uid 只查一次；ucp 请求对同一 uid 在 api 层已缓存） */
let authorNameUid = ''
async function loadAuthorName(uidValue: string) {
  if (authorNameUid === uidValue) return
  authorNameUid = uidValue
  authorName.value = ''
  const name = await fetchUcpUsername(uidValue)
  if (authorNameUid !== uidValue) return
  authorName.value = name ?? ''
  const label = isAuthorReplies.value ? '回复过的话题' : '发布的主题'
  document.title = `${authorLabel.value} ${label}${authorFid.value ? ` · ${forumName.value}` : ''} · NGA-Next Web`
}

/** 作者模式的版面名（响应不带 __F；只读一次，失败用「版面 <fid>」兜底） */
let authorForumNameFid = ''
async function loadAuthorForumName(fidValue: string) {
  if (authorForumNameFid === fidValue) return
  authorForumNameFid = fidValue
  try {
    const d = await fetchForumList({ fid: fidValue }, 1)
    const f = d.__F as { name?: string } | undefined
    const name = decodeHtmlEntities(f?.name)
    if (!name) return
    authorForumName.value = name
    forumName.value = name
    const label = isAuthorReplies.value ? '回复过的话题' : '发布的主题'
    document.title = `${authorLabel.value} ${label} · ${name} · NGA-Next Web`
  } catch {
    // 版面名只是展示信息：取不到就保留「版面 <fid>」
  }
}

function syncQuery() {
  if (isAuthorMode.value) {
    // 作者模式：fid/recommend 属于筛选条件，翻页/排序时原样保留
    void router.replace({
      query: { ...route.query, page: String(page.value), order_by: orderBy.value },
    })
    return
  }
void router.replace({
    query: {
      page: String(page.value),
      order_by: orderBy.value,
      ...(recommend.value ? { recommend: '1' } : {}),
      ...(contentDigest.value ? { content: '36' } : {}),
    },
  })
}

function toggleRecommend() {
  if (isAuthorMode.value) {
    // 作者模式：仅精华靠 query 表达（与「本版精华」同一入口），由路由变化触发重新加载
    const q: Record<string, string | undefined> = { ...route.query, page: '1' }
    if (authorRecommend.value) delete q.recommend
    else q.recommend = '1'
    void router.push({ query: q })
    return
  }
if (isSet.value) {
    // 合集：精华走 content=36（与版面 recommend=1 是两套入口）
    contentDigest.value = !contentDigest.value
  } else {
    recommend.value = !recommend.value
  }
  page.value = 1
  syncQuery()
  void load()
}

/**
 * 精华开关展示态：
 * - 作者模式看 query（`recommend=1`）；
 * - 合集看 `content=36`；
 * - 普通版面看 `recommend=1`。
 */
const recommendOn = computed(() =>
  isAuthorMode.value ? authorRecommend.value : isSet.value ? contentDigest.value : recommend.value,
)

// 合集名映射（indexForums stid→name）预加载
forumNames.ensureLoaded()

/** 标题样式：官方 topic_misc _BIT1 位 → 颜色/加粗（common.js:7487-7498 渲染规则） */
function titleClass(row: { topic_misc?: string | number }): string {
  const st = titleStyleFromBit1(unpackTopicMisc(row.topic_misc).bit1)
  return [st.color ?? '', st.bold ? 't-bold' : ''].join(' ').trim()
}

/** 标题显示：服务端对部分合集子主题行返回 subject:false（布尔，11 形态）或字符串 "false"（8 形态 GBK 序列化），回退 parent 合集名 */
function rowSubject(row: {
  subject?: unknown
  parent?: { '0'?: number; '1'?: number; '2'?: string } | (number | string)[]
}): string {
  if (typeof row.subject === 'string' && row.subject && row.subject !== 'false') return row.subject
  const p = row.parent
  const pName = Array.isArray(p) ? p[2] : p?.['2']
  return (pName && String(pName)) || '[合集子主题]'
}

/** 重复行去重：NGA 服务端存在同内容不同 tid 的重复收录（置顶+列表/镜像重复），按 tid 与内容签名双判据 */
function dedupByTid(rows: TopicRow[]): TopicRow[] {
  const seenTid = new Set<number>()
  const seenSig = new Set<string>()
  return rows.filter((r) => {
    if (seenTid.has(r.tid)) return false
    seenTid.add(r.tid)
    // 内容签名：标题+作者+发帖时间（同内容不同 tid 的重复收录，如合集子主题镜像）
    const sig = `${r.subject}|${r.author}|${r.postdate}`
    if (seenSig.has(sig)) return false
    seenSig.add(sig)
    return true
  })
}

/**
 * 回复检索行去重：按命中回复 `__P.pid`（每条回复唯一）。
 * 同一主题下多条回复是不同行，不能按 tid / 内容签名折叠；缺 `__P.pid` 的行原样保留。
 */
function dedupReplyRows(rows: TopicRow[]): TopicRow[] {
  const seenPid = new Set<number>()
  return rows.filter((r) => {
    const pid = Number((r as Row).__P?.pid)
    if (!Number.isFinite(pid) || pid <= 0) return true
    if (seenPid.has(pid)) return false
    seenPid.add(pid)
    return true
  })
}

/**
 * 行内 stid：服务端解好的 topic_misc_var["2"] 优先，回退 unpack(topic_misc) 字段2
 * （与 Kotlin TopicMiscVar 对齐）。
 *
 * 合集入口行（type 位 15）服务端常只给 type、不给 stid；这种行自身的 tid 就是合集 id
 * （实测 2026-12-12 `/forum/-547859`：tid=39637406 → `/set/39637406`）。
 */
function rowStid(row: {
  tid?: number
  type?: number | string
  topic_misc_var?: Record<string, number>
  topic_misc?: string | number
}): number | undefined {
  const viaVar = row.topic_misc_var?.['2']
  if (viaVar) return viaVar
  const packed = unpackTopicMisc(row.topic_misc).stid
  if (packed) return packed
  if (isSetEntryRow(row.type) && Number(row.tid) > 0) return Number(row.tid)
  return undefined
}

/**
 * 所属合集名（与 Kotlin TopicParent 对齐）：
 * 1. 行内 parent[2]（服务端直接返回合集名，仅合集子主题行有）
 * 2. jdata（app 附加 JSON）
 * 3. stid → 按需缓存查询（thread.php?stid=X → __F.set_topic_subject），未命中"合集"占位
 */
function collectionName(row: {
  tid?: number
  type?: number | string
  jdata?: unknown
  topic_misc?: string | number
  topic_misc_var?: Record<string, number>
  parent?: { '0'?: number; '1'?: number; '2'?: string } | (number | string)[]
}): string {
  const p = row.parent
  const pName = Array.isArray(p) ? p[2] : p?.['2']
  if (pName) return String(pName)
  if (row.jdata) {
    try {
      const j = typeof row.jdata === 'string' ? JSON.parse(row.jdata) : row.jdata
      const name = decodeHtmlEntities(
        (j as { name?: string; subject?: string })?.name
        ?? (j as { subject?: string })?.subject,
      )
      if (name) return name
    } catch {
      // 非 JSON 形态忽略
    }
  }
  const stid = rowStid(row)
  if (!stid) return ''
  return forumNames.stidName(stid) ?? '合集'
}

/**
 * 标题行右侧「所属版面/合集」的跳转目标（对齐官方 `common.js:7513-7514`）：
 * - `parent[1]` 为合集 stid → 合集页；否则 `parent[0]` 为版面 fid → 版面页；
 * - 无 parent 时回退行内 stid / 主题自身 fid。
 * 取不到有效 id 时返回 null（渲染为纯文本）。
 */
function collectionLink(row: {
  tid?: number
  type?: number | string
  fid?: number
  parent?: { '0'?: number; '1'?: number; '2'?: string } | (number | string)[]
  topic_misc?: string | number
  topic_misc_var?: Record<string, number>
}): RouteLocationRaw | null {
  const p = row.parent
  const parentStid = Array.isArray(p) ? Number(p[1]) : Number(p?.['1'])
  if (parentStid > 0) return { name: 'topic-list-set', params: { stid: String(parentStid) } }
  const stid = rowStid(row)
  if (stid) return { name: 'topic-list-set', params: { stid: String(stid) } }
  const parentFid = Array.isArray(p) ? Number(p[0]) : Number(p?.['0'])
  const fid = parentFid > 0 ? parentFid : Number(row.fid)
  return fid > 0 ? { name: 'topic-list', params: { fid: String(fid) } } : null
}

/** 行内出现的未缓存 stid（无 parent 兜底行）：异步按需查询，去重限流 */
function fetchMissingStidNames() {
  const stids = new Set<number>()
  for (const t of topics.value) {
    if (t.parent) continue // 服务端已返回合集名
    const stid = rowStid(t)
    if (stid && !forumNames.stidName(stid)) stids.add(stid)
  }
  // 每次列表加载最多补查 5 个合集，避免请求风暴
  for (const stid of [...stids].slice(0, 5)) {
    void forumNames.fetchStidName(stid)
  }
}

/** 主题状态徽章（镜像 quote_from + type 位：锁定/隐藏/审核/编辑/不提示/举报） */
function badges(row: { type?: number | string; quote_from?: number | string }) {
  return topicRowBadges(row)
}

/** 行是否为版面/合集入口（type 位 15/21） */
function entryRow(row: { type?: number | string }): boolean {
  return isEntryRow(row.type)
}

/**
 * 主题标题点击：入口行跳对应版面/合集，普通主题进详情页。
 *
 * - 合集入口（type 位 15）：`topic_misc_var['2']` / topic_misc 解包出 stid；
 * - 版面镜像（type 位 21 或 quote_from>0）：入口 id 在 `topic_misc_var['3']`，
 *   镜像原帖为 `quote_from`（Kotlin TopicInfo.getEntranceType/getRealUrl 语义）；
 * - 普通主题 → `/topic/:tid`。
 */
function openTopic(row: {
  tid?: number
  fid?: number
  quote_from?: number
  type?: number | string
  topic_misc?: string | number
  topic_misc_var?: Record<string, number>
}): void {
  if (entryRow(row)) {
    const s = rowStid(row)
    if (s) {
      void router.push({ name: 'topic-list-set', params: { stid: String(s) } })
      return
    }
    const entrance = row.topic_misc_var?.['3']
    const fidTarget = entrance && Number(entrance) > 0 ? entrance : row.quote_from || row.fid
    void router.push({ name: 'topic-list', params: { fid: String(fidTarget) } })
    return
  }
  const tidTarget = row.quote_from && Number(row.quote_from) > 0 ? row.quote_from : row.tid
  if (!tidTarget) return
  void router.push({ name: 'topic-read', params: { tid: String(tidTarget) } })
}

/** 作者回复视角的命中回复（`__P.content` 为 BBCode 原文，交给 BbsCodeRender 渲染） */
function replyContent(row: { __P?: AuthorReplyExcerpt }): string {
  return row.__P?.content ? String(row.__P.content) : ''
}

/** 命中回复的 pid（跳转用；无效返回 undefined） */
function replyPid(row: { __P?: AuthorReplyExcerpt }): number | undefined {
  const pid = Number(row.__P?.pid)
  return Number.isFinite(pid) && pid > 0 ? pid : undefined
}

/** 命中回复的发布时间（相对短格式「x 分钟前 / x 小时前」；缺失或无效返回空串，模板据此不渲染） */
function replyTime(row: { __P?: AuthorReplyExcerpt }): string {
  const n = Number(row.__P?.postdate)
  if (!Number.isFinite(n) || n <= 0) return ''
  return fmtRelative(n)
}

/** 表格行的最小形状（el-table 作用域插槽给的是 DefaultRow，此处只约束用到的字段） */
interface RowLike {
  tid?: number
  fid?: number
  quote_from?: number
  type?: number | string
  topic_misc?: string | number
  topic_misc_var?: Record<string, number>
  __P?: AuthorReplyExcerpt
}

/**
 * 行标题的导航目标（给 `router-link :to` 用）。
 *
 * 入口行 → 版面/合集；普通主题 → 详情页第 1 页，**不带 `pid`**
 * （回复视角里 `__P` 只是命中的那条回复，点标题是「打开话题」，落到该楼属于越界）。
 *
 * 取不到目标（被删、既无 tid 也无 fid）时返回当前路由对象：链接仍可点，但等于原位不动，
 * 与原先 `openTopic` 直接 return 的观感一致。
 */
function rowLink(row: RowLike): RouteLocationRaw {
  if (entryRow(row)) {
    const s = rowStid(row)
    if (s) return { name: 'topic-list-set', params: { stid: String(s) } }
    const entrance = row.topic_misc_var?.['3']
    const fidTarget = entrance && Number(entrance) > 0 ? entrance : row.quote_from || row.fid
    if (fidTarget) return { name: 'topic-list', params: { fid: String(fidTarget) } }
  } else {
    const tidTarget = row.quote_from && Number(row.quote_from) > 0 ? row.quote_from : row.tid
    if (tidTarget) return { name: 'topic-read', params: { tid: String(tidTarget) } }
  }
  return { name: route.name ?? 'topic-list', params: route.params, query: route.query }
}

/** 「跳转到该回复」：带 `pid` 进详情页，由 `to=1` 换算页码并高亮该楼 */
function openReply(row: RowLike): void {
  const pid = isAuthorReplies.value ? replyPid(row) : undefined
  const tid = topicTid(row)
  if (pid && tid) {
    void router.push({ name: 'topic-read', params: { tid: String(tid) }, query: { pid: String(pid) } })
    return
  }
  openTopic(row)
}

/** 入口行样式（版面镜像/合集入口）：row-style 内联样式，不依赖 CSS 特异性 */
function rowClass({ row }: { row: { type?: number | string } }): string {
  return entryRow(row) ? 'entry-row' : ''
}

/** 主题详情页目标 tid（入口行没有，返回 undefined） */
function topicTid(row: { tid?: number; quote_from?: number; type?: number | string; topic_misc?: string | number; topic_misc_var?: Record<string, number> }): number | undefined {
  if (entryRow(row)) return undefined
  const tid = row.quote_from && Number(row.quote_from) > 0 ? row.quote_from : row.tid
  return tid && Number(tid) > 0 ? Number(tid) : undefined
}

/**
 * 点「回复」数：直接以末页（`page=e`）打开主题。
 *
 * 回复数代表最新讨论量，用户点它就是要看最新回复，所以落到末页而不是第 1 页；
 * `page=e` 由详情页换算成真实末页（`TopicReadView.load` 有兜底）。
 */
function openLastPage(row: { tid?: number; quote_from?: number; type?: number | string; topic_misc?: string | number; topic_misc_var?: Record<string, number> }): void {
  const tid = topicTid(row)
  if (!tid) return
  void router.push({ name: 'topic-read', params: { tid: String(tid) }, query: { page: 'e' } })
}

/** 分享：复制当前版面/合集的 BBCode 链接或纯网址 */
async function onShare(kind: 'bbscode' | 'url') {
  // 合集走 stid=，普通版面走 fid=（官方 common.js:5835 同款约定）
  const link = isSet.value
    ? `https://bbs.nga.cn/thread.php?stid=${stid.value}`
    : `https://bbs.nga.cn/thread.php?fid=${fid.value}`
  const text =
    kind === 'bbscode'
      ? `[url=${link}][b]${stripSubjectTags(forumName.value)}[/b][/url]`
      : link
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success(`已复制${kind === 'bbscode' ? ' BBCode 链接' : '网址'}`)
  } catch {
    ElMessage.error('复制失败（浏览器剪贴板权限）')
  }
}

/**
 * 最后回复人 → 用户中心。
 *
 * 主题行只给 `lastposter` 用户名（无 uid，已核对 TopicRow / 官方 JS / Kotlin 模型），
 * 故按用户名反查 uid 后走与「作者」列相同的 `/user/:uid` 站内路由。
 * 反查缓存与在途复用在 api/user.ts 内处理（ucp get 有频率限制）。
 */
const lastPosterBusy = ref('')
async function openLastPoster(name: string) {
  if (!name || lastPosterBusy.value) return
  lastPosterBusy.value = name
  try {
    const uid = await resolveUidByUsername(name)
    await router.push({ name: 'user-center', params: { uid } })
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : String(e))
  } finally {
    lastPosterBusy.value = ''
  }
}

/**
 * 打开子版面/合集的主题列表。
 *
 * 子版面条目（`__F.sub_forums`）的 key 前缀 `t` 表示合集，其 `id` 即 stid
 * （实测 2026-12-09），必须走独立的 stid 路由。
 */
function openSubForum(e: SubForumEntry) {
  // 跳转前后复用同一 TopicListView 实例，须显式关闭弹窗，否则新页面仍显示弹窗
  subDialogVisible.value = false
  router.push(
    e.isSet
      ? { name: 'topic-list-set', params: { stid: String(e.id) }, query: {} }
      : { name: 'topic-list', params: { fid: String(e.id) }, query: {} },
  )
}

function rowStyle({ row }: { row: { type?: number | string } }): Record<string, string> {
  // EP striped 行背景为 td 级 var(--el-fill-color-lighter)：tr 级覆盖该变量（继承到 td）
  return entryRow(row) ? { '--el-fill-color-lighter': 'var(--nga-bg2)' } : {}
}
function cellStyle({ row }: { row: { type?: number | string } }): Record<string, string> {
  // 双保险：td 级内联背景（特异性最高，不依赖变量继承）
  return entryRow(row) ? { background: 'rgba(60, 181, 226, 0.08)' } : {}
}

/**
 * 分页总数：作者回复检索不返回 `__ROWS`（total=null），el-pagination 需要 total 才能算页数，
 * 故按「已知页 + 1」给出下界——始终留一页可翻，翻到空页即到底。
 *
 * 不按「本页是否满页」判断：实测回复检索存在首页 19 条、次页 20 条（服务端过滤/去重）的情形，
 * 满页判定会把真实的下一页藏起来。
 */
const pagerTotal = computed(() => {
  if (total.value !== null) return total.value
  return (page.value + 1) * pageSize.value
})

/** 翻页：改状态 → 同步 query → 重新请求（版面与作者模式同一套手感） */
function onPageChange(p: number) {
  page.value = p
  syncQuery()
  void load()
}

/** 排序切换：回到第 1 页再请求 */
function onOrderChange(v: string | number | boolean | undefined) {
  orderBy.value = (v as OrderBy) || 'lastpostdesc'
  page.value = 1
  syncQuery()
  void load()
}

/**
 * 发帖：跳完整模式表单（`/post?action=new&fid=`）。
 *
 * 合集页（`/set/:stid`）的帖子仍归属父版面，发帖用 `parentFid`；
 * 父版面未知时退回当前路由的 fid（合集页里它是 stid，服务端会报「版面ID不存在」，
 * 但这种情况只在直接打开合集页且 `__F` 缺失时出现）。
 */
function openPost() {
  const target = isSet.value ? parentFid.value : fid.value
  if (!target) {
    ElMessage.warning('还没有拿到版面信息，请先刷新列表')
    return
  }
  void router.push({ name: 'post', query: { action: 'new', fid: String(target) } })
}

// 作者模式：uid / 限定版面 / 仅精华变化（含从「本版主题」切到「本版精华」）时重建状态并加载
watch(
  () => [authorUid.value, authorFid.value, authorRecommend.value].join('|'),
  () => {
    if (!isAuthorMode.value) return
    page.value = Number(route.query.page ?? 1) || 1
    orderBy.value = (route.query.order_by as OrderBy) || 'lastpostdesc'
    void load()
  },
)
// 版面/合集切换：作者模式由上方作者 watcher 负责（同一组件实例复用时避免重复请求）
watch(targetId, () => {
  if (isAuthorMode.value) return
  // 换版面：上一版的版头不应留在新版面列表上（同版面翻页不会走到这里）
  clearForumHeader()
  void load()
  if (accounts.active) void favorStore.fetch()
})
/* ── 键盘快捷键（W/S 上下滚动、Shift+W/S 顶部/底部、Shift+R 刷新）──────── */

/** 输入框/可编辑区域内不拦截按键（搜索、发帖弹窗、分页跳页等） */
function isEditableTarget(t: EventTarget | null): boolean {
  const el = t instanceof HTMLElement ? t : null
  if (!el) return false
  const tag = el.tagName
  return tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT' || el.isContentEditable
}

/** Element Plus 弹层打开时 body 会挂该标记；此时快捷键不生效 */
function hasOpenOverlay(): boolean {
  return document.body.classList.contains('el-popup-parent--hidden')
}

/** 页面滚动容器：App.vue 的 el-main.app-main（与 TopicReadView 一致） */
function scrollBox(): HTMLElement | null {
  return document.querySelector<HTMLElement>('.app-main')
}

function onKeydown(e: KeyboardEvent) {
  if (e.defaultPrevented) return
  if (e.ctrlKey || e.metaKey || e.altKey) return
  if (isEditableTarget(e.target) || hasOpenOverlay()) return
  if (!isAuthorMode.value && !targetId.value) return

  const shift = e.shiftKey
  const code = e.code

  // Shift+R：等同工具条「刷新」（列表与版头一起重取）；裸 R 不占用（列表页无回复语义）
  if (code === 'KeyR') {
    if (!shift) return
    if (loading.value) return
    e.preventDefault()
    refresh()
    return
  }

  // 滚动组：W/S 1/3 屏，Shift+W/S 顶部/底部；连续按键从当前位置继续平滑滚动
  if (code !== 'KeyW' && code !== 'KeyS') return
  e.preventDefault()
  const box = scrollBox()
  const third = Math.round((box?.clientHeight ?? window.innerHeight) / 3)
  if (code === 'KeyW') {
    if (shift) {
      if (box) box.scrollTo({ top: 0, behavior: 'smooth' })
      else window.scrollTo({ top: 0, behavior: 'smooth' })
    } else if (box) box.scrollBy({ top: -third, behavior: 'smooth' })
    else window.scrollBy({ top: -third, behavior: 'smooth' })
  } else if (shift) {
    if (box) box.scrollTo({ top: box.scrollHeight, behavior: 'smooth' })
    else window.scrollTo({ top: document.documentElement.scrollHeight, behavior: 'smooth' })
  } else if (box) box.scrollBy({ top: third, behavior: 'smooth' })
  else window.scrollBy({ top: third, behavior: 'smooth' })
}

onUnmounted(() => window.removeEventListener('keydown', onKeydown))

/** 快捷键说明：与 `onKeydown` 行为一一对应，改行为须同步这里 */
const shortcutsVisible = ref(false)
const shortcutRows = [
  { keys: ['W', 'S'], desc: '向上 / 向下滚动 1/3 屏' },
  { keys: ['Shift+W', 'Shift+S'], desc: '滚动到顶部 / 底部' },
  { keys: ['Shift+R'], desc: '刷新列表（等同工具条「刷新」按钮）' },
]

onMounted(() => {
  window.addEventListener('keydown', onKeydown)
  void load()
  if (accounts.active) void favorStore.fetch()
})
</script>

<template>
  <div v-loading="loading" class="topic-list">
    <div class="toolbar">
      <div class="crumb-bar">
        <el-breadcrumb separator="/">
          <!-- 作者模式：用户 →（版面）→ 发布的主题 / 回复过的话题 -->
          <template v-if="isAuthorMode">
            <el-breadcrumb-item>
              <router-link class="crumb-link" :to="{ name: 'user-center', params: { uid: authorUid } }">
                {{ authorLabel }}
              </router-link>
            </el-breadcrumb-item>
            <el-breadcrumb-item v-if="authorFid">
              <router-link class="crumb-link" :to="{ name: 'topic-list', params: { fid: authorFid }, query: {} }">
                <span class="crumb-forum">
                  <ForumIcon :fid="authorFid" />
                  {{ forumName || `版面 ${authorFid}` }}
                </span>
              </router-link>
            </el-breadcrumb-item>
            <el-breadcrumb-item>
              {{ isAuthorReplies ? '回复过的话题' : '发布的主题' }}
              <span v-if="authorRecommend && !isAuthorReplies" class="crumb-tag">仅精华</span>
            </el-breadcrumb-item>
          </template>
          <template v-else>
            <!-- 合集页：父版面（__F.fid / __F.name） → 合集（set_topic_subject），两级均可点击 -->
            <el-breadcrumb-item v-if="isSet && parentFid">
              <router-link class="crumb-link" :to="parentCrumbTo">
                <span class="crumb-forum">
                  <ForumIcon :fid="parentFid" />
                  {{ parentName }}
                </span>
              </router-link>
            </el-breadcrumb-item>
            <el-breadcrumb-item>
              <router-link class="crumb-link" :to="currentCrumbTo">
                <span class="crumb-forum">
                  <ForumIcon v-if="!isSet" :fid="fid" />
                  {{ forumName }}
                </span>
              </router-link>
            </el-breadcrumb-item>
          </template>
        </el-breadcrumb>
        <!-- 收藏按钮归位：贴在面包屑尾部；tooltip 挂外层 span，禁用态仍可显示提示 -->
        <el-tooltip v-if="!isAuthorMode" :content="favorTip" placement="top">
          <span class="favor-btn-wrap">
            <el-button
              class="favor-icon-btn"
              link
              size="small"
              :disabled="favorBusy || !accounts.active"
              :aria-label="favorTip"
              @click="toggleFavor"
            >
              <el-icon :size="16">
                <StarFilled v-if="favored === true" />
                <Star v-else />
              </el-icon>
            </el-button>
          </span>
        </el-tooltip>
      </div>
      <div class="toolbar-actions">
        <el-button v-if="!isAuthorMode" size="small" type="primary" :disabled="!accounts.active" @click="openPost">
          发帖
        </el-button>
        <el-button size="small" :disabled="loading" @click="refresh">刷新</el-button>
        <el-button size="small" @click="shortcutsVisible = true">快捷键</el-button>
        <el-button v-if="!isAuthorMode" size="small" @click="searchDialogVisible = true">搜索</el-button>
        <el-button
          v-if="!isAuthorMode && subForums.length"
          size="small"
          @click="subDialogVisible = true"
        >
          子版面（{{ subForums.length }}）
        </el-button>
        <!-- 精华切换：回复视角没有「精华」概念，只在主题视角出现 -->
        <el-button
          v-if="!isAuthorReplies"
          size="small"
          :type="recommendOn ? 'primary' : 'default'"
          @click="toggleRecommend"
        >
          {{ recommendOn ? '返回全部' : '精华区' }}
        </el-button>
        <el-button v-if="!isAuthorMode" size="small" @click="privDialogVisible = true">权限信息</el-button>
        <el-dropdown v-if="!isAuthorMode" trigger="click" @command="onShare">
          <el-button size="small">分享</el-button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="bbscode">复制 BBCode 链接</el-dropdown-item>
              <el-dropdown-item command="url">复制网址</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
      </div>
      <!-- 排序不属于功能按钮组，位置保持不动 -->
      <el-radio-group :model-value="orderBy" size="small" class="order-group" @change="onOrderChange">
        <el-radio-button value="postdatedesc">发帖时间</el-radio-button>
        <el-radio-button value="lastpostdesc">最后回复</el-radio-button>
      </el-radio-group>
    </div>

    <div v-if="!errorText && pagerTotal > 0" class="pager top-pager">
      <el-pagination
        :current-page="page"
        :page-size="pageSize"
        :total="pagerTotal"
        layout="prev, pager, next"
        size="small"
        background
        @current-change="onPageChange"
      />
    </div>

    <!-- 版头主题：标题即版头主题标题，展开后渲染主楼 BBCode；初始状态由「设置 → 界面 → 版头折叠」决定 -->
    <div v-if="forumHeader && !errorText" class="forum-header" :class="{ open: forumHeaderExpanded }">
      <div
        class="forum-header-head"
        role="button"
        tabindex="0"
        :aria-expanded="forumHeaderExpanded"
        @click="toggleForumHeader"
        @keydown.enter.prevent="toggleForumHeader"
        @keydown.space.prevent="toggleForumHeader"
      >
        <span class="forum-header-arrow" aria-hidden="true">›</span>
        <router-link
          class="forum-header-subject nga-link"
          :to="{ name: 'topic-read', params: { tid: String(forumHeader.tid) } }"
          :title="forumHeader.subject"
          @click.stop
        >{{ forumHeader.subject }}</router-link>
      </div>
      <div v-show="forumHeaderExpanded" class="forum-header-body">
        <BbsCodeRender v-if="forumHeader.content" :bbcode="forumHeader.content" />
        <span v-else class="muted">版头暂无内容</span>
      </div>
    </div>

    <!-- 查询失败：一次报错就直接原样展示服务端文案（如「2048:没有符合条件的结果」），
         不自动重试、不追加操作提示；失败也不渲染成空列表 -->
    <el-alert
      v-if="errorText"
      class="error-box"
      type="error"
      :closable="false"
      show-icon
      :title="errorText"
    />

    <!-- 本地屏蔽折叠条：命中关键词/屏蔽用户的主题不进表格，只在这里计数并可一次性展开 -->
    <div v-if="blockedTopicViews.length" class="blocked-bar">
      <span class="blocked-bar-title">本页已屏蔽 {{ blockedTopicViews.length }} 条主题</span>
      <el-button link type="primary" size="small" @click="showBlocked = !showBlocked">
        {{ showBlocked ? '收起' : '查看' }}
      </el-button>
      <el-button link size="small" @click="openBlockRules">规则</el-button>
      <div v-if="showBlocked" class="blocked-bar-list">
        <BlockedPlaceholder
          v-for="v in blockedTopicViews"
          :key="v.key"
          kind="topic"
          :subject="rowSubject(v.row)"
          :hits="v.hits"
          @expand="exemptTopic(v)"
          @edit-rules="openBlockRules"
        />
      </div>
    </div>

    <el-table v-if="!errorText" :data="visibleTopics" stripe style="width: 100%" :row-class-name="rowClass" :row-style="rowStyle" :cell-style="cellStyle">
      <el-table-column label="回复" width="80" align="center">
        <template #default="{ row }">
          <!-- 点回复数 → 末页（page=e）打开主题；入口行没有主题，按普通文本显示 -->
          <span
            :class="topicTid(row) ? 'nga-link replies-link' : 'replies-plain'"
            :title="topicTid(row) ? '打开主题末页' : undefined"
            @click.stop="openLastPage(row)"
          >{{ row.replies ?? 0 }}</span>
        </template>
      </el-table-column>
      <el-table-column label="主题" min-width="55%">
        <template #default="{ row }">
          <div class="subj-row">
            <!-- 服务端对部分合集子主题行返回 subject:false（NGA 数据源问题），回退显示所属合集名 -->
<router-link class="subject nga-link" :class="titleClass(row)" :to="rowLink(row)">
              {{ rowSubject(row) }}
              <span v-if="row.recommend && !recommendOn" class="nga-highlight tag">精</span>
            </router-link>
            <span v-if="badges(row).length" class="status-badges">
              <span
                v-for="b in badges(row)"
                :key="b.key"
                class="st-badge"
                :class="b.kind"
                :title="b.title"
              >{{ b.label }}</span>
            </span>
            <router-link
              v-if="collectionName(row)"
              class="collection-name"
              :to="collectionLink(row) ?? route.fullPath"
              :title="`进入${collectionName(row)}`"
            >{{ collectionName(row) }}</router-link>
          </div>
          <!-- 作者回复视角：`__P` 是命中的那条回复，渲染 BBCode 并给「跳转到该回复」 -->
          <div v-if="isAuthorReplies && replyContent(row)" class="reply-block">
            <div class="reply-block-head">
              <span class="muted">回复 {{ replyPid(row) ? `#${row.__P.pid}` : '' }}</span>
              <el-tooltip
                v-if="replyTime(row)"
                :content="`回复于：${fmtUnixTime(row.__P.postdate)}`"
                placement="top"
              >
                <span class="muted reply-time">{{ replyTime(row) }}</span>
              </el-tooltip>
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
      <el-table-column label="作者" width="140">
        <template #default="{ row }">
          <el-tooltip :content="`发布：${fmtUnixTime(row.postdate)}`" placement="top">
            <!-- 匿名作者（authorid<0 / author 仍是 #anony_*）：换成中文匿名名，不可点（匿名无个人主页） -->
            <span v-if="isAnonymousAuthor(row)" class="author anon-author" title="匿名作者">
              {{ authorDisplayName(row) }}
              <span class="st-badge anon">匿名</span>
            </span>
<router-link
              v-else
              class="author u-link"
              :to="{ name: 'user-center', params: { uid: String(row.authorid) } }"
            >{{ row.author }}</router-link>
          </el-tooltip>
          <div class="muted time" :class="{ 'stale-date': isStaleDate(row.postdate) }">
            <el-tooltip :content="`发布：${fmtUnixTime(row.postdate)}`" placement="top">
              <span>{{ fmtRelative(row.postdate) }}</span>
            </el-tooltip>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="最后回复" width="150">
        <template #default="{ row }">
          <el-tooltip :content="`最后回复：${fmtUnixTime(row.lastpost)}`" placement="top">
            <span
              v-if="row.lastposter"
              class="muted u-link"
              @click="openLastPoster(row.lastposter)"
            >{{ row.lastposter }}</span>
            <span v-else class="muted">—</span>
          </el-tooltip>
          <div class="muted time" :class="{ 'stale-date': isStaleDate(row.lastpost) }">
            <el-tooltip :content="`最后回复：${fmtUnixTime(row.lastpost)}`" placement="top">
              <span>{{ fmtRelative(row.lastpost) }}</span>
            </el-tooltip>
          </div>
        </template>
      </el-table-column>
    </el-table>

    <div class="pager">
      <el-pagination
        :current-page="page"
        :page-size="pageSize"
        :total="pagerTotal"
        :layout="total !== null ? 'prev, pager, next, total' : 'prev, pager, next'"
        background
        @current-change="onPageChange"
      />
    </div>

    <SubForumsDialog
      v-model="subDialogVisible"
      :fid="fid"
      :sub-forums="subForums"
      @changed="load"
      @open="openSubForum"
    />

    <PrivilegeDialog v-model="privDialogVisible" :fid="fid" />

    <TopicSearchDialog
      v-model="searchDialogVisible"
      :initial="searchInitial"
      :options="searchScopeOptions"
      @submit="onSearchSubmit"
    />

    <!-- 快捷键说明：行数据与 onKeydown 行为一一对应，见 script 快捷键段 -->
    <el-dialog v-model="shortcutsVisible" append-to-body title="快捷键说明" width="480px">
      <el-table :data="shortcutRows" size="small" border>
        <el-table-column label="按键" width="190">
          <template #default="{ row }">
            <span class="kbd-row">
              <kbd v-for="k in row.keys" :key="k" class="kbd">{{ k }}</kbd>
            </span>
          </template>
        </el-table-column>
        <el-table-column prop="desc" label="功能" min-width="220" />
      </el-table>
      <div class="shortcuts-hint muted">
        焦点在输入框（搜索、发帖等）或弹窗打开时不生效。
      </div>
    </el-dialog>
  </div>
</template>

<style scoped>
.topic-list {
  min-height: 200px;
}
.toolbar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 12px;
}
/* 功能按钮统一归入右侧按钮组；排序组独立，位置不变 */
.toolbar-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-left: auto;
}
.toolbar-actions > .el-button,
.toolbar-actions > .el-dropdown {
  margin-left: 0;
}
.order-group {
  margin-left: 0;
}
/* 面包屑与收藏图标同一行；不新增 breadcrumb-item，避免出现多余分隔符 */
.crumb-bar {
  display: flex;
  align-items: center;
  gap: 8px;
}
.favor-btn-wrap {
  display: inline-flex;
}
.favor-icon-btn.el-button {
  padding: 4px;
  height: auto;
}
.crumb-forum {
  display: inline-flex;
  align-items: center;
  /* 合集级无图标：与带 40px 图标的父级统一高度，避免文字上下错位 */
  height: 40px;
  gap: 6px;
}
/* 面包屑整体改为 flex 垂直居中：
   作者模式（/user/:uid/topics|replies）里的「用户名 / 发布的主题」是纯文本（约 14px 高），
   中间那一级是 40px 版面图标；EP 默认 float + inline-flex 会让纯文本贴行首，
   与图标级上下错位。改成 flex 后各级按垂直居中对齐，普通版面页同样不受影响。 */
.crumb-bar :deep(.el-breadcrumb) {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
}
/* EP 用 :before/:after 清浮动，flex 下已无意义，去掉以免多出空项 */
.crumb-bar :deep(.el-breadcrumb::before),
.crumb-bar :deep(.el-breadcrumb::after) {
  display: none;
}
.crumb-bar :deep(.el-breadcrumb__item) {
  float: none;
  align-items: center;
}
/* EP 给面包屑内 a 默认设 cursor:text，这里恢复为可点击链接 */
:deep(.el-breadcrumb__inner a.crumb-link) {
  cursor: pointer;
}
:deep(.el-breadcrumb__inner a.crumb-link:hover) {
  color: var(--nga-color-link);
  text-decoration: underline;
}
/* 服务端报错（如「2048:没有符合条件的结果」）：只展示服务端文案，不追加提示、不重试 */
.error-box {
  margin: 8px 0 12px;
}
/* 本地屏蔽折叠条（命中 `ucp` 的屏蔽关键词/屏蔽用户） */
.blocked-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin: 8px 0;
  padding: 4px 10px;
  font-size: 13px;
  color: var(--nga-txt2, var(--el-text-color-secondary));
  background: var(--el-fill-color-lighter);
  border-radius: 4px;
}
.blocked-bar-title {
  font-weight: 600;
}
.blocked-bar-list {
  width: 100%;
  display: flex;
  flex-direction: column;
  gap: 2px;
}
/* 面包屑尾部的状态标记（如「仅精华」） */
.crumb-tag {
  margin-left: 4px;
  font-size: 11px;
  color: var(--nga-color-highlight, #efb973);
  border: 1px solid currentColor;
  border-radius: 3px;
  padding: 0 3px;
}
/* 作者回复视角的命中回复块（与搜索页同款：左侧竖线 + 浅底） */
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
/* 命中回复的发布时间：紧跟在 pid 后，比 pid 再淡一档 */
.reply-time {
  font-size: 12px;
  opacity: 0.75;
}
.reply-body {
  font-size: 13px;
  line-height: 1.6;
  color: var(--nga-txt1, #f0edf2);
  word-break: break-word;
}
.subject {
  font-size: 14px;
  cursor: pointer;
}
/* 匿名作者：名字不可点（无个人主页），后跟「匿名」小徽章 */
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
/* 官方标题颜色语义（topic_misc _BIT1），色值随主题见 theme.css */
.subject.red {
  color: var(--nga-title-red, #d00);
}
.subject.blue {
  color: var(--nga-title-blue, #06b);
}
.subject.green {
  color: var(--nga-title-green, #3d9f0e);
}
.subject.orange {
  color: var(--nga-title-orange, #a06700);
}
.subject.silver {
  color: var(--nga-title-silver, #888);
}
.subject.t-bold {
  font-weight: 700;
}
.subj-row {
  display: flex;
  align-items: baseline;
  gap: 6px;
  min-width: 0;
}
.subject {
  flex-shrink: 1;
  min-width: 0;
  white-space: normal;
  word-break: break-word;
  line-height: 1.5;
}
/* 回复数：可点（→ 末页），入口行则按普通数字显示 */
.replies-link {
  cursor: pointer;
}
.replies-plain {
  color: var(--nga-txt2);
}
.status-badges {
  display: inline-flex;
  gap: 4px;
  flex-shrink: 0;
}
.st-badge {
  font-size: 11px;
  border-radius: 3px;
  padding: 0 4px;
  border: 1px solid;
  white-space: nowrap;
}
.st-badge.warn {
  color: var(--nga-color-danger);
  border-color: var(--nga-color-danger);
}
.st-badge.info {
  color: var(--nga-color-primary);
  border-color: var(--nga-color-primary);
}
.st-badge.mute {
  color: var(--nga-txt2);
  border-color: var(--nga-txt2);
}
/* 版面/合集入口行：固定底色（特异性拉满压过 EP striped 规则；背景实际画在 td 上） */
:deep(.el-table .entry-row td.el-table__cell),
:deep(.el-table .el-table__body tr.el-table__row.entry-row td.el-table__cell),
:deep(.el-table--striped .el-table__body tr.el-table__row.entry-row.el-table__row--striped td.el-table__cell) {
  --el-table-tr-bg-color: transparent;
  background: rgba(60, 181, 226, 0.08) !important;
  background-color: rgba(60, 181, 226, 0.08) !important;
}
:deep(.el-table .entry-row) {
  box-shadow: inset 3px 0 0 var(--nga-color-primary);
}
:deep(.el-table .entry-row .subject) {
  color: var(--nga-color-link);
  font-weight: 600;
}
.top-pager {
  justify-content: flex-end;
  margin-bottom: 6px;
}
/* 版头主题折叠框：位于上方翻页器之下、列表之上 */
.forum-header {
  margin-bottom: 10px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 4px;
  overflow: hidden;
}
.forum-header-head {
  display: flex;
  align-items: center;
  gap: 8px;
  min-height: 38px;
  padding: 0 12px;
  cursor: pointer;
  user-select: none;
}
.forum-header-head:hover {
  background: var(--el-fill-color-light);
}
.forum-header-head:focus-visible {
  outline: 2px solid var(--el-color-primary);
  outline-offset: -2px;
}
.forum-header-arrow {
  flex-shrink: 0;
  color: var(--nga-txt2);
  font-size: 18px;
  line-height: 1;
  transition: transform 0.2s ease;
}
.forum-header.open .forum-header-arrow {
  transform: rotate(90deg);
}
.forum-header-subject {
  color: var(--nga-color-link);
  font-weight: 600;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.forum-header-subject:hover {
  text-decoration: underline;
}
.forum-header-body {
  padding: 8px 12px 12px;
  border-top: 1px solid var(--el-border-color-lighter);
  max-height: 54em;
  overflow: auto;
}
.collection-name {
  margin-left: auto;
  flex-shrink: 0;
  font-size: 12px;
  color: var(--nga-color-primary);
  max-width: 10em;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.collection-name:hover {
  text-decoration: underline;
}
.tag {
  margin-left: 6px;
  font-size: 12px;
  border: 1px solid var(--nga-color-highlight);
  border-radius: 3px;
  padding: 0 4px;
}
.tag-collection {
  margin-left: 6px;
  font-size: 12px;
  color: var(--nga-color-primary);
  border: 1px solid var(--nga-color-primary);
  border-radius: 3px;
  padding: 0 4px;
}
.author {
  color: var(--nga-txt1);
}
.u-link {
  cursor: pointer;
}
.u-link:hover {
  text-decoration: underline;
}
.stale-date {
  color: var(--nga-color-danger);
}
.muted {
  color: var(--nga-txt2);
  font-size: 12px;
}
.muted.time {
  margin-top: 2px;
}
.pager {
  display: flex;
  justify-content: center;
  margin-top: 16px;
}
@media (max-width: 768px) {
  .toolbar {
    flex-wrap: wrap;
    gap: 8px;
  }
}
/* 快捷键弹窗：键帽样式（teleport 到 body，slot 内容仍带 scoped 属性可命中） */
.kbd-row {
  display: inline-flex;
  flex-wrap: wrap;
  gap: 4px;
}
.kbd {
  display: inline-block;
  padding: 0 6px;
  border: 1px solid var(--el-border-color);
  border-bottom-width: 2px;
  border-radius: 4px;
  background: var(--el-fill-color-light);
  font-family: Consolas, Menlo, monospace;
  font-size: 12px;
  line-height: 20px;
  color: var(--nga-txt1, inherit);
  white-space: nowrap;
}
.shortcuts-hint {
  margin-top: 8px;
  line-height: 1.6;
}
</style>
