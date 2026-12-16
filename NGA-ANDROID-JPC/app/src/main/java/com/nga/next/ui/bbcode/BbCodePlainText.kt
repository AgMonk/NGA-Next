package com.nga.next.ui.bbcode

import com.nga.bbscode.decodeHtmlEntities

/**
 * 把 BBCode 原文收成纯文本（5.12 编辑历史 / 历史对比口径）。
 *
 * 历史版本要能看清文字差异，**不渲染富文本样式**：标签剥掉、标签内文字保留。普通方括号
 * 文本（如 `[这不是标签]`、`[12345]`）不是合法标签名，原样保留，不会被误吃。
 *
 * 处理顺序：
 * 1. HTML 实体反转义（统一走库内纯函数 [decodeHtmlEntities]）；
 * 2. `<br/>` → 换行；
 * 3. 剥掉 `[beforeeditby]…[/beforeeditby]` 编辑留痕块（开标签 / 闭标签各自兜底）；
 * 4. 剥掉常见 BBCode 标签（保留内文）。
 */
fun toPlainText(raw: String): String {
    var text = decodeHtmlEntities(raw)
    text = BR_TAG.replace(text, "\n")
    text = BEFOREEDIT_BLOCK.replace(text, "")
    text = BEFOREEDIT_OPEN.replace(text, "")
    text = BEFOREEDIT_CLOSE.replace(text, "")
    text = BB_TAG.replace(text, "")
    return text.trim()
}

/** `<br/>` / `<br>` / `<br />`：正文换行，纯文本里保留为 `\n`。 */
private val BR_TAG = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)

/** 整段 `[beforeeditby]…[/beforeeditby]`：编辑留痕，整段摘掉（对齐 web-vite `topicRead.ts:1502`）。 */
private val BEFOREEDIT_BLOCK = Regex(
    """\[beforeeditby\][\s\S]*?\[/beforeeditby\]""",
    RegexOption.IGNORE_CASE,
)

/** 没有闭合标签时兜底：摘掉开标签 `[beforeeditby]<uid>`。 */
private val BEFOREEDIT_OPEN = Regex("""\[beforeeditby\][^\]]*]""", RegexOption.IGNORE_CASE)

/** 兜底：摘掉残留的闭标签 `[/beforeeditby]`。 */
private val BEFOREEDIT_CLOSE = Regex("""\[/beforeeditby\]""", RegexOption.IGNORE_CASE)

/**
 * NGA 常见 BBCode 标签（含 `=参数` 的开标签与 `[/…]` 闭标签）。
 * 标签名只认 ASCII 字母开头：方括号里是中文 / 数字等普通文本时不会被当成标签。
 * 只剥标签，标签之间夹的正文保留。
 */
private val BB_TAG = Regex(
    """\[/?[a-zA-Z][a-zA-Z0-9:_-]*(?:[^\]\r\n]{0,200})?]""",
    RegexOption.IGNORE_CASE,
)
