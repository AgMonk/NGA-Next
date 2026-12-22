package com.nga.next.ui.post

/**
 * A06 智能发帖优化（250 字折叠 / 引用折叠 / 模板改写，默认关）。
 *
 * 对齐旧 App `PostActivity` companion（`CONTENT_LIMIT = 250`）：
 * - 回填（prepare 预填）走 [smartPostPrefill]，顺序：长引用折叠 → 破坏回复模板；
 * - 提交（发送前）走 [smartPostSubmit]，超长正文去掉模板 / 引用后仍超 250 字则整体包一层 `[quote]`。
 *
 * 纯字符串变换：不触 Android / MMKV，开关由调用方经 [enabled] 注入，JVM 单测可直接覆盖。
 */

/** 正文长度限制（对齐旧 App `CONTENT_LIMIT = 250`）：引用分组 / 超长正文均按此阈值裁决。 */
internal const val SMART_POST_CONTENT_LIMIT = 250

private const val COLLAPSE_START = "[collapse"
private const val COLLAPSE_END = "[/collapse]"

/** `[b]Post by …[/b]\n\n引用分组[/quote]`（旧 App `PATTEN_REPLACE_QUOTE`，分组贪婪跨行）。 */
private val PATTERN_QUOTE = Regex("""\[b]Post by .+?\[/b]\n\n([\s\S]+)\[/quote]""")

/** `[b]Reply to…[/b]` 回复模板加粗段（旧 App `PATTEN_REPLACE_REPLY`）。 */
private val PATTERN_REPLY = Regex("""\[b]Reply to.+?\[/b]""")

/** 成对 `[quote]…[/quote]`（旧 App `PATTEN_REPLACE_QUOTE_PAIR`，懒匹配）。 */
private val PATTERN_QUOTE_PAIR = Regex("""\[quote][\s\S]+?\[/quote]""")

/** 完整的 collapse 开/闭标签（不含 `[/collapse]`）。 */
private val PATTERN_COLLAPSE_OPEN = Regex("""\[collapse(?:=[^\]]*)?]""")
private val PATTERN_COLLAPSE_CLOSE = Regex("""\[/collapse]""")

/** 引用里的折叠块被服务端截断时的占位文案。 */
private const val TRUNCATED_COLLAPSE_MARK = "[del]~折叠内容已被截断~[/del]"

/**
 * 清理服务端 250 字截断留下的尾部半截标签（只在恰好 250 字的截断边界上处理）：
 * 最后一个 `[` 之后没有 `]`（如 `[/collapse`、`[/colla`、`[colla`、`[/`）时整段丢弃。
 */
internal fun stripTruncatedTrailingTag(group: String): String {
    if (group.length != SMART_POST_CONTENT_LIMIT) return group
    val lastOpen = group.lastIndexOf('[')
    val lastClose = group.lastIndexOf(']')
    if (lastOpen < 0 || lastOpen < lastClose) return group
    val tail = group.substring(lastOpen)
    return if (tail.contains('\n') || tail.contains('\r')) group else group.substring(0, lastOpen)
}

/**
 * 处理引用分组里的折叠标签：
 * - 完整开/闭 `[collapse]` 数量不一致（不论哪边多）→ 截断替换：
 *   起始位置 `max(0, 第一个开标签位置)`，结束位置 `max(最后一个闭标签结束位置, 250)`，
 *   中间整段替换为 `[del]~折叠内容已被截断~[/del]`；
 * - 不含折叠但分组达到 250 字 → 套一层 `[collapse=引用内容已折叠]…[/collapse]`；
 * - 折叠数量一致（已闭合）→ 原样返回。
 */
internal fun handleQuoteCollapse(group: String): String {
    val normalized = stripTruncatedTrailingTag(group)
    val openMatches = PATTERN_COLLAPSE_OPEN.findAll(normalized).toList()
    val closeMatches = PATTERN_COLLAPSE_CLOSE.findAll(normalized).toList()
    return when {
        openMatches.size != closeMatches.size -> {
            val start = maxOf(0, openMatches.firstOrNull()?.range?.first ?: -1)
            val lastCloseEnd = closeMatches.lastOrNull()?.range?.last?.plus(1) ?: -1
            val end = maxOf(lastCloseEnd, SMART_POST_CONTENT_LIMIT).coerceAtMost(normalized.length)
            val safeStart = start.coerceAtMost(normalized.length)
            val safeEnd = end.coerceAtLeast(safeStart)
            normalized.substring(0, safeStart) + TRUNCATED_COLLAPSE_MARK + normalized.substring(safeEnd)
        }
        openMatches.isEmpty() -> "$COLLAPSE_START=引用内容已折叠]$normalized$COLLAPSE_END"
        else -> normalized
    }
}

/**
 * 长引用处理（旧 App `replaceQuote`）：
 * - 引用分组长度 < 250 → 原样；
 * - 分组 ≥ 250 → 交给 [handleQuoteCollapse]：折叠标签数量不一致时替换为截断提示，
 *   不含折叠时套一层 `[collapse=引用内容已折叠]`。
 */
internal fun replaceQuote(content: String?): String? =
    content?.replace(PATTERN_QUOTE) { result ->
        val text = result.value
        val group = result.groupValues[1]
        if (group.length < SMART_POST_CONTENT_LIMIT) return@replace text
        text.replace(group, handleQuoteCollapse(group))
    }

/**
 * 破坏回复模板（旧 App `replaceReply`）：命中的 `[b]Reply to…[/b]` 片段里去掉 `(` 与 `)`。
 */
internal fun replaceReply(content: String?): String? =
    content?.replace(PATTERN_REPLY) { result -> result.value.replace("(", "").replace(")", "") }

/**
 * 提交前智能包装（旧 App `replacePostContent`，开关判定已上移到 [smartPostSubmit]）：
 * 去掉回复模板与成对引用框后，剩余正文仍 ≥ 250 字 → 整体包一层 `"[quote]\n$content\n[/quote]"`；
 * 否则原样返回。
 */
internal fun replacePostContent(content: String): String {
    if (content.length < SMART_POST_CONTENT_LIMIT) return content
    val countText = content
        .replace(PATTERN_REPLY, "")
        .replace(PATTERN_QUOTE_PAIR, "")
    return if (countText.length < SMART_POST_CONTENT_LIMIT) content
    else "[quote]\n$content\n[/quote]"
}

/**
 * prepare 预填入口：[enabled] 为 false → 原样（null 归空串）；为 true 依次
 * [replaceQuote] → [replaceReply]（顺序对齐旧 App `onPrepared`）。
 */
fun smartPostPrefill(content: String?, enabled: Boolean): String {
    if (!enabled) return content.orEmpty()
    return content
        ?.let { replaceQuote(it) }
        ?.let { replaceReply(it) }
        .orEmpty()
}

/** 提交入口：[enabled] 为 false → 原样；为 true → [replacePostContent]。 */
fun smartPostSubmit(content: String, enabled: Boolean): String =
    if (!enabled) content else replacePostContent(content)
