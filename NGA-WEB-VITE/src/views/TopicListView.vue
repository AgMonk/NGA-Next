<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter, type RouteLocationRaw } from 'vue-router'
import { fetchForumList, normalizeTopicRows, type ForumListData, type ForumTarget, type OrderBy, type TopicRow } from '@/api/topicList'
import { NgaApiError, NgaRateLimitError } from '@/api/http'
import { useAccountsStore } from '@/stores/accounts'
import { resolveUidByUsername } from '@/api/user'
import { fmtRelative, fmtUnixTime, isStaleDate } from '@/utils/format'
import { decodeHtmlEntities } from '@/utils/html'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Star, StarFilled } from '@element-plus/icons-vue'
import ForumIcon from '@/components/ForumIcon.vue'
import SubForumsDialog from '@/components/SubForumsDialog.vue'
import PrivilegeDialog from '@/components/PrivilegeDialog.vue'
import TopicSearchDialog from '@/components/TopicSearchDialog.vue'
import { toSearchQuery, type SearchScopeOption, type TopicSearchParams } from '@/api/search'
import { typeBadges, isEntryRow, titleStyleFromBit1, unpackTopicMisc } from '@/utils/topicMisc'
import { useForumNamesStore } from '@/stores/forumNames'
import { useFavorForumsStore } from '@/stores/favorForums'
import { favorAdd, favorDel, parseSubForums, type SubForumEntry } from '@/api/forum'

const route = useRoute()
const router = useRouter()
const accounts = useAccountsStore()
const forumNames = useForumNamesStore()

/**
 * 当前定位目标：普通版面用 `route.params.fid`，合集用 `route.params.stid`
 * （合集必须走独立 stid 参数，见 api/topicList.ts 的 ForumTarget 说明）。
 */
const fid = computed(() => String(route.params.fid ?? ''))
const stid = computed(() => String(route.params.stid ?? ''))
/** 是否为合集主题 */
const isSet = computed(() => !!stid.value)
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
const topics = ref<TopicRow[]>([])
const total = ref(0)
// 官方默认按最后回复降序展示（thread.php 不带 order_by 的自然序）
const page = ref(Number(route.query.page ?? 1) || 1)
const orderBy = ref<OrderBy>((route.query.order_by as OrderBy) || 'lastpostdesc')
// 精华区模式（thread.php?recommend=1）
const recommend = ref(route.query.recommend === '1')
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

const PAGE_SIZE = 35

async function load() {
  if (!targetId.value) return
  if (!accounts.active) {
    errorText.value = '请先在右上角导入账号 Cookie'
    return
  }
  loading.value = true
  errorText.value = ''
  try {
    const data: ForumListData = recommend.value
      ? await fetchForumList(target.value, page.value, orderBy.value, true)
      : await fetchForumList(target.value, page.value, orderBy.value)
    // __output=8 的 __T 可能是对象键形态（{"0":row,...}），归一为数组并对文本字段反转义
    const rows: TopicRow[] = normalizeTopicRows(data.__T)
    topics.value = dedupByTid(rows)
    total.value = data.__ROWS ?? 0
    const f = data.__F as {
      name?: string
      fid?: number | string
      set_topic_subject?: string
      set_topic_tid?: number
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
    // 当前列表本身是合集（stid 进入）：合集名直接来自 __F，写入映射
    const setTid = f?.set_topic_tid
    if (setSubject && setTid) forumNames.setStidName(setTid, setSubject)
    // 行内 _STID 未命中的合集：按需查询（去重）
    void fetchMissingStidNames()
  } catch (e) {
    if (e instanceof NgaRateLimitError) errorText.value = e.message
    else if (e instanceof NgaApiError) errorText.value = `加载失败：${e.message}`
    else errorText.value = `加载失败：${String(e)}`
  } finally {
    loading.value = false
  }
}

function syncQuery() {
  router.replace({
    query: {
      page: String(page.value),
      order_by: orderBy.value,
      ...(recommend.value ? { recommend: '1' } : {}),
    },
  })
}

function toggleRecommend() {
  recommend.value = !recommend.value
  page.value = 1
  syncQuery()
  load()
}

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

/** 行内 stid：服务端解好的 topic_misc_var["2"] 优先，回退 unpack(topic_misc) 字段2（与 Kotlin TopicMiscVar 对齐） */
function rowStid(row: {
  topic_misc_var?: Record<string, number>
  topic_misc?: string | number
}): number | undefined {
  const viaVar = row.topic_misc_var?.['2']
  if (viaVar) return viaVar
  return unpackTopicMisc(row.topic_misc).stid
}

/**
 * 所属合集名（与 Kotlin TopicParent 对齐）：
 * 1. 行内 parent[2]（服务端直接返回合集名，仅合集子主题行有）
 * 2. jdata（app 附加 JSON）
 * 3. stid → 按需缓存查询（thread.php?stid=X → __F.set_topic_subject），未命中"合集"占位
 */
function collectionName(row: {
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

/** 主题状态徽章（type 位：锁定/隐藏/审核/编辑/不提示/举报） */
function badges(row: { type?: number | string }) {
  return typeBadges(row.type)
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
      ? `[url=${link}][b]${forumName.value}[/b][/url]`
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

watch([page, orderBy], () => {
  syncQuery()
  load()
})
watch(targetId, () => { load(); if (accounts.active) void favorStore.fetch() })
onMounted(() => { load(); if (accounts.active) void favorStore.fetch() })
</script>

<template>
  <div v-loading="loading" class="topic-list">
    <div class="toolbar">
      <div class="crumb-bar">
        <el-breadcrumb separator="/">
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
        </el-breadcrumb>
        <!-- 收藏按钮放在面包屑尾部；tooltip 挂外层 span，禁用态仍可显示提示 -->
        <el-tooltip :content="favorTip" placement="top">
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
      <div class="spacer" />
      <el-button size="small" :disabled="loading" @click="load">刷新</el-button>
      <el-button size="small" @click="searchDialogVisible = true">搜索</el-button>
      <el-button
        v-if="subForums.length"
        size="small"
        @click="subDialogVisible = true"
      >
        子版面（{{ subForums.length }}）
      </el-button>
      <el-button size="small" :type="recommend ? 'primary' : 'default'" @click="toggleRecommend">
        {{ recommend ? '返回全部' : '精华区' }}
      </el-button>
      <el-button size="small" @click="privDialogVisible = true">权限信息</el-button>
      <el-dropdown trigger="click" @command="onShare">
        <el-button size="small">分享</el-button>
        <template #dropdown>
          <el-dropdown-menu>
            <el-dropdown-item command="bbscode">复制 BBCode 链接</el-dropdown-item>
            <el-dropdown-item command="url">复制网址</el-dropdown-item>
          </el-dropdown-menu>
        </template>
      </el-dropdown>
      <el-radio-group v-model="orderBy" size="small" style="margin-left: 12px">
        <el-radio-button value="postdatedesc">发帖时间</el-radio-button>
        <el-radio-button value="lastpostdesc">最后回复</el-radio-button>
      </el-radio-group>
    </div>

    <div v-if="!errorText && total > 0" class="pager top-pager">
      <el-pagination
        v-model:current-page="page"
        :page-size="PAGE_SIZE"
        :total="total"
        layout="prev, pager, next"
        size="small"
        background
      />
    </div>

    <el-table v-if="!errorText" :data="topics" stripe style="width: 100%" :row-class-name="rowClass" :row-style="rowStyle" :cell-style="cellStyle">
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
            <span class="subject nga-link" :class="titleClass(row)" @click="openTopic(row)">
              {{ rowSubject(row) }}
              <span v-if="row.recommend && !recommend" class="nga-highlight tag">精</span>
            </span>
            <span v-if="badges(row).length" class="status-badges">
              <span
                v-for="b in badges(row)"
                :key="b.key"
                class="st-badge"
                :class="b.kind"
              >{{ b.label }}</span>
            </span>
            <span v-if="collectionName(row)" class="collection-name">
              {{ collectionName(row) }}
            </span>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="作者" width="140">
        <template #default="{ row }">
          <el-tooltip :content="`发布：${fmtUnixTime(row.postdate)}`" placement="top">
            <span class="author u-link" @click="router.push({ name: 'user-center', params: { uid: String(row.authorid) } })">
              {{ row.author }}
            </span>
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
        v-model:current-page="page"
        :page-size="PAGE_SIZE"
        :total="total"
        layout="prev, pager, next, total"
        background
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
  </div>
</template>

<style scoped>
.topic-list {
  min-height: 200px;
}
.toolbar {
  display: flex;
  align-items: center;
  margin-bottom: 12px;
}
.spacer {
  flex: 1;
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
/* EP 给面包屑内 a 默认设 cursor:text，这里恢复为可点击链接 */
:deep(.el-breadcrumb__inner a.crumb-link) {
  cursor: pointer;
}
:deep(.el-breadcrumb__inner a.crumb-link:hover) {
  color: var(--nga-color-link);
  text-decoration: underline;
}
.subject {
  font-size: 14px;
  cursor: pointer;
}
/* 官方标题颜色语义（topic_misc _BIT1） */
.subject.red {
  color: #c58080;
}
.subject.blue {
  color: #8080c5;
}
.subject.green {
  color: #80c080;
}
.subject.orange {
  color: #ffd280;
}
.subject.silver {
  color: #b6b9c7;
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
</style>
