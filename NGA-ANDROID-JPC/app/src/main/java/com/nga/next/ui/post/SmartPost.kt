package com.nga.next.ui.post

/**
 * A06 智能发帖优化（250 字折叠 / 引用折叠 / 模板改写，默认关）。
 *
 * 对齐旧 App `PostActivity` companion（`CONTENT_LIMIT = 250`）：
 * - 回填（prepare 预填）走 [smartPostPrefill]，顺序：清理用户名 1024 → 长引用折叠 → 破坏回复模板；
 * - 提交（发送前）走 [smartPostSubmit]，超长正文去掉模板 / 引用后仍超 250 字则整体包一层 `[quote]`。
 *
 * 纯字符串变换：不触 Android / MMKV，开关由调用方经 [enabled] 注入，JVM 单测可直接覆盖。
 */

/** 正文长度限制（对齐旧 App `CONTENT_LIMIT = 250`）：引用分组 / 超长正文均按此阈值裁决。 */
internal const val SMART_POST_CONTENT_LIMIT = 250

private const val COLLAPSE_START = "[collapse"
private const val COLLAPSE_END = "[/collapse]"

/** `[uid=xxx]…1024…[/uid]` 整段（旧 App `PATTEN_REPLACE_1024`）。 */
private val PATTERN_1024 = Regex("""\[uid.+?].*?(1024).*?\[/uid]""")

/** `[b]Post by …[/b]\n\n引用分组[/quote]`（旧 App `PATTEN_REPLACE_QUOTE`，分组贪婪跨行）。 */
private val PATTERN_QUOTE = Regex("""\[b]Post by .+?\[/b]\n\n([\s\S]+)\[/quote]""")

/** `[b]Reply to…[/b]` 回复模板加粗段（旧 App `PATTEN_REPLACE_REPLY`）。 */
private val PATTERN_REPLY = Regex("""\[b]Reply to.+?\[/b]""")

/** 成对 `[quote]…[/quote]`（旧 App `PATTEN_REPLACE_QUOTE_PAIR`，懒匹配）。 */
private val PATTERN_QUOTE_PAIR = Regex("""\[quote][\s\S]+?\[/quote]""")

/**
 * 删除用户名标记里的 `1024`（旧 App `replace1024`）：命中的 `[uid…]…[/uid]` 片段内去掉 `"1024"`。
 */
internal fun replace1024(content: String?): String? =
    content?.replace(PATTERN_1024) { match -> match.value.replace("1024", "") }

/**
 * 长引用处理（旧 App `replaceQuote`）：
 * - 引用分组长度 < 250 → 原样；
 * - 分组含未闭合 `[collapse` → 在分组后补 `[/collapse]`；
 * - 否则 → 用 `[collapse=引用内容已折叠]` + 分组 + `[/collapse]` 包起来。
 */
internal fun replaceQuote(content: String?): String? =
    content?.replace(PATTERN_QUOTE) { result ->
        val text = result.value
        val group = result.groupValues[1]
        when {
            group.length < SMART_POST_CONTENT_LIMIT -> text
            group.contains(COLLAPSE_START) && !group.contains(COLLAPSE_END) ->
                text.replace(group, "$group$COLLAPSE_END")
            else -> text.replace(group, "$COLLAPSE_START=引用内容已折叠]$group$COLLAPSE_END")
        }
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
 * [replace1024] → [replaceQuote] → [replaceReply]（顺序对齐旧 App `onPrepared`）。
 */
fun smartPostPrefill(content: String?, enabled: Boolean): String {
    if (!enabled) return content.orEmpty()
    return content
        ?.let { replace1024(it) }
        ?.let { replaceQuote(it) }
        ?.let { replaceReply(it) }
        .orEmpty()
}

/** 提交入口：[enabled] 为 false → 原样；为 true → [replacePostContent]。 */
fun smartPostSubmit(content: String, enabled: Boolean): String =
    if (!enabled) content else replacePostContent(content)
