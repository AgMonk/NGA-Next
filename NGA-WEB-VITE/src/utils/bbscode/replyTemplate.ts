/**
 * 回复模板归一（对齐 Android JPC `ui/bbcode/ReplyTemplate.kt`）。
 *
 * 官方客户端发出来的回复/评论会在开头塞一段脚手架：
 *
 * ```
 * [b]Reply to [tid=48072949]Topic[/tid] Post by [uid=666120]Vincero[/uid] (2026-12-09 21:32)[/b]<br/><br/>正文
 * ```
 *
 * 处理口径与 JPC 完全一致：
 * 1. 楼中楼评论（`stripReplyTo=true`）里作者/时间行已在头部展示，开头模板整段剥掉；
 * 2. 其它位置，`[b]Reply to …[/b]` 整段套进 `[quote]`，交给渲染层的引用模板头特殊渲染；
 * 3. 匿名 uid 模板 `[uid]#anony_…[/uid]` 换成中文匿名名（保留 `[uid]` 标签边界）；
 * 4. 任何位置残留的裸 `#anony_<hex>` 再兜底换一遍。
 *
 * 纯字符串预处理，不解析；调用方在 `parse()` 之前套一层即可。
 */

import { anonymousNameOf } from '@/utils/anonymous'

/**
 * 开头的「Reply to … Post by … (时间)」整段（含可选 `[b]` 包裹与尾随 `<br>`）。
 *
 * 官方两种形态：`[tid=…]Topic[/tid]` 与 `[pid=…]Reply[/pid]`；`Post by` 后面的用户名
 * 可能带 `[uid]` 包裹，用户名用 `[\s\S]{0,200}?` 宽松匹配（与 JPC 同口径）。
 */
const LEADING_TEMPLATE =
  /^\s*(?:\[b\]\s*)?Reply to \[(?:pid|tid)=[\d,]+\](?:Reply|Topic)\[\/(?:pid|tid)\]\s*(?:\[b\]\s*)?Post by [\s\S]{0,200}?\(\d{4}-\d{1,2}-\d{1,2} \d{1,2}:\d{2}\)\s*(?:\[\/b\])?\s*(?:<br\s*\/?>\s*)*/i

/** `[b]Reply to …[/b]` 整段（可跨行、忽略大小写，懒匹配到最近的 `[/b]`）。 */
const REPLY_TO_BOLD = /(\[b\]Reply to[\s\S]+?\[\/b\])/gi

/**
 * 匿名 uid 模板：`[uid]#anony_<hex>[/uid]`。
 * 注意是**无参数**的 `[uid]`，匿名串在标签内部；换不出中文名时整段置空。
 */
const ANON_UID_TEMPLATE = /\[uid]\s*(#anony_[^\]]*?)\s*\[\/uid]/gi

/** 裸 `#anony_<hex>` 兜底：无论是否在 `[uid]` 内，任何位置残留都换中文匿名名。 */
const BARE_ANON = /#anony_[0-9a-f]{16,}/gi

/**
 * 回复模板归一。
 *
 * @param raw BBCode 原文
 * @param stripReplyTo 楼中楼/评论传 true（剥掉开头模板，作者/时间已在头部展示）
 */
export function normalizeReplyTemplate(raw: string, stripReplyTo = false): string {
  if (!raw) return raw
  let text = raw
  if (stripReplyTo) text = text.replace(LEADING_TEMPLATE, '')
  // 只在真的含模板时才走跨行正则，避免每层楼都白跑一次扫描
  if (text.toLowerCase().includes('reply to')) {
    text = text.replace(REPLY_TO_BOLD, (_m, g1: string) => `[quote]${g1}[/quote]`)
  }
  if (text.toLowerCase().includes('#anony_')) {
    // 匿名 uid 模板 → 中文匿名名；保留 [uid] 标签边界，避免回复/引用模板头把标签后的
    // 「(N楼)」等附注卷进用户名。渲染层对匿名 uid 本来就不挂链接，只显示标签内名字。
    text = text.replace(ANON_UID_TEMPLATE, (_m, g1: string) => {
      const name = anonymousNameOf(g1.trim()) ?? ''
      return name ? `[uid]${name}[/uid]` : ''
    })
    // 防御性兜底：裸 `#anony_<hex>` 残留换成中文名，换不出来保留原串
    text = text.replace(BARE_ANON, (m) => anonymousNameOf(m) ?? m)
  }
  return text
}