package com.nga.next.ui.bbcode

/**
 * 回复模板归一（对齐 web-vite `BbsCodeRender.vue:49-87` 的预处理）。
 *
 * 官方客户端发出来的回复/评论会在开头塞一段脚手架：
 *
 * ```
 * [b]Reply to [tid=48072949]Topic[/tid] Post by [uid=666120]Vincero[/uid] (2026-12-09 21:32)[/b]<br/><br/>正文
 * ```
 *
 * 官方 `bbscode.js:657/677` 把它当引用链处理，web-vite 的口径是：
 * 1. 楼中楼评论里，作者/时间行已经在头部展示，这段模板没有信息量 → **整段剥掉**（`stripReplyTo`）；
 * 2. 其它位置，`[b]Reply to …[/b]` 整段**套进 `[quote]`**，渲染成引用块而不是普通加粗文字。
 *
 * 这里只做纯字符串预处理（不解析），调用方在 `parse()` 之前套一层即可，
 * 与 web-vite 在 `preparedBbcode` 里先替换再渲染的顺序一致。
 */
internal object ReplyTemplate {

    /**
     * 开头的「Reply to … Post by … (时间)」整段（含可选的 `[b]` 包裹与尾随 `<br>`）。
     *
     * 官方两种形态：`[tid=…]Topic[/tid]` 与 `[pid=…]Reply[/pid]`；`Post by` 后面的用户名
     * 可能带 `[uid]` 包裹，web-vite 用 `[\s\S]{0,200}?` 宽松匹配，这里同口径。
     */
    private val LEADING_TEMPLATE = Regex(
        "^\\s*(?:\\[b\\]\\s*)?Reply to \\[(?:pid|tid)=[\\d,]+\\](?:Reply|Topic)\\[/(?:pid|tid)\\]\\s*" +
            "(?:\\[b\\]\\s*)?Post by [\\s\\S]{0,200}?\\(\\d{4}-\\d{1,2}-\\d{1,2} \\d{1,2}:\\d{2}\\)\\s*" +
            "(?:\\[/b\\])?\\s*(?:<br\\s*/?>\\s*)*",
        RegexOption.IGNORE_CASE,
    )

    /** `[b]Reply to …[/b]` 整段（可跨行，懒匹配到最近的 `[/b]`）。 */
    private val REPLY_TO_BOLD = Regex(
        "(\\[b\\]Reply to.+?\\[/b\\])",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )

    /**
     * @param stripReplyTo 楼中楼评论传 true（剥掉开头模板，作者/时间已在头部展示）
     */
    fun normalize(raw: String, stripReplyTo: Boolean = false): String {
        if (raw.isEmpty()) return raw
        var text = raw
        if (stripReplyTo) text = LEADING_TEMPLATE.replace(text, "")
        // 只在真的含模板时才走正则，避免每层楼都白跑一次 DOT_MATCHES_ALL 扫描
        if (text.contains("Reply to", ignoreCase = true)) {
            text = REPLY_TO_BOLD.replace(text) { "[quote]${it.value}[/quote]" }
        }
        return text
    }
}