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

/** BBCode 版面链接：合集用 `[stid=]`，普通/个人版面（含负 fid）用 `[fid=]` */
function bbForum(fid: number, stid: number | undefined, name: string): string {
  if (stid) return `[stid=${stid}]${name}[/stid]`
  if (fid) return `[fid=${fid}]${name}[/fid]`
  return name
}

/** BBCode 主题链接：`[tid=]<标题>[/tid]` */
function bbTopic(tid: number, subject: string): string {
  const text = subject || '（无标题）'
  return tid ? `[tid=${tid}]${text}[/tid]` : text
}

/** 官方用户中心绝对地址 */
function userUrl(uid: number): string {
  return `${OFFICIAL_BASE}/nuke.php?func=ucp&uid=${uid}`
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

/** 生成可直接贴进 NGA 的 BBCode（用户/版面/主题均为官方站内标签，点击可跳转） */
export function buildBbcode(d: ProfileReportData): string {
  const lines: string[] = []
  lines.push('[quote][b]用户画像分析[/b]')
  lines.push(`用户：${bbUser(d.uid, displayName(d))}`)
  for (const l of metaLines(d)) lines.push(l)
  lines.push('[/quote]')
  lines.push('')

  lines.push('[b][size=130%]主题的版面分布[/size][/b]')
  lines.push(bbTable(d.topicRows))
  lines.push('')
  lines.push('[b][size=130%]回复的版面分布[/size][/b]')
  lines.push(bbTable(d.replyRows))
  lines.push('')
  lines.push('[b][size=130%]主题 + 回复的版面分布[/size][/b]')
  lines.push(bbTable(d.allRows))
  lines.push('')

  lines.push('[b][size=130%]主题明细（按版面）[/size][/b]')
  if (!d.topicGroups.length) {
    lines.push('[i]（无主题记录）[/i]')
  } else {
    for (const g of d.topicGroups) {
      lines.push(`[b]${bbForum(g.fid, g.stid, g.name)}（${g.count} 条）[/b]`)
      lines.push('[list]')
      for (const t of g.topics) {
        lines.push(`[*] ${fmtTime(t.time)} · ${bbTopic(t.tid, t.subject)}`)
      }
      lines.push('[/list]')
      lines.push('')
    }
  }
  return lines.join('\n')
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
  const text = esc(subject || '（无标题）')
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

function htmlTable(rows: DistributionRow[], valueHead: string): string {
  if (!rows.length) return '<p class="empty">（无记录）</p>'
  const body = rows
    .map(
      (r) =>
        `<tr><td>${htmlForum(r)}</td><td class="num">${r.value}</td><td class="num">${pct(r.ratio)}</td></tr>`,
    )
    .join('\n')
  return `<table class="tbl">
<thead><tr><th>版面</th><th class="num">${esc(valueHead)}</th><th class="num">占比</th></tr></thead>
<tbody>
${body}
</tbody>
</table>`
}

/** 生成自包含的单文件 HTML 报告（站内实体一律用官方绝对地址，可直接点击跳转） */
export function buildStandaloneHtml(d: ProfileReportData): string {
  const meta = metaLines(d).map((l) => `<li>${esc(l)}</li>`).join('')
  const topicDetails = d.topicGroups.length
    ? d.topicGroups
        .map(
          (g) => `<div class="detail-group"><h3>${htmlForum(g)} <span class="detail-count">${g.count} 条</span></h3>
<table class="tbl">
<thead><tr><th>时间</th><th>主题</th></tr></thead>
<tbody>
${g.topics
  .map(
    (t) =>
      `<tr><td class="num">${esc(fmtTime(t.time))}</td><td>${htmlTopic(t.tid, t.subject)}</td></tr>`,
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
  .tbl .num { text-align: right; font-variant-numeric: tabular-nums; }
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
    ${htmlTable(d.topicRows, '主题数')}
  </div>

  <h2>回复的版面分布</h2>
  <div class="card">
    ${htmlBars(d.replyRows)}
    ${htmlTable(d.replyRows, '回复数')}
  </div>

  <h2>主题 + 回复的版面分布</h2>
  <div class="card">
    ${htmlBars(d.allRows)}
    ${htmlTable(d.allRows, '合计')}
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
      const samples = g.topics.slice(0, 3).map((t) => t.subject || '（无标题）')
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