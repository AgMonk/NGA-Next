package com.nga.next.ui.bbcode

import androidx.compose.ui.text.AnnotatedString
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.Base64

/** 选区还原用的 AnnotatedString 注解 tag。 */
internal const val SELECTION_SMILE_TAG = "nga:selection:smile"
internal const val SELECTION_IGNORE_TAG = "nga:selection:ignore"
internal const val SELECTION_IMAGE_TAG = "nga:selection:image"
internal const val IMAGE_SELECTION_TEXT = "[图片]"

/** 选中内容引用（携带楼层头信息，官方 prepare 未返回引用块时用于兜底）。 */
data class SelectedQuote(
    /** 已还原表情 BBCode 并做过引用转义的正文（直接放入 quote 块）。 */
    val text: String,
    val pid: Long,
    val tid: Long,
    val authorId: Long,
    val authorName: String,
    val postTime: String,
)

private val SMILE_CODE_REGEX = Regex("""\[s:[^\]\r\n]*]""")
private val BASE64_REGEX = Regex("""^[A-Za-z0-9+/]+={0,2}$""")

/** 把 `SelectionContainer.selectedTexts` 还原成可复制/引用的文本：表情还原为 BBCode、非表情图片为 `[图片]`。 */
fun restoreSelectedText(texts: List<AnnotatedString>): String =
    texts
        .map { restoreAnnotatedText(it) }
        .map { it.trim('\n') }
        .filter { it.isNotBlank() }
        .joinToString("\n")
        .trim()

/** 单条已选文本还原：替换表情/图片/忽略占位注解，清理行内占位符（`\uFFFC`）。 */
fun restoreAnnotatedText(text: AnnotatedString): String {
    data class Replacement(val start: Int, val end: Int, val value: String)

    val replacements = buildList {
        text.getStringAnnotations(SELECTION_SMILE_TAG, 0, text.length).forEach {
            if (it.start < it.end) add(Replacement(it.start, it.end, it.item))
        }
        text.getStringAnnotations(SELECTION_IGNORE_TAG, 0, text.length).forEach {
            if (it.start < it.end) add(Replacement(it.start, it.end, ""))
        }
        text.getStringAnnotations(SELECTION_IMAGE_TAG, 0, text.length).forEach {
            if (it.start < it.end) add(Replacement(it.start, it.end, it.item.ifBlank { IMAGE_SELECTION_TEXT }))
        }
    }.sortedBy { it.start }

    val out = StringBuilder(text.length)
    var cursor = 0
    for (r in replacements) {
        if (r.start < cursor) continue
        appendClean(out, text.text, cursor, r.start)
        out.append(r.value)
        cursor = r.end
    }
    appendClean(out, text.text, cursor, text.length)
    return out.toString()
}

private fun appendClean(out: StringBuilder, raw: String, start: Int, end: Int) {
    for (i in start until end) {
        val ch = raw[i]
        if (ch != '\uFFFC') out.append(ch)
    }
}

/** 选中文本作为引用正文前做 BBCode 转义；已还原的 `[s:...]` 表情标签原样保留。 */
fun escapeSelectedForQuote(text: String): String {
    val out = StringBuilder(text.length)
    var cursor = 0
    for (m in SMILE_CODE_REGEX.findAll(text)) {
        appendEscapedPlain(out, text, cursor, m.range.first)
        out.append(m.value)
        cursor = m.range.last + 1
    }
    appendEscapedPlain(out, text, cursor, text.length)
    return out.toString()
}

private fun appendEscapedPlain(out: StringBuilder, raw: String, start: Int, end: Int) {
    for (i in start until end) {
        when (val ch = raw[i]) {
            '[' -> out.append("&#91;")
            ']' -> out.append("&#93;")
            else -> out.append(ch)
        }
    }
}

/** 普通 UTF-8 文本 → 标准 Base64。 */
fun encodeBase64(text: String): String =
    Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8))

/** Base64 → 密文 BBCode 模板：`[quote][collapse=Base64]密文[/collapse][/quote]`。 */
fun base64Bbcode(cipher: String): String =
    "[quote][collapse=Base64]$cipher[/collapse][/quote]"

/**
 * 严格判定并解码 Base64（选中文本「解码」菜单项与识别共用）：
 * - 去空白后长度 ≥ 8、4 的倍数、标准字符集（含可选 `=` 填充）；
 * - 字节必须是合法 UTF-8，且不含除 `\n\r\t` 外的控制字符；
 * - 解码失败返回 null。
 */
fun decodeBase64Strict(input: String): String? {
    val compact = input.filterNot { it.isWhitespace() }
    if (compact.length < 8 || compact.length % 4 != 0) return null
    if (!BASE64_REGEX.matches(compact)) return null
    val bytes = runCatching { Base64.getDecoder().decode(compact) }.getOrNull() ?: return null
    val decoder = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
    val decoded = runCatching { decoder.decode(ByteBuffer.wrap(bytes)).toString() }.getOrNull() ?: return null
    if (decoded.isEmpty()) return null
    if (decoded.any { it.code < 0x20 && it != '\n' && it != '\r' && it != '\t' }) return null
    if (decoded.any { it == '\u007F' }) return null
    return decoded
}

fun isBase64Decodable(text: String): Boolean = decodeBase64Strict(text) != null

/**
 * 把服务端 quote prepare 预填正文里的官方引用正文替换成选中文本；
 * 找不到官方 `[quote]` 模板块时按楼层信息拼一份兜底引用。
 */
fun applySelectedQuote(
    officialPrefill: String,
    selection: SelectedQuote,
    tid: Long = selection.tid,
    pid: Long = selection.pid,
): String {
    val official = officialPrefill
    val open = official.indexOf("[quote]", ignoreCase = true)
    if (open >= 0) {
        val close = findMatchingQuoteClose(official, open + "[quote]".length)
        if (close >= 0) {
            val inner = official.substring(open + "[quote]".length, close)
            val replacedInner = replaceQuoteInnerBody(inner, selection.text)
            if (replacedInner != null) {
                return official.substring(0, open) +
                    "[quote]" + replacedInner + "[/quote]" +
                    official.substring(close + "[/quote]".length)
            }
        }
    }
    return quoteFallback(selection, tid, pid)
}

/** 在 `[quote]` 后按嵌套深度找配对的 `[/quote]`（忽略大小写）；找不到返回 -1。 */
private fun findMatchingQuoteClose(text: String, start: Int): Int {
    var depth = 1
    var i = start
    while (i < text.length) {
        val openIdx = text.indexOf("[quote", i, ignoreCase = true)
        val closeIdx = text.indexOf("[/quote]", i, ignoreCase = true)
        if (closeIdx < 0) return -1
        if (openIdx in i until closeIdx) {
            // `[quote=...]` / `[quote]` 都算开标签；要求紧跟 `]`，避免误伤普通文本
            val bracket = text.indexOf(']', openIdx)
            if (bracket > openIdx) {
                depth++
                i = bracket + 1
                continue
            }
        }
        depth--
        if (depth == 0) return closeIdx
        i = closeIdx + "[/quote]".length
    }
    return -1
}

/** 保留引用模板头（到 `[/b]` 为止），把后面正文整体换成选中文本；无 `[/b]` 返回 null 走兜底。 */
private fun replaceQuoteInnerBody(inner: String, selectedText: String): String? {
    val boldEnd = inner.indexOf("[/b]", ignoreCase = true)
    if (boldEnd < 0) return null
    val headerEnd = boldEnd + "[/b]".length
    return inner.substring(0, headerEnd) + "\n\n" + selectedText.trim() + "\n"
}

/** 官方未返回 quote 模板时的兜底引用块（与官方 `[quote][pid=..]Reply[/pid] [b]Post by ...[/b]` 同形）。 */
fun quoteFallback(selection: SelectedQuote, tid: Long, pid: Long): String {
    val author = selection.authorName.trim().ifEmpty { "未知用户" }
    val time = selection.postTime.trim().ifEmpty { "1970-01-01 00:00" }
    return buildString {
        append("[quote]")
        append("[pid=").append(pid).append(',').append(tid).append(",1]Reply[/pid] ")
        append("[b]Post by [uid=").append(selection.authorId).append(']').append(author).append("[/uid] (").append(time).append("):[/b]")
        append("\n\n")
        append(selection.text.trim())
        append("\n[/quote]\n\n")
    }
}