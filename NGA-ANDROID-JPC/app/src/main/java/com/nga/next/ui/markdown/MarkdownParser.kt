package com.nga.next.ui.markdown

/**
 * 轻量 Markdown 解析器（GitHub Release 更新说明用）。
 *
 * 覆盖更新说明常见语法：ATX 标题、段落、无序/有序列表（含缩进与任务列表）、围栏代码块、
 * 引用块、分隔线，以及行内粗体/斜体/删除线/行内代码/链接/图片/自动链接。
 * 不依赖第三方 Markdown 库，便于在 JVM 单测里直接验证解析结果。
 */

sealed interface MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock
    data class Paragraph(val text: String) : MdBlock
    data class ListBlock(val items: List<MdListItem>) : MdBlock
    data class CodeBlock(val code: String, val language: String?) : MdBlock
    data class Quote(val blocks: List<MdBlock>) : MdBlock
    data object Divider : MdBlock
}

data class MdListItem(
    val level: Int,
    val ordered: Boolean,
    val text: String,
)

sealed interface MdInline {
    data class Text(val text: String) : MdInline
    data class Code(val text: String) : MdInline
    data class Strong(val children: List<MdInline>) : MdInline
    data class Emphasis(val children: List<MdInline>) : MdInline
    data class Strikethrough(val children: List<MdInline>) : MdInline
    data class Link(val children: List<MdInline>, val url: String) : MdInline
    data class Image(val alt: String, val url: String) : MdInline
    data object LineBreak : MdInline
}

private val HEADING_RE = Regex("""^\s{0,3}(#{1,6})\s+(.+?)\s*#*\s*$""")
private val FENCE_RE = Regex("""^\s*(`{3,}|~{3,})(.*)$""")
private val LIST_ITEM_RE = Regex("""^(\s*)([-*+]|\d+[.)])\s+(.*)$""")
private val HR_RE = Regex("""^\s{0,3}([-*_])(?:\s*\1){2,}\s*$""")
private val HTML_TAG_RE = Regex("""^/?[a-zA-Z][a-zA-Z0-9-]*(?:\s+[^<>]*)?/?$""")
private val TASK_ITEM_RE = Regex("""^\[([ xX])]\s+(.*)$""")

/** 解析整段 Markdown 为块级结构；空白输入返回空列表。 */
fun parseMarkdown(source: String): List<MdBlock> {
    if (source.isBlank()) return emptyList()
    val normalized = source.replace("\r\n", "\n").replace('\r', '\n')
    val cleaned = stripHtmlCommentsOutsideCodeFences(normalized)
    return parseBlocksFromLines(cleaned.split('\n'))
}

private fun parseBlocksFromLines(lines: List<String>): List<MdBlock> {
    val blocks = mutableListOf<MdBlock>()
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        if (line.isBlank()) {
            i++
            continue
        }

        val fence = FENCE_RE.matchEntire(line)
        if (fence != null) {
            val marker = fence.groupValues[1]
            val fenceChar = marker.first()
            val fenceLen = marker.length
            val language = fence.groupValues[2].trim().takeIf { it.isNotEmpty() }
            val code = mutableListOf<String>()
            i++
            while (i < lines.size) {
                val candidate = lines[i]
                val trimmed = candidate.trimStart()
                val run = trimmed.takeWhile { it == fenceChar }.length
                if (run >= fenceLen && trimmed.drop(run).isBlank()) {
                    i++
                    break
                }
                code += candidate
                i++
            }
            blocks += MdBlock.CodeBlock(code.joinToString("\n"), language)
            continue
        }

        val heading = HEADING_RE.matchEntire(line)
        if (heading != null) {
            blocks += MdBlock.Heading(
                level = heading.groupValues[1].length,
                text = heading.groupValues[2].trim(),
            )
            i++
            continue
        }

        if (HR_RE.matches(line)) {
            blocks += MdBlock.Divider
            i++
            continue
        }

        if (line.trimStart().startsWith(">")) {
            val quotedLines = mutableListOf<String>()
            while (i < lines.size && lines[i].trimStart().startsWith(">")) {
                val rest = lines[i].trimStart().removePrefix(">")
                quotedLines += rest.removePrefix(" ")
                i++
            }
            blocks += MdBlock.Quote(parseBlocksFromLines(quotedLines))
            continue
        }

        val listItem = LIST_ITEM_RE.matchEntire(line)
        if (listItem != null) {
            val items = mutableListOf<MdListItem>()
            var topOrdered: Boolean? = null
            while (i < lines.size) {
                val candidate = lines[i]
                if (candidate.isBlank()) break
                val match = LIST_ITEM_RE.matchEntire(candidate)
                if (match != null) {
                    val indent = match.groupValues[1].length
                    val marker = match.groupValues[2]
                    val ordered = marker.first().isDigit()
                    if (indent == 0) {
                        if (topOrdered == null) {
                            topOrdered = ordered
                        } else if (topOrdered != ordered) {
                            break
                        }
                    }
                    items += MdListItem(
                        level = (indent / 2).coerceIn(0, 5),
                        ordered = ordered,
                        text = match.groupValues[3].trim(),
                    )
                    i++
                } else if (
                    items.isNotEmpty() &&
                    candidate.firstOrNull()?.let { it == ' ' || it == '\t' } == true &&
                    !startsBlock(candidate)
                ) {
                    val last = items.last()
                    items[items.lastIndex] = last.copy(text = last.text + "\n" + candidate.trim())
                    i++
                } else {
                    break
                }
            }
            blocks += MdBlock.ListBlock(items)
            continue
        }

        val paragraph = mutableListOf<String>()
        while (i < lines.size && !startsBlock(lines[i])) {
            paragraph += lines[i].trim()
            i++
        }
        if (paragraph.isNotEmpty()) {
            blocks += MdBlock.Paragraph(paragraph.joinToString("\n"))
        } else {
            // 理论上不会到这个分支；兜底跳过当前行，避免死循环
            i++
        }
    }
    return blocks
}

private fun startsBlock(line: String): Boolean {
    if (line.isBlank()) return true
    return FENCE_RE.matches(line) ||
        HEADING_RE.matches(line) ||
        HR_RE.matches(line) ||
        line.trimStart().startsWith(">") ||
        LIST_ITEM_RE.matches(line)
}

/**
 * 去掉代码块之外的 HTML 注释（如开发版 Release notes 末尾的 `<!-- dev-sha: ... -->`），
 * 避免把注释标记当正文展示。代码块内部原样保留。
 */
private fun stripHtmlCommentsOutsideCodeFences(text: String): String {
    val lines = text.split('\n')
    val out = mutableListOf<String>()
    var inFence = false
    var fenceChar = '`'
    var fenceLen = 0
    var inComment = false

    for (line in lines) {
        if (!inComment) {
            val fence = FENCE_RE.matchEntire(line)
            if (fence != null) {
                val marker = fence.groupValues[1]
                if (!inFence) {
                    inFence = true
                    fenceChar = marker.first()
                    fenceLen = marker.length
                    out += line
                    continue
                }
                if (marker.first() == fenceChar && marker.length >= fenceLen && fence.groupValues[2].isBlank()) {
                    inFence = false
                    out += line
                    continue
                }
            }
        }
        if (inFence) {
            out += line
            continue
        }

        var rest = line
        val kept = StringBuilder()
        while (rest.isNotEmpty()) {
            if (inComment) {
                val end = rest.indexOf("-->")
                if (end < 0) {
                    rest = ""
                } else {
                    rest = rest.substring(end + 3)
                    inComment = false
                }
            } else {
                val start = rest.indexOf("<!--")
                if (start < 0) {
                    kept.append(rest)
                    rest = ""
                } else {
                    kept.append(rest.substring(0, start))
                    rest = rest.substring(start + 4)
                    inComment = true
                }
            }
        }
        val value = kept.toString()
        if (value.isNotBlank() || !inComment) out += value
    }
    return out.joinToString("\n")
}

/** 解析行内 Markdown（粗体/斜体/删除线/行内代码/链接/图片/自动链接/换行）。 */
fun parseMarkdownInline(text: String): List<MdInline> {
    if (text.isEmpty()) return emptyList()
    return parseInlineInternal(text, allowLinks = true, depth = 0)
}

private data class LinkParts(val label: String, val url: String, val end: Int)

private fun parseInlineInternal(
    text: String,
    allowLinks: Boolean,
    depth: Int,
): List<MdInline> {
    if (text.isEmpty()) return emptyList()
    if (depth > 12) return listOf(MdInline.Text(text))

    val out = mutableListOf<MdInline>()
    val plain = StringBuilder()
    fun flush() {
        if (plain.isNotEmpty()) {
            out += MdInline.Text(plain.toString())
            plain.clear()
        }
    }

    var i = 0
    while (i < text.length) {
        val c = text[i]

        if (c == '\\' && i + 1 < text.length && text[i + 1] in "\\`*_{}[]()#+-.!~|>") {
            plain.append(text[i + 1])
            i += 2
            continue
        }

        if (c == '`') {
            var ticks = 0
            while (i + ticks < text.length && text[i + ticks] == '`') ticks++
            val close = findBacktickClose(text, i + ticks, ticks)
            if (close >= 0) {
                flush()
                var content = text.substring(i + ticks, close)
                if (
                    content.length >= 2 &&
                    content.first() == ' ' &&
                    content.last() == ' ' &&
                    content.isNotBlank()
                ) {
                    content = content.substring(1, content.length - 1)
                }
                out += MdInline.Code(content.replace('\n', ' '))
                i = close + ticks
                continue
            }
        }

        if (c == '!' && i + 1 < text.length && text[i + 1] == '[' && allowLinks) {
            val parsed = parseLinkAt(text, i + 1)
            if (parsed != null) {
                flush()
                val alt = inlinePlainText(parseInlineInternal(parsed.label, allowLinks = false, depth = depth + 1))
                out += MdInline.Image(alt = alt, url = parsed.url)
                i = parsed.end
                continue
            }
        }

        if (c == '[' && allowLinks) {
            val parsed = parseLinkAt(text, i)
            if (parsed != null) {
                flush()
                val children = parseInlineInternal(parsed.label, allowLinks = false, depth = depth + 1)
                out += MdInline.Link(children = children, url = parsed.url)
                i = parsed.end
                continue
            }
        }

        if (c == '<') {
            val close = text.indexOf('>', i + 1)
            if (close > i) {
                val inside = text.substring(i + 1, close).trim()
                if (
                    inside.startsWith("http://", ignoreCase = true) ||
                    inside.startsWith("https://", ignoreCase = true) ||
                    inside.startsWith("mailto:", ignoreCase = true)
                ) {
                    flush()
                    out += MdInline.Link(listOf(MdInline.Text(inside)), inside)
                    i = close + 1
                    continue
                }
                if (inside.equals("br", ignoreCase = true) || inside.replace(" ", "") == "br/") {
                    flush()
                    out += MdInline.LineBreak
                    i = close + 1
                    continue
                }
                if (HTML_TAG_RE.matches(inside)) {
                    // 普通 HTML 标签（如 <details>/<summary>）去掉标签本身，保留其中的文字
                    i = close + 1
                    continue
                }
            }
        }

        if (c == '~' && i + 1 < text.length && text[i + 1] == '~') {
            val close = text.indexOf("~~", i + 2)
            if (close > i + 2) {
                flush()
                out += MdInline.Strikethrough(
                    parseInlineInternal(text.substring(i + 2, close), allowLinks, depth + 1),
                )
                i = close + 2
                continue
            }
        }

        if (c == '*' || c == '_') {
            val triple = i + 2 < text.length && text[i + 1] == c && text[i + 2] == c
            val double = i + 1 < text.length && text[i + 1] == c
            val marker = when {
                triple -> "$c$c$c"
                double -> "$c$c"
                else -> "$c"
            }
            if (canOpenEmphasis(text, i, marker)) {
                val close = findEmphasisClose(text, i + marker.length, marker, c)
                if (close > i + marker.length) {
                    flush()
                    val inner = parseInlineInternal(
                        text.substring(i + marker.length, close),
                        allowLinks,
                        depth + 1,
                    )
                    out += when {
                        triple -> MdInline.Strong(listOf(MdInline.Emphasis(inner)))
                        double -> MdInline.Strong(inner)
                        else -> MdInline.Emphasis(inner)
                    }
                    i = close + marker.length
                    continue
                }
            }
        }

        if ((c == 'h' || c == 'H') && allowLinks && isBareUrlStart(text, i)) {
            val end = findBareUrlEnd(text, i)
            if (end > i) {
                var url = text.substring(i, end)
                while (url.isNotEmpty() && url.last() in ".,;:!?)]}") {
                    url = url.dropLast(1)
                }
                if (url.length > "https://".length) {
                    flush()
                    out += MdInline.Link(listOf(MdInline.Text(url)), url)
                    i += url.length
                    continue
                }
            }
        }

        if (c == '\n') {
            flush()
            out += MdInline.LineBreak
            i++
            continue
        }

        plain.append(c)
        i++
    }
    flush()
    return out
}

private fun findBacktickClose(text: String, from: Int, ticks: Int): Int {
    var pos = from
    while (pos < text.length) {
        val idx = text.indexOf('`', pos)
        if (idx < 0) return -1
        var run = 0
        while (idx + run < text.length && text[idx + run] == '`') run++
        if (run == ticks) return idx
        pos = idx + run
    }
    return -1
}

private fun parseLinkAt(text: String, startBracket: Int): LinkParts? {
    val closeBracket = findMatching(text, startBracket, '[', ']') ?: return null
    val openParen = closeBracket + 1
    if (openParen >= text.length || text[openParen] != '(') return null
    val closeParen = findMatching(text, openParen, '(', ')') ?: return null

    val label = text.substring(startBracket + 1, closeBracket)
    val destination = text.substring(openParen + 1, closeParen).trim()
    if (destination.isEmpty()) return null

    val url = if (destination.startsWith("<")) {
        val end = destination.indexOf('>')
        if (end < 0) return null
        destination.substring(1, end).trim()
    } else {
        val space = destination.indexOfFirst { it.isWhitespace() }
        (if (space < 0) destination else destination.substring(0, space)).trim()
    }
    if (url.isEmpty()) return null

    return LinkParts(label = label, url = url, end = closeParen + 1)
}

private fun findMatching(text: String, start: Int, open: Char, close: Char): Int? {
    var depth = 0
    var i = start
    while (i < text.length) {
        val c = text[i]
        if (c == '\\') {
            i += 2
            continue
        }
        if (c == open) {
            depth++
        } else if (c == close) {
            depth--
            if (depth == 0) return i
        }
        i++
    }
    return null
}

private fun canOpenEmphasis(text: String, start: Int, marker: String): Boolean {
    val after = start + marker.length
    if (after >= text.length || text[after].isWhitespace()) return false
    if (marker[0] == '_') {
        val before = text.getOrNull(start - 1)
        if (before != null && before.isLetterOrDigit()) return false
    }
    return true
}

private fun findEmphasisClose(text: String, from: Int, marker: String, ch: Char): Int {
    var pos = from
    while (true) {
        val idx = text.indexOf(marker, pos)
        if (idx < 0) return -1
        val beforeOk = idx > from && !text[idx - 1].isWhitespace()
        val afterIdx = idx + marker.length
        val afterOk = when {
            afterIdx >= text.length -> true
            ch == '_' -> !text[afterIdx].isLetterOrDigit()
            else -> true
        }
        val runOk = when (marker.length) {
            1 -> text.getOrNull(idx - 1) != ch && text.getOrNull(idx + 1) != ch
            2 -> text.getOrNull(idx + 2) != ch
            else -> true
        }
        if (beforeOk && afterOk && runOk) return idx
        pos = idx + 1
    }
}

private fun isBareUrlStart(text: String, index: Int): Boolean {
    val before = text.getOrNull(index - 1)
    if (before != null && (before.isLetterOrDigit() || before == '/' || before == ':')) return false
    return text.startsWith("http://", index, ignoreCase = true) ||
        text.startsWith("https://", index, ignoreCase = true)
}

private fun findBareUrlEnd(text: String, start: Int): Int {
    var i = start
    while (i < text.length) {
        val c = text[i]
        // 中文标点（如「。」）不属于裸 URL，遇到即截断，避免把句末标点带进链接
        if (c.isWhitespace() || c.code > 0x7E || c in "<>\"'`") break
        i++
    }
    return i
}

private fun inlinePlainText(inlines: List<MdInline>): String = buildString {
    for (inline in inlines) {
        when (inline) {
            is MdInline.Text -> append(inline.text)
            is MdInline.Code -> append(inline.text)
            is MdInline.Strong -> append(inlinePlainText(inline.children))
            is MdInline.Emphasis -> append(inlinePlainText(inline.children))
            is MdInline.Strikethrough -> append(inlinePlainText(inline.children))
            is MdInline.Link -> append(inlinePlainText(inline.children))
            is MdInline.Image -> append(inline.alt)
            MdInline.LineBreak -> append('\n')
        }
    }
}

/** 供测试和调试：按任务列表前缀拆分列表项文本；不是任务项返回 null。 */
internal fun splitTaskItem(text: String): Pair<Boolean, String>? {
    val match = TASK_ITEM_RE.matchEntire(text) ?: return null
    return (match.groupValues[1].equals("x", ignoreCase = true)) to match.groupValues[2].trim()
}

/** 将 Markdown 链接解析成可安全交给系统浏览器的地址；相对站内路径按 GitHub 仓库根补全。 */
internal fun resolveMarkdownUrl(raw: String): String? {
    val url = raw.trim()
    if (url.isEmpty()) return null
    return when {
        url.startsWith("http://", ignoreCase = true) ||
            url.startsWith("https://", ignoreCase = true) ||
            url.startsWith("mailto:", ignoreCase = true) -> url

        url.startsWith("/") -> "https://github.com$url"
        else -> null
    }
}