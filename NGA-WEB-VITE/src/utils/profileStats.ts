/**
 * 用户画像分析：数据模型与聚合
 *
 * 数据来源：`api/topicList.ts` 的 `fetchAuthorTopics`
 * - 主题：`thread.php?authorid=<uid>&order_by=postdatedesc`（带 `__ROWS`，35 行/页，
 *   实测按 `postdate` **倒序**，因此可「翻到早于时间窗起点即停」）；
 * - 回复：`thread.php?authorid=<uid>&searchpost=1`（无 `__ROWS`，20 行/页，每行是被回复的
 *   主题 + `__P` 命中的那条回复；实测按 `__P.postdate` **倒序**，同样可提前停止）。
 *
 * 两类记录的「该用户发言时间」：
 * - 主题 → 主题的 `postdate`（发布时间）；
 * - 回复 → `__P.postdate`（回复时刻），而不是所在主题的 `postdate`。
 */

/** 一条该用户的发言记录 */
export interface ActivityRecord {
  kind: 'topic' | 'reply'
  /** 主题 id（回复记录也带所属主题，便于跳转） */
  tid: number
  /** 版面 id（负数：合集 = -stid，个人版面 = -uid） */
  fid: number
  /** 主题标题 */
  subject: string
  /** 该用户这次发言的时间（unix 秒） */
  time: number
}

/** 版面聚合结果（聚合口径只按所属版面） */
export interface ForumBucket {
  fid: number
  topics: number
  replies: number
  total: number
}

/** 某版面的主题明细（按时间倒序），用于「选版面 → 翻页看主题」 */
export interface ForumTopicGroup {
  fid: number
  count: number
  topics: ActivityRecord[]
}

/** 图表/表格里的一行分布 */
export interface DistributionRow {
  fid: number
  /**
   * 合集 id：仅当 `fid = -stid` 且该 stid 能解析出合集名时由视图补上。
   * 有值时导出/跳转走合集（`stid=` / `[stid=]` / `/set/<stid>`），否则走版面（含负 fid 的个人版面）。
   */
  stid?: number
  /** 版面名（由视图用 forumNames 解析后填入） */
  name: string
  value: number
  /** 占比（0-1） */
  ratio: number
  /** 该版面的主题数（合计维度时用于表格分列展示） */
  topics: number
  /** 该版面的回复数（同上） */
  replies: number
}

/** 按版面聚合并排序（合计数倒序；同数则主题数倒序，再按 fid 升序稳定） */
export function buildForumBuckets(records: ActivityRecord[]): ForumBucket[] {
  const map = new Map<number, ForumBucket>()
  for (const r of records) {
    let b = map.get(r.fid)
    if (!b) {
      b = { fid: r.fid, topics: 0, replies: 0, total: 0 }
      map.set(r.fid, b)
    }
    if (r.kind === 'topic') b.topics++
    else b.replies++
    b.total++
  }
  return [...map.values()].sort(
    (a, b) => b.total - a.total || b.topics - a.topics || a.fid - b.fid,
  )
}

/**
 * 按所属版面把**主题**分组（回复不参与主题明细）。
 * 分组按主题数倒序、组内按发言时间倒序，供「主题明细」标签页按版面筛选后分页展示。
 */
export function buildForumTopicGroups(records: ActivityRecord[]): ForumTopicGroup[] {
  const map = new Map<number, ActivityRecord[]>()
  for (const r of records) {
    if (r.kind !== 'topic') continue
    const list = map.get(r.fid)
    if (list) list.push(r)
    else map.set(r.fid, [r])
  }
  return [...map.entries()]
    .map(([fid, topics]) => ({
      fid,
      count: topics.length,
      topics: topics.sort((a, b) => b.time - a.time || a.tid - b.tid),
    }))
    .sort((a, b) => b.count - a.count || a.fid - b.fid)
}

/** 由版面聚合取某一维度的分布（`topic` / `reply` / `all`） */
export function distributionOf(
  buckets: ForumBucket[],
  mode: 'topic' | 'reply' | 'all',
  nameOf: (fid: number) => string,
): DistributionRow[] {
  const pick = (b: ForumBucket) => (mode === 'topic' ? b.topics : mode === 'reply' ? b.replies : b.total)
  const rows = buckets
    .map((b) => ({ fid: b.fid, name: nameOf(b.fid), value: pick(b), topics: b.topics, replies: b.replies }))
    .filter((r) => r.value > 0)
    .sort((a, b) => b.value - a.value || a.fid - b.fid)
  const total = rows.reduce((s, r) => s + r.value, 0)
  return rows.map((r) => ({ ...r, ratio: total ? r.value / total : 0 }))
}

/**
 * 图表用：取前 `n` 项，其余合并为「其他」（避免长尾把条形压得看不见）。
 * 表格仍展示完整分布。
 */
export function topWithOther(rows: DistributionRow[], n: number): DistributionRow[] {
  if (rows.length <= n) return rows
  const head = rows.slice(0, n)
  const rest = rows.slice(n)
  const restValue = rest.reduce((s, r) => s + r.value, 0)
  const restRatio = rest.reduce((s, r) => s + r.ratio, 0)
  const restTopics = rest.reduce((s, r) => s + r.topics, 0)
  const restReplies = rest.reduce((s, r) => s + r.replies, 0)
  return [
    ...head,
    {
      fid: 0,
      name: `其他（${rest.length} 个版面）`,
      value: restValue,
      ratio: restRatio,
      topics: restTopics,
      replies: restReplies,
    },
  ]
}

/** 结果集的时间跨度（unix 秒）；无记录时返回 undefined */
export function timeSpanOf(records: ActivityRecord[]): { first: number; last: number } | undefined {
  if (!records.length) return undefined
  let first = Number.POSITIVE_INFINITY
  let last = 0
  for (const r of records) {
    if (r.time < first) first = r.time
    if (r.time > last) last = r.time
  }
  return Number.isFinite(first) ? { first, last } : undefined
}

/** unix 秒 → `YY-MM-DD HH:mm`（本地时区，年份只保留后两位） */
export function fmtTime(sec?: number | null): string {
  if (!sec || !Number.isFinite(sec)) return '—'
  const d = new Date(sec * 1000)
  const p = (n: number) => String(n).padStart(2, '0')
  const y = String(d.getFullYear()).slice(-2)
  return `${y}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}`
}

/** 毫秒时间戳 → `YY-MM-DD HH:mm:ss`（本地时区，年份只保留后两位） */
export function fmtMs(ms?: number | null): string {
  if (!ms || !Number.isFinite(ms)) return '—'
  const d = new Date(ms)
  const p = (n: number) => String(n).padStart(2, '0')
  const y = String(d.getFullYear()).slice(-2)
  return `${y}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
}

/** 毫秒时间戳 → `HH:mm:ss`（本地时区；查询日志时间戳用，比 fmtMs 紧凑） */
export function fmtClock(ms?: number | null): string {
  if (!ms || !Number.isFinite(ms)) return '—'
  const d = new Date(ms)
  const p = (n: number) => String(n).padStart(2, '0')
  return `${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
}

/** 毫秒 → 「x 秒 / x 分 y 秒 / x 小时 y 分」 */
export function fmtDuration(ms?: number | null): string {
  if (!ms || !Number.isFinite(ms) || ms < 0) return '—'
  const total = Math.round(ms / 1000)
  if (total < 60) return `${total} 秒`
  const min = Math.floor(total / 60)
  if (min < 60) return `${min} 分 ${total % 60} 秒`
  return `${Math.floor(min / 60)} 小时 ${min % 60} 分`
}

/** 日期（`YYYY-MM-DD`）→ 当天 00:00:00 的 unix 秒 */
export function dayStartSec(date: string): number {
  const [y, m, d] = date.split('-').map(Number)
  return Math.floor(new Date(y, (m || 1) - 1, d || 1, 0, 0, 0, 0).getTime() / 1000)
}

/** 日期（`YYYY-MM-DD`）→ 当天 23:59:59 的 unix 秒 */
export function dayEndSec(date: string): number {
  return dayStartSec(date) + 86399
}