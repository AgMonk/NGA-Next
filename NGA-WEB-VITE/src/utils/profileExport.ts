/**
 * 用户画像分析 —— 导出（BBCode / 单文件 HTML / 单张 PNG）
 *
 * 三种导出都基于同一份 `ProfileReportData`（版面名已解析），保证内容口径一致：
 * - **BBCode**：`[quote]` 头信息 + 三张 `[table]` 版面分布表 + 按版面列出的主题明细，可直接贴进 NGA 帖子；
 * - **HTML**：自包含单文件（内联样式 + div 条形图 + 表格 + 按版面的主题明细），离线可看；
 * - **PNG**：把报告画成一张 SVG 再经 canvas 栅格化（不依赖第三方库），内容为概览 + 三组分布图 + 主题明细摘要。
 *
 * 说明：聚合口径只按所属版面，主题明细同样按版面分组（与结果弹窗的「主题明细」标签页一致）。
 * 表格在记录特别多时可能上百行，图片按「前 12 个版面（其余合并为其他）」绘制，
 * 完整明细请用 HTML / BBCode 导出。
 */
import type { DistributionRow } from '@/utils/profileStats'
import { fmtDuration, fmtMs, fmtTime } from '@/utils/profileStats'
import { gbkSubmitBytes } from '@/utils/gbkSafe'

/** 某版面的主题明细（版面名在视图层解析好） */
export interface ForumTopicEntry {
  /** 主题 id（导出时拼 `[tid=]` / `read.php?tid=`） */
  tid: number
  subject: string
  time: number
}

/** 版面分组：选中版面后对应一组主题 */
export interface ForumTopicSummary {
  fid: number
  /** 合集 id（`fid = -stid` 且能解析出合集名时由视图补上） */
  stid?: number
  name: string
  count: number
  topics: ForumTopicEntry[]
}

/** 导出所需的报告数据（视图层用 forumNames 解析好版面名后组装） */
export interface ProfileReportData {
  uid: number
  uname?: string
  /** 时间窗（unix 秒） */
  rangeStart: number
  rangeEnd: number
  /** 查询操作起止（毫秒时间戳） */
  startedAt: number | null
  finishedAt: number | null
  /** 结果集的实际时间跨度（unix 秒） */
  resultFirst?: number
  resultLast?: number
  topicCount: number
  replyCount: number
  /** 三组分布（已按数量倒序） */
  topicRows: DistributionRow[]
  replyRows: DistributionRow[]
  allRows: DistributionRow[]
  /** 按版面分组的主题明细（对应结果弹窗的「主题明细」标签页） */
  topicGroups: ForumTopicSummary[]
  /** 结果是否可能不完整（翻页上限/限流中断） */
  truncated?: boolean
}

/** 图表里最多画多少个版面（其余合并为「其他」） */
const CHART_TOP_N = 12

function pct(ratio: number): string {
  return `${(ratio * 100).toFixed(1)}%`
}

function userName(d: ProfileReportData): string {
  return d.uname ? `${d.uname}（uid ${d.uid}）` : `uid ${d.uid}`
}

/** 目标用户展示名（不带 uid 后缀，供链接文字用） */
function displayName(d: ProfileReportData): string {
  return d.uname || `uid ${d.uid}`
}

/* ==================== 链接拼装（BBCode 用标签，HTML 用官方绝对地址） ==================== */

/** 官方站根地址（HTML 导出用；与 `TopicListView` 分享链接同源） */
const OFFICIAL_BASE = 'https://bbs.nga.cn'

/** BBCode 用户链接：`[uid=]<名字>[/uid]` */
function bbUser(uid: number, name: string): string {
  return `[uid=${uid}]${name}[/uid]`
}

/**
 * BBCode 版面链接：官方解析器不支持 `[fid=]` / `[stid=]` id 标签，
 * 只能用 `[url=…]名称[/url]`（NGA-WEB-API 00-conventions §9.61）；合集走 `stid=`。
 * 地址取**站内相对形态**（不带域名，2026-12-18 口径，与安卓同源；正文渲染层
 * `ngaLink.ts` 已支持 `/read.php?…` 这类相对写法）。
 */
function bbForum(fid: number, stid: number | undefined, name: string): string {
  if (stid) return `[url=${forumPath(stid, fid)}]${name || `合集 ${stid}`}[/url]`
  if (fid) return `[url=${forumPath(undefined, fid)}]${name || `版面 ${fid}`}[/url]`
  return name
}

/**
 * 主题标题的话题标签（`[有剧透]` / `[攻略]` 这类中括号段，官方话题标签拼在标题前缀）。
 * 只剥**开头连续**的标签段；整条标题全是标签时不剥（避免标题变空）。
 */
const SUBJECT_TAG_PREFIX = /^(?:\s*\[[^[\]]{1,24}\]\s*)+/

/** 导出 / 明细展示前统一去掉标题开头的话题标签（BBCode / HTML / SVG 同口径）。 */
export function stripSubjectTags(subject: string): string {
  const raw = (subject || '').trim()
  if (!raw) return raw
  const stripped = raw.replace(SUBJECT_TAG_PREFIX, '').trim()
  return stripped || raw
}

/** BBCode 主题链接：`[tid=]<标题>[/tid]` */
function bbTopic(tid: number, subject: string): string {
  const text = stripSubjectTags(subject) || '（无标题）'
  return tid ? `[tid=${tid}]${text}[/tid]` : text
}

/** 官方用户中心绝对地址 */
function userUrl(uid: number): string {
  return `${OFFICIAL_BASE}/nuke.php?func=ucp&uid=${uid}`
}

/** 站内版面相对地址（BBCode 用）：合集走 `stid=`，普通 / 个人版面（含负 fid）走 `fid=` */
function forumPath(stid: number | undefined, fid: number): string {
  return stid ? `/thread.php?stid=${stid}` : `/thread.php?fid=${fid}`
}

/** 官方版面绝对地址：合集走 `stid=`，普通/个人版面（含负 fid）走 `fid=` */
function forumUrl(fid: number, stid?: number): string {
  return stid
    ? `${OFFICIAL_BASE}/thread.php?stid=${stid}`
    : `${OFFICIAL_BASE}/thread.php?fid=${fid}`
}

/** 官方主题绝对地址 */
function topicUrl(tid: number): string {
  return `${OFFICIAL_BASE}/read.php?tid=${tid}`
}

/** 报告头部的元信息行（三种导出共用文案） */
export function metaLines(d: ProfileReportData): string[] {
  const cost = d.startedAt && d.finishedAt ? fmtDuration(d.finishedAt - d.startedAt) : '进行中'
  return [
    `时间范围：${fmtTime(d.rangeStart)} ~ ${fmtTime(d.rangeEnd)}`,
    `查询操作：${fmtMs(d.startedAt)} ~ ${d.finishedAt ? fmtMs(d.finishedAt) : '进行中'}（耗时 ${cost}）`,
    `结果范围：${d.resultFirst ? `${fmtTime(d.resultFirst)} ~ ${fmtTime(d.resultLast)}` : '无记录'}`,
    `主题 ${d.topicCount} 条 / 回复 ${d.replyCount} 条${d.truncated ? '（翻页上限或限流中断，结果可能不完整）' : ''}`,
  ]
}

/** 图表用：取前 N 项，其余合并为「其他」 */
function withOther(rows: DistributionRow[]): DistributionRow[] {
  if (rows.length <= CHART_TOP_N) return rows
  const head = rows.slice(0, CHART_TOP_N)
  const rest = rows.slice(CHART_TOP_N)
  const value = rest.reduce((s, r) => s + r.value, 0)
  const ratio = rest.reduce((s, r) => s + r.ratio, 0)
  const topics = rest.reduce((s, r) => s + r.topics, 0)
  const replies = rest.reduce((s, r) => s + r.replies, 0)
  return [...head, { fid: 0, name: `其他（${rest.length} 个版面）`, value, ratio, topics, replies }]
}

/* ==================== BBCode ==================== */

function bbTable(rows: DistributionRow[]): string {
  if (!rows.length) return '[i]（无记录）[/i]'
  const head = '[tr][td]版面[/td][td]数量[/td][td]占比[/td][/tr]'
  const body = rows
    .map(
      (r) =>
        `[tr][td]${bbForum(r.fid, r.stid, r.name)}[/td][td]${r.value}[/td][td]${pct(r.ratio)}[/td][/tr]`,
    )
    .join('\n')
  return `[table]\n${head}\n${body}\n[/table]`
}

/** NGA 服务端 `post_content` 上限（GBK 字节口径，见 `PostApi.md` 实测补充 2026-12-12） */
const BBCODE_MAX_BYTES = 65530
/** 明细精简第一阶段的版面数下限：逐个移除发帖数最少的版面，减到该数为止 */
const DETAIL_MIN_GROUPS = 3

/** 生成「主题明细（按版面）」段落；版面被截断时组尾标注省略条数 */
function detailLines(groups: ForumTopicSummary[], note?: string): string[] {
  const lines: string[] = []
  lines.push('[b][size=130%]主题明细（按版面）[/size][/b]')
  if (note) lines.push(note)
  if (!groups.length) {
    if (!note) lines.push('[i]（无主题记录）[/i]')
    return lines
  }
  for (const g of groups) {
    lines.push(`[b]${bbForum(g.fid, g.stid, g.name)}（${g.count} 条）[/b]`)
    lines.push('[list]')
    for (const t of g.topics) lines.push(`[*] ${fmtTime(t.time)} · ${bbTopic(t.tid, t.subject)}`)
    if (g.count > g.topics.length) lines.push(`[*] …（其余 ${g.count - g.topics.length} 条已省略）`)
    lines.push('[/list]')
    lines.push('')
  }
  return lines
}

/**
 * 生成可直接贴进 NGA 的 BBCode（用户/版面/主题均为官方站内标签，点击可跳转）。
 *
 * 服务端按 GBK 字节校验 `6~65530 byte`；超出时自动精简「主题明细」段
 * （头部与三张分布表保持完整），策略：
 * 1. 按主题数降序**逐个移除**发帖数最少的版面，直到不超限或只剩
 *    `DETAIL_MIN_GROUPS` 个版面；
 * 2. 到 `DETAIL_MIN_GROUPS` 个版面仍超限 → 逐步限制每版面的主题条数
 *    （二分找最大的可行条数，等价于逐步递减检查）；
 * 3. 每版面 1 条仍超限 → 继续移除版面，直至完全省略明细段。
 * 精简后的输出一律带 `[i]` 注记说明，不会静默丢数据。
 */
export function buildBbcode(d: ProfileReportData): string {
  // 头部 + 三张分布表（各精简阶段保持不变）
  const head: string[] = []
  head.push('[quote][b]用户画像分析[/b]')
  head.push(`用户：${bbUser(d.uid, displayName(d))}`)
  for (const l of metaLines(d)) head.push(l)
  head.push('[/quote]')
  head.push('')

  // 从「主题的版面分布」起的全部详情内容：整体用 [quote] 包裹，外层套折叠「详情」
  head.push('[collapse=详情][quote]')
  head.push('[b][size=130%]主题的版面分布[/size][/b]')
  head.push(bbTable(d.topicRows))
  head.push('')
  head.push('[b][size=130%]回复的版面分布[/size][/b]')
  head.push(bbTable(d.replyRows))
  head.push('')
  head.push('[b][size=130%]主题 + 回复的版面分布[/size][/b]')
  head.push(bbTable(d.allRows))
  head.push('')

  const joinWith = (groups: ForumTopicSummary[], note?: string): string =>
    [...head, ...detailLines(groups, note), '[/quote][/collapse]'].join('\n')
  const within = (groups: ForumTopicSummary[], note?: string): boolean =>
    gbkSubmitBytes(joinWith(groups, note)) <= BBCODE_MAX_BYTES

  // 不超限：完整输出
  if (within(d.topicGroups)) return joinWith(d.topicGroups)

  // —— 第一阶段：按主题数降序，逐个移除发帖数最少的版面 ——
  const sorted = [...d.topicGroups].sort((a, b) => b.count - a.count)
  for (let keep = sorted.length - 1; keep >= DETAIL_MIN_GROUPS; keep--) {
    const groups = sorted.slice(0, keep)
    const note = `[i]（内容超出 65530 字节上限，已按发帖数精简明细：保留发帖最多的 ${keep} 个版面）[/i]`
    if (within(groups, note)) return joinWith(groups, note)
  }

  // —— 第二阶段：固定保留发帖最多的 3 个版面，逐步限制每版面的主题条数 ——
  // bytes 随 limit 单调递减，二分找最大可行条数（与逐步递减检查等价，避免 O(n) 次全量重算）
  const top = sorted.slice(0, Math.min(DETAIL_MIN_GROUPS, sorted.length))
  const maxPer = top.reduce((m, g) => Math.max(m, g.topics.length), 1)
  let best: ForumTopicSummary[] | null = null
  let bestNote = ''
  let lo = 1
  let hi = maxPer - 1
  while (lo <= hi) {
    const limit = (lo + hi) >> 1
    const groups = top.map((g) => ({ ...g, topics: g.topics.slice(0, limit) }))
    const note = `[i]（内容超出 65530 字节上限，已精简明细：保留发帖最多的 ${top.length} 个版面、每版面最多 ${limit} 条）[/i]`
    if (within(groups, note)) {
      best = groups
      bestNote = note
      lo = limit + 1
    } else {
      hi = limit - 1
    }
  }
  if (best) return joinWith(best, bestNote)

  // —— 兜底：每版面 1 条仍超限 → 继续移除版面，直至完全省略明细 ——
  for (let keep = top.length - 1; keep >= 1; keep--) {
    const groups = sorted.slice(0, keep).map((g) => ({ ...g, topics: g.topics.slice(0, 1) }))
    const note = `[i]（内容超出 65530 字节上限，已精简明细：仅保留发帖最多的 ${keep} 个版面、各 1 条）[/i]`
    if (within(groups, note)) return joinWith(groups, note)
  }
  return joinWith([], '[i]（内容超出 65530 字节上限，主题明细已省略；完整明细请用单文件 HTML 导出）[/i]')
}

/* ==================== 单文件 HTML ==================== */

function esc(s: string): string {
  return s
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
}

/** 版面名 HTML：可点击时为官方绝对地址，汇总行（fid=0）为纯文本 */
function htmlForum(r: { fid: number; stid?: number; name: string }): string {
  if (!r.fid && !r.stid) return esc(r.name)
  return `<a class="lnk" href="${forumUrl(r.fid, r.stid)}" target="_blank" rel="noopener">${esc(r.name)}</a>`
}

/** 主题标题 HTML：有 tid 时链到官方主题页 */
function htmlTopic(tid: number, subject: string): string {
  const text = esc(stripSubjectTags(subject) || '（无标题）')
  return tid
    ? `<a class="lnk" href="${topicUrl(tid)}" target="_blank" rel="noopener">${text}</a>`
    : text
}

function htmlBars(rows: DistributionRow[]): string {
  const items = withOther(rows)
  if (!items.length) return '<p class="empty">（无记录）</p>'
  const max = Math.max(...items.map((r) => r.value), 1)
  return items
    .map(
      (r) => `<div class="bar-row">
  <span class="bar-label" title="${esc(r.name)}">${htmlForum(r)}</span>
  <span class="bar-track"><span class="bar-fill" style="width:${((r.value / max) * 100).toFixed(2)}%"></span></span>
  <span class="bar-value">${r.value}<em>${pct(r.ratio)}</em></span>
</div>`,
    )
    .join('\n')
}

/** 生成自包含的单文件 HTML 报告（站内实体一律用官方绝对地址，可直接点击跳转） */
export function buildStandaloneHtml(d: ProfileReportData): string {
  const meta = metaLines(d).map((l) => `<li>${esc(l)}</li>`).join('')
  const topicDetails = d.topicGroups.length
    ? d.topicGroups
        .map(
          (g) => `<div class="detail-group"><h3>${htmlForum(g)} <span class="detail-count">${g.count} 条</span></h3>
<table class="tbl detail-table">
<thead><tr><th class="col-time">时间</th><th>主题</th></tr></thead>
<tbody>
${g.topics
  .map(
    (t) =>
      `<tr><td class="col-time">${esc(fmtTime(t.time))}</td><td>${htmlTopic(t.tid, t.subject)}</td></tr>`,
  )
  .join('\n')}
</tbody>
</table>
</div>`,
        )
        .join('\n')
    : '<p class="empty">（无主题记录）</p>'
  return `<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="UTF-8" />
<meta name="viewport" content="width=device-width, initial-scale=1" />
<title>用户画像分析 - ${esc(userName(d))}</title>
<style>
  :root { color-scheme: light; }
  body { margin: 0; padding: 24px; background: #f5f6f8; color: #23272f;
    font-family: "Microsoft YaHei", "PingFang SC", "Segoe UI", system-ui, sans-serif; font-size: 14px; }
  .wrap { max-width: 900px; margin: 0 auto; }
  h1 { font-size: 22px; margin: 0 0 8px; }
  h2 { font-size: 16px; margin: 24px 0 10px; padding-left: 8px; border-left: 4px solid #4080ff; }
  .lnk { color: #2f6fe0; text-decoration: none; }
  .lnk:hover { text-decoration: underline; }
  .meta { background: #fff; border-radius: 8px; padding: 12px 16px; margin: 0 0 8px; list-style: none;
    box-shadow: 0 1px 3px rgba(0,0,0,.06); }
  .meta li { line-height: 1.9; color: #4b5563; }
  .card { background: #fff; border-radius: 8px; padding: 14px 16px; box-shadow: 0 1px 3px rgba(0,0,0,.06); }
  .bar-row { display: flex; align-items: center; gap: 10px; padding: 3px 0; }
  .bar-label { flex: 0 0 180px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .bar-track { flex: 1 1 auto; height: 14px; background: #eef1f5; border-radius: 7px; overflow: hidden; }
  .bar-fill { display: block; height: 100%; background: linear-gradient(90deg, #6aa8ff, #4080ff); border-radius: 7px; }
  .bar-value { flex: 0 0 96px; text-align: right; font-variant-numeric: tabular-nums; }
  .bar-value em { font-style: normal; color: #8a94a6; margin-left: 6px; font-size: 12px; }
  .tbl { width: 100%; border-collapse: collapse; margin-top: 10px; }
  .tbl th, .tbl td { padding: 6px 8px; border-bottom: 1px solid #eef1f5; text-align: left; }
  .tbl th { color: #6b7280; font-weight: 600; background: #fafbfc; }
  /* 主题明细：时间列固定宽度（略宽于 "YYYY-MM-DD HH:mm" ≈118px）并左对齐，主题列吃掉剩余宽度 */
  .detail-table { table-layout: fixed; }
  .detail-table .col-time { width: 132px; white-space: nowrap; }
  .detail-table td:last-child { overflow-wrap: anywhere; }
  .detail-group { margin-top: 14px; }
  .detail-group h3 { font-size: 14px; margin: 0 0 6px; color: #2f6fe0; }
  .detail-count { font-weight: 400; color: #8a94a6; font-size: 12px; margin-left: 6px; }
  .empty { color: #9aa4b2; }
  .foot { margin: 20px 0 0; color: #9aa4b2; font-size: 12px; }
</style>
</head>
<body>
<div class="wrap">
  <h1>用户画像分析 · <a class="lnk" href="${userUrl(d.uid)}" target="_blank" rel="noopener">${esc(displayName(d))}</a></h1>
  <ul class="meta">
    ${meta}
  </ul>

  <h2>主题的版面分布</h2>
  <div class="card">
    ${htmlBars(d.topicRows)}
  </div>

  <h2>回复的版面分布</h2>
  <div class="card">
    ${htmlBars(d.replyRows)}
  </div>

  <h2>主题 + 回复的版面分布</h2>
  <div class="card">
    ${htmlBars(d.allRows)}
  </div>

  <h2>主题明细（按版面）</h2>
  <div class="card">
    ${topicDetails}
  </div>

  <p class="foot">由 NGA-Next 用户画像分析导出 · 生成于 ${esc(fmtMs(Date.now()))}</p>
</div>
</body>
</html>`
}

/* ==================== 单张 PNG（SVG → canvas） ==================== */

const SVG_W = 1000
const PAD = 32
const ROW_H = 26
const BAR_H = 16
const LABEL_W = 250

/**
 * 生成报告 SVG：头部信息 + 三组条形图 + 标签摘要。
 * 只用 `<text>` / `<rect>`（不含 foreignObject），可被 canvas 正常栅格化。
 */
export function buildReportSvg(d: ProfileReportData): string {
  const parts: string[] = []
  let y = PAD
  const push = (s: string) => parts.push(s)

  const text = (x: number, yy: number, s: string, size: number, fill = '#23272f', weight = '400', anchor = 'start') =>
    `<text x="${x}" y="${yy}" font-size="${size}" fill="${fill}" font-weight="${weight}" text-anchor="${anchor}" font-family="Microsoft YaHei, PingFang SC, Segoe UI, sans-serif">${esc(s)}</text>`

  // —— 头部 ——
  push(`<rect x="0" y="0" width="${SVG_W}" height="10000" fill="#ffffff"/>`)
  push(text(PAD, y + 26, '用户画像分析', 26, '#1d2430', '700'))
  push(text(PAD, y + 52, userName(d), 15, '#4b5563'))
  y += 74
  for (const l of metaLines(d)) {
    push(text(PAD, y, l, 13, '#4b5563'))
    y += 22
  }
  y += 8

  const section = (title: string, rows: DistributionRow[], valueLabel: string) => {
    push(text(PAD, y, title, 17, '#1d2430', '700'))
    y += 10
    push(`<rect x="${PAD}" y="${y}" width="${SVG_W - PAD * 2}" height="1" fill="#e5e9f0"/>`)
    y += 22
    const items = withOther(rows)
    if (!items.length) {
      push(text(PAD + 4, y, '（无记录）', 13, '#9aa4b2'))
      y += ROW_H + 10
      return
    }
    const max = Math.max(...items.map((r) => r.value), 1)
    const barX = PAD + LABEL_W
    const barW = SVG_W - PAD * 2 - LABEL_W - 90
    for (const r of items) {
      push(text(PAD, y + 12, r.name.length > 18 ? `${r.name.slice(0, 17)}…` : r.name, 13, '#374151'))
      push(`<rect x="${barX}" y="${y + 2}" width="${barW}" height="${BAR_H}" rx="8" fill="#eef1f5"/>`)
      const w = Math.max(2, (r.value / max) * barW)
      push(`<rect x="${barX}" y="${y + 2}" width="${w.toFixed(1)}" height="${BAR_H}" rx="8" fill="#4080ff"/>`)
      push(text(barX + barW + 10, y + 14, `${r.value} (${pct(r.ratio)})`, 12, '#4b5563'))
      y += ROW_H
    }
    y += 16
    push(text(PAD, y, `明细见 HTML / BBCode 导出的完整表格（此处按前 ${CHART_TOP_N} 个${valueLabel}绘制）`, 11, '#9aa4b2'))
    y += 28
  }

  section('主题的版面分布', d.topicRows, '版面')
  section('回复的版面分布', d.replyRows, '版面')
  section('主题 + 回复的版面分布', d.allRows, '版面')

  // —— 主题明细摘要（按版面列出，图片仅取每组前 3 条示例）——
  push(text(PAD, y, '主题明细（按版面）', 17, '#1d2430', '700'))
  y += 10
  push(`<rect x="${PAD}" y="${y}" width="${SVG_W - PAD * 2}" height="1" fill="#e5e9f0"/>`)
  y += 24
  if (!d.topicGroups.length) {
    push(text(PAD, y, '（无主题记录）', 13, '#9aa4b2'))
    y += ROW_H
  } else {
    for (const g of d.topicGroups.slice(0, 20)) {
      const samples = g.topics.slice(0, 3).map((t) => stripSubjectTags(t.subject) || '（无标题）')
      const line = `${g.name}（${g.count}）：${samples.join('、') || '—'}${
        g.topics.length > 3 ? ' …' : ''
      }`
      const clipped = line.length > 80 ? `${line.slice(0, 79)}…` : line
      push(text(PAD, y, clipped, 12, '#4b5563'))
      y += 22
    }
    if (d.topicGroups.length > 20) {
      push(
        text(PAD, y, `（其余 ${d.topicGroups.length - 20} 个版面见 HTML / BBCode 导出）`, 12, '#9aa4b2'),
      )
      y += 22
    }
  }

  y += PAD
  const height = Math.max(320, y)
  return `<svg xmlns="http://www.w3.org/2000/svg" width="${SVG_W}" height="${height}" viewBox="0 0 ${SVG_W} ${height}">
<rect x="0" y="0" width="${SVG_W}" height="${height}" fill="#ffffff"/>
${parts.join('\n')}
</svg>`
}

/** 触发浏览器下载（文本） */
export function downloadText(filename: string, content: string, mime = 'text/plain;charset=utf-8') {
  downloadBlob(filename, new Blob([content], { type: mime }))
}

/** 触发浏览器下载（二进制） */
export function downloadBlob(filename: string, blob: Blob) {
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = filename
  document.body.appendChild(a)
  a.click()
  a.remove()
  setTimeout(() => URL.revokeObjectURL(url), 1000)
}

/**
 * SVG → PNG（2 倍分辨率栅格化，保证文字清晰）。
 * 拆成独立函数便于复用与自检（导出、预览都走同一条路径）。
 */
export async function rasterizeReport(d: ProfileReportData): Promise<Blob> {
  const svg = buildReportSvg(d)
  const height = Number(/height="(\d+)"/.exec(svg)?.[1] ?? 0) || 800
  const scale = 2
  const svgUrl = URL.createObjectURL(new Blob([svg], { type: 'image/svg+xml;charset=utf-8' }))
  try {
    const img = new Image()
    await new Promise<void>((resolve, reject) => {
      img.onload = () => resolve()
      img.onerror = () => reject(new Error('报告图片渲染失败（SVG 解析出错）'))
      img.src = svgUrl
    })
    const canvas = document.createElement('canvas')
    canvas.width = Math.round(SVG_W * scale)
    canvas.height = Math.round(height * scale)
    const ctx = canvas.getContext('2d')
    if (!ctx) throw new Error('当前浏览器不支持 canvas，无法导出图片')
    ctx.fillStyle = '#ffffff'
    ctx.fillRect(0, 0, canvas.width, canvas.height)
    ctx.drawImage(img, 0, 0, canvas.width, canvas.height)
    const blob = await new Promise<Blob | null>((resolve) => canvas.toBlob(resolve, 'image/png'))
    if (!blob) throw new Error('图片编码失败')
    return blob
  } finally {
    URL.revokeObjectURL(svgUrl)
  }
}

/** 导出一张 PNG（下载） */
export async function downloadProfilePng(d: ProfileReportData, fileBase: string): Promise<void> {
  downloadBlob(`${fileBase}.png`, await rasterizeReport(d))
}