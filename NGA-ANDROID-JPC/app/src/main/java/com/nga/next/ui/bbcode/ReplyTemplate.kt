package com.nga.next.ui.bbcode

import com.nga.webapi.model.ANONYMOUS_PREFIX
import com.nga.webapi.model.anonymousNameOf

/**
 * 回复模板归一（对齐 web-vite `BbsCodeRender.vue:49-96` 的预处理）。
 *
 * 官方客户端发出来的回复/评论会在开头塞一段脚手架：
 *
 * ```
 * [b]Reply to [tid=48072949]Topic[/tid] Post by [uid=666120]Vincero[/uid] (2026-12-09 21:32)[/b]<br/><br/>正文
 * ```
 *
 * 官方 `bbscode.js:657/677` 把它当引用链处理，web-vite 的口径是：
 * 1. 楼中楼评论里，作者/时间行已经在头部展示，这段模板没有信息量 → **整段剥掉**（`stripReplyTo`）；
 * 2. 其它位置，`[b]Reply to …[/b]` 整段**套进 `[quote]`**，渲染成引用块而不是普通加粗文字；
 * 3. 匿名 uid 模板 `[uid]#anony_…[/uid]` 换成中文匿名名；任何位置残留的裸 `#anony_<hex>`
 *    再兜底换一遍（覆盖官方客户端各版模板形态）。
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
     * 匿名 uid 模板：`[uid]#anony_<hex>[/uid]`（web-vite `BbsCodeRender.vue:89`）。
     *
     * 注意是**无参数**的 `[uid]`，匿名串在标签内部；换不出中文名时整段置空（与 `?? ''` 同口径）。
     */
    private val ANON_UID_TEMPLATE = Regex(
        """\[uid]\s*(#anony_[^\]]*?)\s*\[/uid]""",
        RegexOption.IGNORE_CASE,
    )

    /** 裸 `#anony_<hex>` 兜底：无论是否在 `[uid]` 内，任何位置残留都换中文匿名名（web-vite:92）。 */
    private val BARE_ANON = Regex(
        """#anony_[0-9a-f]{16,}""",
        RegexOption.IGNORE_CASE,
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
        // 匿名 uid 模板 → 中文匿名名；保留 [uid] 标签边界，避免回复/引用模板头把标签后的
        // 「(N楼)」等附注卷进用户名。渲染层对匿名 uid 本来就不挂链接，只显示标签内名字。
        if (text.contains(ANONYMOUS_PREFIX, ignoreCase = true)) {
            text = ANON_UID_TEMPLATE.replace(text) { match ->
                val name = anonymousNameOf(match.groupValues[1].trim()) ?: ""
                if (name.isEmpty()) "" else "[uid]$name[/uid]"
            }
            // 防御性兜底：裸 `#anony_<hex>` 残留换成中文名，换不出来保留原串
            text = BARE_ANON.replace(text) { match ->
                anonymousNameOf(match.value) ?: match.value
            }
        }
        return text
    }
}
