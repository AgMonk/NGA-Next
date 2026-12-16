package com.nga.next.routes

import com.nga.next.ui.bbcode.BbCodeLite

/**
 * 需求 3：主题标题占位的纯逻辑（不碰 Compose，可直接 JVM 单测）。
 *
 * - [resolveTopicTitle]：API 回包标题优先；没回包时用外部带入的占位标题；都没有才回退 `主题 <tid>`。
 * - [listRowTitlePlain]：列表行标题归一为纯文本占位——先按既有口径解 HTML 实体
 *   （[BbCodeLite.unescapeHtml]，命名 / 十进制 / 十六进制实体一起解），再摘掉残留 BBCode 标签，
 *   避免占位标题上印出 `[b]` 之类的标记；空白返回空串，由调用方回退。
 */

/**
 * BBCode 标签（含 `=参数` / `:表情参数`）：`[` 或 `[/` 后紧跟 ASCII 字母 / 数字才算标签，
 * 中文方括号文案（如合集前缀 `[股市]`）不动。
 */
private val BBCode_TAG = Regex(
    """\[/?[a-zA-Z0-9][^\[\]]*\]""",
    RegexOption.IGNORE_CASE,
)

/**
 * 列表行标题 → 可作占位的纯文本。输入为 null / 空白或归一后为空时返回空串。
 */
internal fun listRowTitlePlain(raw: String?): String {
    if (raw.isNullOrBlank()) return ""
    val decoded = BbCodeLite.unescapeHtml(raw)
    return BBCode_TAG.replace(decoded, "").trim()
}

/**
 * 顶栏标题选择口径：
 * 1. API `state.title` 非空 → 用 API 标题（回包为准，占位只用于未返回前）；
 * 2. 否则外部占位 [placeholder] 非空 → 用占位；
 * 3. 都为空 → `主题 $tid`。
 *
 * 入选标题与列表行同一套归一（[listRowTitlePlain]：解 HTML 实体 + 摘残留 BBCode 标签），
 * 避免详情页顶栏把 `&amp;` / `&#39;` 之类实体直接印出来（Bug⑥，tid=48072644）。
 */
internal fun resolveTopicTitle(apiTitle: String, placeholder: String?, tid: Long): String {
    listRowTitlePlain(apiTitle).takeIf { it.isNotBlank() }?.let { return it }
    placeholder?.let { listRowTitlePlain(it) }.takeIf { !it.isNullOrBlank() }?.let { return it }
    return "主题 $tid"
}
