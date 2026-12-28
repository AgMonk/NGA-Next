/**
 * 正文选区 → BBCode 还原与选区引用（复制 / 引用 / Base64 解码菜单共用）。
 *
 * 规则与 Android 端 `ui/bbcode/SelectedText.kt` 保持一致：
 * - 官方表情（`.bb-smile[data-bbcode]` / 表情失败占位 `[data-bbcode]`）还原为 `[s:...]`；
 * - 非表情图片（`[data-image-text]` / 普通 `<img>`）还原为纯文本 `[图片]`；
 * - 其他文本按选中内容原样保留，`<br>` 与块级元素换行归一化；
 * - 引用时普通文本片段做 `[`/`]` → `&#91;`/`&#93;` 转义，`[s:...]` 表情标签保留；
 * - 把官方引用脚手架中 `[quote]` 的正文替换为选中文本（按 `[/b]` 前为模板头）；
 *   找不到引用块时按官方格式重建兜底引用块。
 */
import type { QuotedPreview } from '@/api/post'

/** 非表情图片在选中文本里的纯文本占位 */
export const IMAGE_SELECTION_TEXT = '[图片]'

const BLOCK_TAGS = new Set([
  'ADDRESS',
  'ARTICLE',
  'ASIDE',
  'BLOCKQUOTE',
  'DD',
  'DIV',
  'DL',
  'DT',
  'FIGCAPTION',
  'FIGURE',
  'FOOTER',
  'H1',
  'H2',
  'H3',
  'H4',
  'H5',
  'H6',
  'HEADER',
  'HR',
  'LI',
  'MAIN',
  'NAV',
  'OL',
  'P',
  'PRE',
  'SECTION',
  'TABLE',
  'TBODY',
  'TD',
  'TFOOT',
  'TH',
  'THEAD',
  'TR',
  'UL',
])

function walkSelection(node: Node, out: string[]): void {
  if (node.nodeType === Node.TEXT_NODE) {
    out.push(node.nodeValue ?? '')
    return
  }
  if (node.nodeType === Node.DOCUMENT_FRAGMENT_NODE) {
    for (const child of Array.from(node.childNodes)) walkSelection(child, out)
    return
  }
  if (node.nodeType !== Node.ELEMENT_NODE) return
  const el = node as HTMLElement

  // 表情占位（含失败占位）或已经带还原文本的节点：整棵子树当一个原子项
  const bbcode = el.getAttribute('data-bbcode')
  if (bbcode) {
    out.push(bbcode)
    return
  }
  const imageText = el.getAttribute('data-image-text')
  if (imageText) {
    out.push(imageText)
    return
  }

  const tag = el.tagName
  if (tag === 'BR') {
    out.push('\n')
    return
  }
  if (tag === 'IMG') {
    const alt = el.getAttribute('data-bbcode')
    if (alt) out.push(alt)
    else if (el.classList.contains('bb-smile')) out.push(el.getAttribute('alt') || IMAGE_SELECTION_TEXT)
    else out.push(IMAGE_SELECTION_TEXT)
    return
  }
  if (tag === 'SCRIPT' || tag === 'STYLE' || tag === 'NOSCRIPT') return

  const isBlock = BLOCK_TAGS.has(tag)
  if (isBlock && out.length && !out[out.length - 1].endsWith('\n')) out.push('\n')
  for (const child of Array.from(el.childNodes)) walkSelection(child, out)
  if (isBlock && out.length && !out[out.length - 1].endsWith('\n')) out.push('\n')
}

function normalizeSelectionText(raw: string): string {
  return raw
    .replace(/\r\n?/g, '\n')
    .replace(/\u00a0/g, ' ')
    .replace(/[ \t]+\n/g, '\n')
    .replace(/\n{3,}/g, '\n\n')
    .trim()
}

/** 将选区内容还原为 BBCode 文本（表情 `[s:...]`、非表情图片 `[图片]`） */
export function restoreSelectionText(range: Range): string {
  const out: string[] = []
  walkSelection(range.cloneContents(), out)
  return normalizeSelectionText(out.join(''))
}

/**
 * 选区是否落在单个楼层的正文容器内；跨楼层/跨区域选择返回 null（不弹菜单）。
 * 楼层正文容器需带 `data-reply-pid`。
 */
export function floorContentOfRange(range: Range): HTMLElement | null {
  const startEl =
    range.startContainer.nodeType === Node.ELEMENT_NODE
      ? (range.startContainer as Element)
      : range.startContainer.parentElement
  const endEl =
    range.endContainer.nodeType === Node.ELEMENT_NODE
      ? (range.endContainer as Element)
      : range.endContainer.parentElement
  const startFloor = startEl?.closest<HTMLElement>('.reply-content[data-reply-pid]') ?? null
  const endFloor = endEl?.closest<HTMLElement>('.reply-content[data-reply-pid]') ?? null
  if (!startFloor || startFloor !== endFloor) return null
  return startFloor
}

function escapePlainQuotePart(text: string): string {
  return text.replaceAll('[', '&#91;').replaceAll(']', '&#93;')
}

/**
 * 选区文本转义为可放进 `[quote]` 的正文：保留 `[s:...]` 表情标签，
 * 其余普通文本里的方括号转成 `&#91;` / `&#93;`（避免选中内容变成新 BBCode）。
 */
export function escapeSelectedForQuote(text: string): string {
  const out: string[] = []
  let cursor = 0
  const re = /\[s:[^\]\r\n]*\]/g
  let match: RegExpExecArray | null
  while ((match = re.exec(text))) {
    out.push(escapePlainQuotePart(text.slice(cursor, match.index)), match[0])
    cursor = match.index + match[0].length
  }
  out.push(escapePlainQuotePart(text.slice(cursor)))
  return out.join('')
}

/** 官方格式的兜底引用块（prepare 没返回 `[quote]` 时使用） */
export function quoteFallback(text: string, quoted: QuotedPreview | null, tid: number, pid: number): string {
  const author = (quoted?.author || '').trim() || '未知用户'
  const authorId = quoted?.authorid ?? 0
  const timeText = (quoted?.timeText || '').trim() || '1970-01-01 00:00'
  const quotedTid = tid || 0
  return (
    `[quote][pid=${pid},${quotedTid},1]Reply[/pid] [b]Post by [uid=${authorId}]${author}[/uid] (${timeText}):[/b]\n\n` +
    `${text}\n[/quote]\n\n`
  )
}

/** 从 `[quote]` 之后按嵌套深度找配对的 `[/quote]`（忽略大小写）；找不到返回 -1 */
function findQuoteCloseIndex(text: string, start: number): number {
  const lower = text.toLowerCase()
  let depth = 1
  let pos = start
  while (pos < lower.length) {
    const open = lower.indexOf('[quote', pos)
    const close = lower.indexOf('[/quote]', pos)
    if (close < 0) return -1
    if (open >= 0 && open < close) {
      const bracket = lower.indexOf(']', open)
      if (bracket > open) {
        depth++
        pos = bracket + 1
        continue
      }
    }
    depth--
    if (depth === 0) return close
    pos = close + '[/quote]'.length
  }
  return -1
}

/**
 * 用选中文本（已按 `escapeSelectedForQuote` 转义）替换官方引用脚手架的引用正文。
 *
 * - prepare 正文里存在 `[quote]`：保留到模板头 `[/b]` 之前的部分，正文替换为
 *   `\n\n选中文本\n`，保留 `[/quote]` 及其后面的内容；
 * - 没有 `[quote]` 或结构不符合预期：走 `quoteFallback` 重建官方引用块。
 */
export function applySelectedQuote(
  officialPrefill: string,
  quoteText: string,
  quoted: QuotedPreview | null,
  tid: number,
  pid: number,
): string {
  const lower = officialPrefill.toLowerCase()
  const openStart = lower.indexOf('[quote]')
  if (openStart >= 0) {
    const innerStart = openStart + '[quote]'.length
    const closeIndex = findQuoteCloseIndex(officialPrefill, innerStart)
    if (closeIndex >= 0) {
      const inner = officialPrefill.slice(innerStart, closeIndex)
      const headerEnd = inner.toLowerCase().indexOf('[/b]')
      if (headerEnd >= 0) {
        const header = inner.slice(0, headerEnd + '[/b]'.length)
        const replacedInner = `${header}\n\n${quoteText.trim()}\n`
        return (
          officialPrefill.slice(0, openStart) +
          '[quote]' +
          replacedInner +
          '[/quote]' +
          officialPrefill.slice(closeIndex + '[/quote]'.length)
        )
      }
    }
  }
  return quoteFallback(quoteText, quoted, tid, pid)
}

/* ── 快捷回复弹窗 → 完整模式（/post）跨页传递选区引用 ───────────── */

const STORAGE_KEY = 'nga-web-vite:selected-quote'

export interface StoredSelectedQuote {
  text: string
  quoted: QuotedPreview | null
}

export function storeSelectedQuoteForPost(text: string, quoted: QuotedPreview | null): void {
  try {
    const payload: StoredSelectedQuote = { text, quoted }
    sessionStorage.setItem(STORAGE_KEY, JSON.stringify(payload))
  } catch {
    // 隐私模式等场景 sessionStorage 不可用：完整模式仍有官方引用预填可用
  }
}

export function readSelectedQuoteForPost(): StoredSelectedQuote | null {
  try {
    const raw = sessionStorage.getItem(STORAGE_KEY)
    if (!raw) return null
    const parsed = JSON.parse(raw) as StoredSelectedQuote
    if (!parsed || typeof parsed.text !== 'string' || !parsed.text) return null
    return { text: parsed.text, quoted: parsed.quoted ?? null }
  } catch {
    return null
  }
}

export function consumeSelectedQuoteForPost(): StoredSelectedQuote | null {
  const stored = readSelectedQuoteForPost()
  clearSelectedQuoteForPost()
  return stored
}

export function clearSelectedQuoteForPost(): void {
  try {
    sessionStorage.removeItem(STORAGE_KEY)
  } catch {
    // ignore
  }
}