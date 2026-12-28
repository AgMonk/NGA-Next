<script setup lang="ts">
/**
 * 用户画像分析页（`/profile-analysis`）
 *
 * 目标：查询指定用户在指定时间范围内发布的**主题**与**回复**，按所属版面分组出图 / 出表，
 * 结果在弹窗的四个标签页中展示（三个版面分布 + 主题明细）；导出 BBCode / 单文件 HTML / 单张图片。
 *
 * 为什么是后台任务：作者发言检索属 NGA 检索类接口，连发会 `2048:服务器忙`，一次画像要翻
 * 几十页，因此由 `stores/profileAnalysis.ts` 以定时链逐页推进（固定间隔 + 限流指数退避），
 * 离开本页不中断；结果不持久化，刷新后需重新查询。本页只负责参数、进度展示与结果渲染。
 *
 * 数据口径：
 * - 主题：`fetchAuthorTopics({ uid, orderBy: 'postdatedesc' })`，按 `postdate` 过滤时间窗；
 * - 回复：`fetchAuthorTopics({ uid, replies: true })`，按 `__P.postdate` 过滤（所在主题的
 *   `postdate` 是主题发布时间，不能当回复时间用）；
 * - 版面名：`stores/forumNames.ts`（fid→name）；索引缺失的 fid（合集内子版面、专区负 fid）
 *   按需查 `thread.php?fid=<fid>` 的 `__F.name` 补全，仍失败再按合集 stid / 兜底文案展示。
 */
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, type RouteLocationRaw } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import ProfileDistribution from '@/components/ProfileDistribution.vue'
import { fetchUcpUsername, resolveUidByUsername } from '@/api/user'
import { useForumNamesStore } from '@/stores/forumNames'
import { useProfileAnalysisStore } from '@/stores/profileAnalysis'
import {
  buildForumBuckets,
  buildForumTopicGroups,
  dayEndSec,
  dayStartSec,
  distributionOf,
  fmtClock,
  fmtDuration,
  fmtMs,
  fmtTime,
  timeSpanOf,
  type DistributionRow,
} from '@/utils/profileStats'
import {
  buildBbcode,
  buildStandaloneHtml,
  downloadProfilePng,
  downloadText,
  type ProfileReportData,
} from '@/utils/profileExport'

const store = useProfileAnalysisStore()
const forumNames = useForumNamesStore()
const route = useRoute()

const job = computed(() => store.job)

/** 今天往前 N 天（`YYYY-MM-DD`） */
function isoDaysAgo(days: number): string {
  const d = new Date()
  d.setDate(d.getDate() - days)
  const p = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`
}

/**
 * N 个月前（`YYYY-MM-DD`）。按「日历月」回退并对月末做收缩
 * （如 8/31 回退 6 个月落到 2/28/29，而不是溢出到 3 月）。
 */
function isoMonthsAgo(months: number): string {
  const today = new Date()
  const head = new Date(today.getFullYear(), today.getMonth() - months, 1)
  const lastDay = new Date(head.getFullYear(), head.getMonth() + 1, 0).getDate()
  const d = new Date(head.getFullYear(), head.getMonth(), Math.min(today.getDate(), lastDay))
  const p = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`
}

/** 日期选择器快捷选项：1 / 3 / 6 个月、一年（都以今天为终点） */
const dateShortcuts = [
  { text: '近 1 个月', value: () => [isoMonthsAgo(1), isoDaysAgo(0)] },
  { text: '近 3 个月', value: () => [isoMonthsAgo(3), isoDaysAgo(0)] },
  { text: '近 6 个月', value: () => [isoMonthsAgo(6), isoDaysAgo(0)] },
  { text: '近一年', value: () => [isoMonthsAgo(12), isoDaysAgo(0)] },
]

const uidInput = ref('')
/** 默认近 6 个月 */
const range = ref<[string, string]>([isoMonthsAgo(6), isoDaysAgo(0)])

/** 用户中心跳转带来的 uid（`/profile-analysis?uid=...`），进入页面即填入输入框 */
const queryUid = computed(() => String(route.query.uid ?? '').trim())
function applyQueryUid() {
  if (job.value.status === 'running') return
  if (/^\d+$/.test(queryUid.value)) uidInput.value = queryUid.value
}
applyQueryUid()
watch(queryUid, applyQueryUid)

const starting = ref(false)
const exporting = ref<'bbcode' | 'html' | 'png' | ''>('')

/** 每秒推进一次的「当前时间」，用于运行中的耗时/冷却倒计时 */
const now = ref(Date.now())
let ticker: ReturnType<typeof setInterval> | undefined

/* ── 版面名解析 ────────────────────────────────────────── */

/** 已解析的 fid → 版面名（解析到就缓存，避免重复请求） */
const nameMap = ref<Record<number, string>>({})

function nameOf(fid: number): string {
  const cached = nameMap.value[fid]
  if (cached) return cached
  const direct = forumNames.forumName(fid)
  if (direct) return direct
  // 负数 fid：合集 = -stid（stidName 命中则用合集名），否则是个人版面 = -uid
  // （实测：非合集的 stid 查询 `thread.php?stid=N` 返回空 `__F`，据此判定为个人版面）
  if (fid < 0) {
    const stid = -fid
    return forumNames.stidName(stid) ?? `个人版面 ${stid}`
  }
  return `版面 ${fid}`
}

/* ── 跳转目标 ─────────────────────────────────────────── */

/**
 * 负 fid 能解析出合集名 → 是合集（`stid = -fid`）；否则是个人版面（`fid = -uid`）。
 * 与 `nameOf` 的判定保持一致，导出与界面跳转共用同一口径。
 */
function stidOf(fid: number): number | undefined {
  return fid < 0 && forumNames.stidName(-fid) ? -fid : undefined
}

/**
 * 版面 → 站内路由：合集走独立 `stid` 路由（见 `utils/forumLink.ts` 的契约说明），
 * 普通/个人版面（含负 fid）走 `/forum/:fid`；`fid=0` 是「其他」汇总行，不跳转。
 */
function forumRoute(fid: number, stid?: number): RouteLocationRaw | undefined {
  if (stid) return { name: 'topic-list-set', params: { stid: String(stid) } }
  return fid ? { name: 'topic-list', params: { fid: String(fid) } } : undefined
}

/** `ProfileDistribution` 的行 → 路由目标 */
function distRoute(r: DistributionRow): RouteLocationRaw | undefined {
  return forumRoute(r.fid, r.stid)
}

/** 给分布行补上合集 id（导出与跳转据此走 `stid`） */
function markSets(rows: DistributionRow[]): DistributionRow[] {
  return rows.map((r) => {
    const stid = stidOf(r.fid)
    return stid ? { ...r, stid } : r
  })
}

/* ── 聚合 ─────────────────────────────────────────────── */

const buckets = computed(() => buildForumBuckets(job.value.records))
const topicRows = computed(() => markSets(distributionOf(buckets.value, 'topic', nameOf)))
const replyRows = computed(() => markSets(distributionOf(buckets.value, 'reply', nameOf)))
const allRows = computed(() => markSets(distributionOf(buckets.value, 'all', nameOf)))
/** 主题明细：按版面分组，供「主题明细」标签页筛选 + 分页 */
const topicGroups = computed(() => buildForumTopicGroups(job.value.records))
const span = computed(() => timeSpanOf(job.value.records))
const topicCount = computed(() => store.topics.length)
const replyCount = computed(() => store.replies.length)

/** 结果弹窗（四个标签页） */
const resultVisible = ref(false)
const resultTab = ref('topics')
const TOPIC_PAGE_SIZE = 20
/** 主题明细筛选的版面 fid；null/undefined = 全部版面 */
const detailFid = ref<number | null>(null)
const detailPage = ref(1)
/** el-select 清空时会置为 undefined，统一按「全部版面」处理 */
const activeFid = computed(() => detailFid.value ?? null)
const selectedTopicGroup = computed(() => topicGroups.value.find((g) => g.fid === activeFid.value))
/** 当前筛选下的主题（选版面时取该版面的分组，否则全部主题按时间倒序） */
const detailTopics = computed(() => {
  if (activeFid.value !== null) return selectedTopicGroup.value?.topics ?? []
  const all = job.value.records.filter((r) => r.kind === 'topic')
  return [...all].sort((a, b) => b.time - a.time || a.tid - b.tid)
})
const pagedDetailTopics = computed(() => {
  const start = (detailPage.value - 1) * TOPIC_PAGE_SIZE
  return detailTopics.value.slice(start, start + TOPIC_PAGE_SIZE)
})
/** 结果变化/筛选变化时校正页码 */
watch(
  [topicGroups, activeFid],
  () => {
    detailPage.value = 1
  },
  { immediate: true },
)

/** 版面名补全：先用全部版面索引，再对索引缺失的 fid 逐个查 `thread.php?fid=` 的实际版面名 */
watch(
  buckets,
  async (list) => {
    if (!list.length) return
    await forumNames.ensureLoaded()
    let changed = false
    for (const b of list) {
      if (nameMap.value[b.fid] || forumNames.forumName(b.fid)) continue
      // 索引不含合集内子版面（如 510495 国服）和专区负 fid（如 -195362 少前2：追放），
      // 二者都可用 thread.php?fid=<fid> 的 __F.name 解析；正负 fid 一视同仁。
      let name = await forumNames.fetchFidName(b.fid)
      // 真正的合集（负 fid 表示 stid 的历史兜底）再按 stid 单查一次
      if (!name && b.fid < 0) name = await forumNames.fetchStidName(-b.fid)
      if (name) {
        nameMap.value = { ...nameMap.value, [b.fid]: name }
        changed = true
      }
    }
    if (changed) nameMap.value = { ...nameMap.value }
  },
  { immediate: true },
)

/* ── 状态文案 ─────────────────────────────────────────── */

const STATUS_TEXT: Record<string, string> = {
  idle: '未开始',
  running: '查询中',
  paused: '已暂停',
  done: '已完成',
  error: '出错',
}
const STATUS_TYPE: Record<string, 'info' | 'primary' | 'warning' | 'success' | 'danger'> = {
  idle: 'info',
  running: 'primary',
  paused: 'warning',
  done: 'success',
  error: 'danger',
}
const phaseText = computed(() => {
  if (job.value.phase === 'topics') return '查询主题'
  if (job.value.phase === 'replies') return '查询回复'
  return '已完成'
})
const elapsedMs = computed(() =>
  job.value.startedAt ? (job.value.finishedAt ?? now.value) - job.value.startedAt : 0,
)
const cooldownLeft = computed(() => Math.max(0, (job.value.cooldownUntil ?? 0) - now.value))
/** 主题阶段有总数，能算百分比；回复阶段接口不返回总数 */
const progressPct = computed(() => {
  const p = store.progress
  return p === null ? null : Math.round(p * 100)
})

/* ── 查询日志框 ────────────────────────────────────────── */

const logBox = ref<HTMLElement>()
/** 新日志到达时滚到底部（只关心行数变化；内容行不变时无需重滚） */
watch(
  () => store.logs.length,
  () => {
    void nextTick(() => logBox.value?.scrollTo({ top: logBox.value.scrollHeight }))
  },
)

/* ── 报告（导出用） ────────────────────────────────────── */

const report = computed<ProfileReportData>(() => ({
  uid: job.value.uid,
  uname: job.value.uname,
  rangeStart: job.value.rangeStart,
  rangeEnd: job.value.rangeEnd,
  startedAt: job.value.startedAt,
  finishedAt: job.value.finishedAt,
  resultFirst: span.value?.first,
  resultLast: span.value?.last,
  topicCount: topicCount.value,
  replyCount: replyCount.value,
  topicRows: topicRows.value,
  replyRows: replyRows.value,
  allRows: allRows.value,
  topicGroups: topicGroups.value.map((g) => ({
    fid: g.fid,
    stid: stidOf(g.fid),
    name: nameOf(g.fid),
    count: g.count,
    topics: g.topics.map((r) => ({
      tid: r.tid,
      subject: r.subject,
      time: r.time,
    })),
  })),
  truncated: job.value.truncated,
}))

/* ── 操作 ─────────────────────────────────────────────── */

async function onStart() {
  const raw = uidInput.value.trim()
  if (!raw) {
    ElMessage.warning('请填写用户 uid 或用户名')
    return
  }
  if (!range.value?.[0] || !range.value?.[1]) {
    ElMessage.warning('请选择时间范围')
    return
  }
  starting.value = true
  try {
    let uid = Number(raw)
    let uname: string | undefined
    if (!Number.isFinite(uid) || uid <= 0) {
      const resolved = await resolveUidByUsername(raw)
      uid = Number(resolved)
      uname = raw
      if (!Number.isFinite(uid) || uid <= 0) throw new Error(`未能解析用户名「${raw}」`)
    } else {
      // 只填了 uid：回查用户名（`nuke.php?func=ucp` 的 HTML 形态，无 ucp 频率限制），
      // 导出的结果必须带目标用户名；取不到（未登录等）则回退显示 uid。
      uname = (await fetchUcpUsername(uid)) ?? undefined
    }
    store.start({
      uid,
      uname,
      rangeStart: dayStartSec(range.value[0]),
      rangeEnd: dayEndSec(range.value[1]),
    })
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : String(e))
  } finally {
    starting.value = false
  }
}

async function onReset() {
  try {
    await ElMessageBox.confirm('清空当前分析任务与已查询到的数据？', '清空数据', {
      type: 'warning',
      confirmButtonText: '清空',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  store.reset()
  nameMap.value = {}
}

/** 导出前提示：未完成时导出的是部分结果 */
function warnIfIncomplete(): boolean {
  if (job.value.status !== 'done') {
    ElMessage.warning('任务尚未完成，导出的是已查询到的部分结果')
    return true
  }
  if (job.value.truncated) ElMessage.warning('结果受翻页上限/限流影响可能不完整，已如实标注')
  return false
}

function fileBase(): string {
  const name = job.value.uname || `uid${job.value.uid}`
  return `画像分析-${name}-${isoDaysAgo(0)}`
}

async function onCopyBbcode() {
  if (!job.value.records.length) return
  warnIfIncomplete()
  const text = buildBbcode(report.value)
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success('BBCode 已复制到剪贴板')
  } catch {
    downloadText(`${fileBase()}.txt`, text)
    ElMessage.info('剪贴板不可用，已改为下载 .txt')
  }
}

function onDownloadBbcode() {
  if (!job.value.records.length) return
  warnIfIncomplete()
  downloadText(`${fileBase()}.txt`, buildBbcode(report.value))
}

function onDownloadHtml() {
  if (!job.value.records.length) return
  warnIfIncomplete()
  downloadText(`${fileBase()}.html`, buildStandaloneHtml(report.value), 'text/html;charset=utf-8')
}

async function onDownloadImage() {
  if (!job.value.records.length) return
  warnIfIncomplete()
  exporting.value = 'png'
  try {
    await downloadProfilePng(report.value, fileBase())
    ElMessage.success('图片已导出')
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : String(e))
  } finally {
    exporting.value = ''
  }
}

/* ── 生命周期 ─────────────────────────────────────────── */

onMounted(() => {
  ticker = setInterval(() => {
    now.value = Date.now()
  }, 1000)
  void forumNames.ensureLoaded()
})

onBeforeUnmount(() => {
  if (ticker) clearInterval(ticker)
})
</script>

<template>
  <div class="pa-page">
    <header class="pa-head">
      <h2>用户画像分析</h2>
      <p class="pa-desc">
        按时间范围统计指定用户发布的<strong>主题</strong>与<strong>回复</strong>，按所属版面分组出图出表；
        结果在弹窗的<strong>四个标签页</strong>中展示（三个版面分布 + 主题明细）。检索接口有限流，查询以后台任务逐页推进：
        可以离开本页，回来继续看进度；结果不持久化，刷新页面需重新查询。
      </p>
    </header>

    <!-- 查询参数 -->
    <section class="pa-card pa-form">
      <div class="pa-form-row">
        <el-input
          v-model="uidInput"
          class="pa-uid"
          placeholder="用户 uid 或用户名"
          clearable
          :disabled="job.status === 'running'"
        />
        <el-date-picker
          v-model="range"
          type="daterange"
          value-format="YYYY-MM-DD"
          start-placeholder="开始日期"
          end-placeholder="结束日期"
          :shortcuts="dateShortcuts"
          :disabled="job.status === 'running'"
        />
        <el-button type="primary" :loading="starting" :disabled="job.status === 'running'" @click="onStart">
          开始分析
        </el-button>
        <el-button v-if="job.status === 'running'" @click="store.pause()">暂停</el-button>
        <el-button v-if="job.status === 'paused' || job.status === 'error'" @click="store.resume()">
          继续
        </el-button>
        <el-button v-if="job.status !== 'idle'" @click="onReset">清空</el-button>
      </div>
    </section>

    <!-- 任务状态与时间 -->
    <section v-if="job.status !== 'idle'" class="pa-card pa-status">
      <div class="pa-status-row">
        <el-tag :type="STATUS_TYPE[job.status]" size="small">{{ STATUS_TEXT[job.status] }}</el-tag>
        <span class="pa-phase">{{ phaseText }}</span>
        <span class="pa-muted">第 {{ job.page }} 页 · 已请求 {{ job.fetchedPages }} 页</span>
        <span class="pa-muted">已收集 主题 {{ topicCount }} / 回复 {{ replyCount }}</span>
        <span v-if="job.duplicates" class="pa-muted">页间重复已去重 {{ job.duplicates }} 条</span>
        <span v-if="cooldownLeft > 0" class="pa-cooldown">
          限流冷却 {{ Math.ceil(cooldownLeft / 1000) }}s
        </span>
      </div>

      <el-progress
        v-if="job.status === 'running' || job.status === 'paused'"
        class="pa-progress"
        :percentage="progressPct ?? 100"
        :indeterminate="progressPct === null"
        :status="job.status === 'paused' ? 'warning' : undefined"
        :format="() => (progressPct === null ? `${phaseText}（按页推进）` : `${progressPct}%`)"
      />
      <p v-if="job.topicsTotal !== null" class="pa-muted">
        主题检索共 {{ job.topicsTotal }} 条（接口返回总数；回复检索不返回总数，按页推进到时间窗起点即停）
      </p>

      <el-alert v-if="job.error" type="error" :title="job.error" :closable="false" show-icon class="pa-alert" />
      <el-alert v-if="job.note" type="warning" :title="job.note" :closable="false" show-icon class="pa-alert" />

      <!-- 查询日志：限高滚动，逐行显示时间戳 + 正在查询什么 / 获得多少结果 -->
      <div v-if="store.logs.length" ref="logBox" class="pa-log">
        <div v-for="(l, i) in store.logs" :key="i" class="pa-log-line">
          <span class="pa-log-ts">{{ fmtClock(l.ts) }}</span>{{ l.text }}
        </div>
      </div>

      <dl class="pa-times">
        <div>
          <dt>查询操作</dt>
          <dd>
            <span>{{ fmtMs(job.startedAt) }}</span>
            <span class="pa-arrow">→</span>
            <span>{{ job.finishedAt ? fmtMs(job.finishedAt) : '进行中' }}</span>
            <span class="pa-muted">（耗时 {{ fmtDuration(elapsedMs) }}）</span>
          </dd>
        </div>
        <div>
          <dt>查询结果</dt>
          <dd v-if="span">
            <span>{{ fmtTime(span.first) }}</span>
            <span class="pa-arrow">→</span>
            <span>{{ fmtTime(span.last) }}</span>
          </dd>
          <dd v-else>暂无记录</dd>
        </div>
        <div>
          <dt>指定范围</dt>
          <dd>{{ fmtTime(job.rangeStart) }}<span class="pa-arrow">→</span>{{ fmtTime(job.rangeEnd) }}</dd>
        </div>
      </dl>
    </section>

    <!-- 结果入口 + 导出 -->
    <template v-if="job.records.length">
      <section class="pa-card pa-result-entry">
        <div class="pa-result-entry-row">
          <el-button type="primary" @click="resultVisible = true">查看分析结果</el-button>
          <span class="pa-muted">四个标签页：主题版面分布 / 回复版面分布 / 合计分布 / 主题明细</span>
        </div>
      </section>

      <section class="pa-card pa-export">
        <header class="pa-card-head">
          <h3>导出</h3>
          <span class="pa-muted">
            三个分布区只出图（前 12 个版面，其余归入「其他」）；图片不含链接，可点击跳转的完整明细见 HTML / BBCode
          </span>
        </header>
        <div class="pa-export-row">
          <el-button @click="onCopyBbcode">复制 BBCode</el-button>
          <el-button @click="onDownloadBbcode">下载 BBCode（.txt）</el-button>
          <el-button @click="onDownloadHtml">下载单文件 HTML</el-button>
          <el-button :loading="exporting === 'png'" @click="onDownloadImage">导出单张图片（PNG）</el-button>
        </div>
      </section>
    </template>

    <el-empty v-else description="暂无数据：填写用户与时间范围后点「开始分析」" />

    <!-- 结果弹窗：四个标签页（分布只出图，不再重复表格；版面名可点击跳转） -->
    <el-dialog v-model="resultVisible" title="用户画像分析结果" width="1000px" top="4vh" class="pa-result-dialog">
      <div class="pa-result-user">
        <span class="pa-muted">目标用户</span>
        <router-link class="pa-user-link" :to="{ name: 'user-center', params: { uid: String(job.uid) } }">
          {{ job.uname || `uid ${job.uid}` }}
        </router-link>
        <span v-if="job.uname" class="pa-muted">（uid {{ job.uid }}）</span>
        <span class="pa-muted">· 版面名与主题标题均可点击跳转</span>
      </div>
      <el-tabs v-model="resultTab">
        <el-tab-pane label="主题的版面分布" name="topics">
          <ProfileDistribution
            title="主题的版面分布"
            :rows="topicRows"
            value-label="主题数"
            :to-of="distRoute"
          />
        </el-tab-pane>
        <el-tab-pane label="回复的版面分布" name="replies">
          <ProfileDistribution
            title="回复的版面分布"
            :rows="replyRows"
            value-label="回复数"
            :to-of="distRoute"
          />
        </el-tab-pane>
        <el-tab-pane label="主题 + 回复的版面分布" name="all">
          <ProfileDistribution
            title="主题 + 回复的版面分布"
            :rows="allRows"
            value-label="合计"
            :to-of="distRoute"
          />
        </el-tab-pane>
        <el-tab-pane label="主题明细" name="detail">
          <div class="pa-detail-filter">
            <el-select v-model="detailFid" placeholder="全部版面" clearable class="pa-detail-select">
              <el-option
                v-for="g in topicGroups"
                :key="g.fid"
                :label="`${nameOf(g.fid)}（${g.count}）`"
                :value="g.fid"
              />
            </el-select>
            <span class="pa-muted">按所属版面筛选，默认全部；按发言时间倒序分页</span>
          </div>
          <div v-if="!detailTopics.length" class="pa-empty">（无主题记录）</div>
          <template v-else>
            <div class="pa-topic-table-wrap">
              <table class="pa-topic-table">
                <thead>
                  <tr>
                    <th>时间</th>
                    <th>版面</th>
                    <th>主题</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="r in pagedDetailTopics" :key="`${r.tid}-${r.time}`">
                    <td class="num">{{ fmtTime(r.time) }}</td>
                    <td class="pa-topic-forum" :title="nameOf(r.fid)">
                      <router-link
                        v-if="forumRoute(r.fid, stidOf(r.fid))"
                        class="pa-forum-link"
                        :to="forumRoute(r.fid, stidOf(r.fid))!"
                      >
                        {{ nameOf(r.fid) }}
                      </router-link>
                      <span v-else>{{ nameOf(r.fid) }}</span>
                    </td>
                    <td>
                      <router-link v-if="r.tid" :to="{ name: 'topic-read', params: { tid: String(r.tid) } }">
                        {{ r.subject || '（无标题）' }}
                      </router-link>
                      <span v-else>{{ r.subject || '（无标题）' }}</span>
                    </td>
                  </tr>
                </tbody>
              </table>
            </div>
            <div class="pa-tag-pager">
              <span class="pa-muted">共 {{ detailTopics.length }} 条主题</span>
              <el-pagination
                v-model:current-page="detailPage"
                background
                layout="prev, pager, next"
                :page-size="TOPIC_PAGE_SIZE"
                :total="detailTopics.length"
              />
            </div>
          </template>
        </el-tab-pane>
      </el-tabs>
    </el-dialog>
  </div>
</template>

<style scoped>
.pa-page {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 4px 2px 24px;
}
.pa-head h2 {
  margin: 0 0 6px;
  font-size: 18px;
}
.pa-desc {
  margin: 0;
  color: var(--nga-txt2, #6b7280);
  font-size: 13px;
  line-height: 1.8;
}
.pa-card {
  border: 1px solid var(--nga-border, #e5e7eb);
  border-radius: 8px;
  padding: 12px 14px;
  background: var(--nga-bg1, #fff);
}
.pa-form-row {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.pa-uid {
  width: 220px;
}
.pa-status-row {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  font-size: 13px;
}
.pa-phase {
  font-weight: 600;
}
.pa-muted {
  color: var(--nga-txt2, #8a94a6);
  font-size: 12px;
}
.pa-cooldown {
  color: #e6a23c;
  font-size: 12px;
}
.pa-progress {
  margin: 10px 0 4px;
}
.pa-alert {
  margin-top: 8px;
}
.pa-log {
  margin-top: 10px;
  max-height: 180px;
  overflow-y: auto;
  border: 1px solid var(--nga-border, #e5e7eb);
  border-radius: 6px;
  background: var(--nga-bg2, #fafbfc);
  padding: 6px 10px;
  font-size: 12px;
  line-height: 1.7;
}
.pa-log-line {
  word-break: break-all;
  font-variant-numeric: tabular-nums;
}
.pa-log-ts {
  color: var(--nga-txt2, #8a94a6);
  margin-right: 8px;
}
.pa-times {
  margin: 10px 0 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
  font-size: 13px;
}
.pa-times > div {
  display: flex;
  gap: 10px;
}
.pa-times dt {
  flex: 0 0 72px;
  color: var(--nga-txt2, #8a94a6);
  font-size: 12px;
  padding-top: 1px;
}
.pa-times dd {
  margin: 0;
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  font-variant-numeric: tabular-nums;
}
.pa-arrow {
  color: var(--nga-txt2, #b0b7c3);
}
.pa-card-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 10px;
}
.pa-card-head h3 {
  margin: 0;
  font-size: 15px;
  font-weight: 700;
}
.pa-empty {
  color: var(--nga-txt2, #9aa4b2);
  font-size: 13px;
}
.pa-result-entry-row {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}
.pa-result-user {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin: -4px 0 10px;
  font-size: 13px;
}
.pa-user-link {
  color: var(--el-color-primary, #4080ff);
  font-weight: 600;
  text-decoration: none;
}
.pa-user-link:hover {
  text-decoration: underline;
}
.pa-forum-link {
  color: inherit;
  text-decoration: none;
}
.pa-forum-link:hover {
  color: var(--el-color-primary, #4080ff);
  text-decoration: underline;
}
.pa-detail-filter {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 10px;
}
.pa-detail-select {
  width: 240px;
}
.pa-topic-table-wrap {
  max-height: 420px;
  overflow: auto;
  border-top: 1px solid var(--nga-border, #f1f3f6);
}
.pa-topic-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 13px;
}
.pa-topic-table th,
.pa-topic-table td {
  padding: 6px 8px;
  border-bottom: 1px solid var(--nga-border, #f1f3f6);
  text-align: left;
}
.pa-topic-table th {
  position: sticky;
  top: 0;
  z-index: 1;
  background: var(--nga-bg2, #fafbfc);
  color: var(--nga-txt2, #6b7280);
  font-weight: 600;
}
.pa-topic-table .num {
  white-space: nowrap;
  font-variant-numeric: tabular-nums;
}
.pa-topic-forum {
  max-width: 200px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.pa-tag-pager {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-top: 10px;
}
.pa-export-row {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
}
</style>