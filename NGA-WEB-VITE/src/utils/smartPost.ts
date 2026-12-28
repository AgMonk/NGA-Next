/**
 * A06 智能发帖优化（250 字折叠 / 引用折叠 / 模板改写，默认关闭）。
 *
 * 与 Android 客户端 `SmartPost.kt` 保持一致，阈值对齐旧 App `PostActivity`
 * （`CONTENT_LIMIT = 250`）：
 * - 回填（prepare 预填）走 `smartPostPrefill`，顺序：长引用折叠 → 破坏回复模板；
 * - 提交（发送前）走 `smartPostSubmit`，超长正文去掉模板 / 引用后仍超 250 字则整体包一层 `[quote]`。
 *
 * 纯字符串变换，开关由设置项控制：`smartPostPrefillOptimize` / `smartPostSubmitOptimize`。
 */

/** 正文长度限制（引用分组 / 超长正文均按此阈值裁决） */
export const SMART_POST_CONTENT_LIMIT = 250

const COLLAPSE_START = '[collapse'
const COLLAPSE_END = '[/collapse]'

/** `[b]Post by …[/b]\n\n引用分组[/quote]`（分组贪婪跨行） */
const PATTERN_QUOTE = /\[b]Post by .+?\[\/b]\n\n([\s\S]+)\[\/quote]/g

/** `[b]Reply to…[/b]` 回复模板加粗段 */
const PATTERN_REPLY = /\[b]Reply to.+?\[\/b]/g

/** 成对 `[quote]…[/quote]`（懒匹配） */
const PATTERN_QUOTE_PAIR = /\[quote][\s\S]+?\[\/quote]/g

/** 完整的 collapse 开 / 闭标签 */
const PATTERN_COLLAPSE_OPEN = /\[collapse(?:=[^\]]*)?\]/g
const PATTERN_COLLAPSE_CLOSE = /\[\/collapse]/g

/** 引用里的折叠块被服务端截断时的占位文案 */
const TRUNCATED_COLLAPSE_MARK = '[del]~折叠内容已被截断~[/del]'

/**
 * 清理服务端 250 字截断留下的尾部半截标签（只在恰好 250 字的截断边界上处理）：
 * 最后一个 `[` 之后没有 `]`（如 `[/collapse`、`[/colla`、`[colla`、`[/`）时整段丢弃。
 */
export function stripTruncatedTrailingTag(group: string): string {
  if (group.length !== SMART_POST_CONTENT_LIMIT) return group
  const lastOpen = group.lastIndexOf('[')
  const lastClose = group.lastIndexOf(']')
  if (lastOpen < 0 || lastOpen < lastClose) return group
  const tail = group.substring(lastOpen)
  return tail.includes('\n') || tail.includes('\r') ? group : group.substring(0, lastOpen)
}

/**
 * 处理引用分组里的折叠标签：
 * - 完整开 / 闭 `[collapse]` 数量不一致（不论哪边多）→ 截断替换：
 *   起始位置 `max(0, 第一个开标签位置)`，结束位置 `max(最后一个闭标签结束位置, 250)`，
 *   中间整段替换为 `[del]~折叠内容已被截断~[/del]`；
 * - 不含折叠但分组达到 250 字 → 套一层 `[collapse=引用内容已折叠]…[/collapse]`；
 * - 折叠数量一致（已闭合）→ 原样返回。
 */
export function handleQuoteCollapse(group: string): string {
  const normalized = stripTruncatedTrailingTag(group)
  const openMatches = Array.from(normalized.matchAll(PATTERN_COLLAPSE_OPEN))
  const closeMatches = Array.from(normalized.matchAll(PATTERN_COLLAPSE_CLOSE))
  if (openMatches.length !== closeMatches.length) {
    const firstOpen = openMatches[0]?.index ?? -1
    const start = Math.max(0, firstOpen)
    const lastClose = closeMatches[closeMatches.length - 1]
    const lastCloseEnd = lastClose ? lastClose.index + lastClose[0].length : -1
    const end = Math.min(Math.max(lastCloseEnd, SMART_POST_CONTENT_LIMIT), normalized.length)
    const safeStart = Math.min(start, normalized.length)
    const safeEnd = Math.max(end, safeStart)
    return (
      normalized.substring(0, safeStart) +
      TRUNCATED_COLLAPSE_MARK +
      normalized.substring(safeEnd)
    )
  }
  if (openMatches.length === 0) {
    return `${COLLAPSE_START}=引用内容已折叠]${normalized}${COLLAPSE_END}`
  }
  return normalized
}

/**
 * 长引用处理：
 * - 引用分组长度 < 250 → 原样；
 * - 分组 ≥ 250 → 交给 `handleQuoteCollapse`：折叠标签数量不一致时替换为截断提示，
 *   不含折叠时套一层 `[collapse=引用内容已折叠]`。
 */
export function replaceQuote(content: string | null | undefined): string | null {
  if (content == null) return null
  return content.replace(PATTERN_QUOTE, (text, group: string) => {
    if (group.length < SMART_POST_CONTENT_LIMIT) return text
    return text.replace(group, handleQuoteCollapse(group))
  })
}

/** 破坏回复模板：命中的 `[b]Reply to…[/b]` 片段里去掉 `(` 与 `)`。 */
export function replaceReply(content: string | null | undefined): string | null {
  if (content == null) return null
  return content.replace(PATTERN_REPLY, (text) => text.replace('(', '').replace(')', ''))
}

/**
 * 提交前智能包装：去掉回复模板与成对引用框后，剩余正文仍 ≥ 250 字 →
 * 整体包一层 `"[quote]\n$content\n[/quote]"`；否则原样返回。
 */
export function replacePostContent(content: string): string {
  if (content.length < SMART_POST_CONTENT_LIMIT) return content
  const countText = content.replace(PATTERN_REPLY, '').replace(PATTERN_QUOTE_PAIR, '')
  return countText.length < SMART_POST_CONTENT_LIMIT ? content : `[quote]\n${content}\n[/quote]`
}

/**
 * prepare 预填入口：开关关闭 → 原样（null 归空串）；开启 → 依次
 * `replaceQuote` → `replaceReply`。
 */
export function smartPostPrefill(content: string | null | undefined, enabled: boolean): string {
  if (!enabled) return content ?? ''
  if (content == null) return ''
  return replaceReply(replaceQuote(content)) ?? ''
}

/** 提交入口：开关关闭 → 原样；开启 → `replacePostContent`。 */
export function smartPostSubmit(content: string, enabled: boolean): string {
  return enabled ? replacePostContent(content) : content
}