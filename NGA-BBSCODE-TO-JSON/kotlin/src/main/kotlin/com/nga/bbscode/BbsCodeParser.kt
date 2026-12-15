/*
 * NGA BBCode → AST 解析器（Kotlin）
 *
 * 与 `NGA-WEB-VITE/src/utils/bbscode/{tags,preprocess,parser}.ts` **逐条等价**：
 * 标签表、预处理顺序、短别名防护、表情形态、参数按标签名分派、`[fixsize]` 包到作用域末尾。
 * 差异清单与对齐结论见 `NGA-ANDROID-JPC/开发计划.md` §6.1。
 *
 * 依赖：纯 Kotlin（无 Jackson、无 Android）。JSON 输出是手写序列化，仅供测试/调试，
 * 生产链路只吃 AST。
 */

package com.nga.bbscode

// ========== AST ==========

sealed class BbsNode {
    abstract val type: String
}

data class TextNode(
    override val type: String = "text",
    val content: String,
) : BbsNode()

data class TagNode(
    override val type: String = "tag",
    val name: String,
    val rawParams: String? = null,
    val params: Map<String, String> = emptyMap(),
    val children: List<BbsNode> = emptyList(),
) : BbsNode()

data class NewlineNode(
    override val type: String = "newline",
) : BbsNode()

/**
 * @param preprocessed 预处理后的串（调试用；含 `\u0007` 换行占位符）
 * @param warnings 未闭合、超深嵌套等告警，只用于日志，不影响渲染
 */
data class ParseResult(
    val children: List<BbsNode>,
    val source: String,
    val preprocessed: String = "",
    val warnings: List<String> = emptyList(),
)

/** 解析选项（对齐 web-vite `ParseOptions`）。 */
data class ParseOptions(
    /** 保留正文里已有的 HTML 实体（`&nbsp;` 等）不做二次转义 */
    val preserveHtmlEntities: Boolean = false,
    /** Markdown 兼容模式（服务端 `opt & 65536`） */
    val markdownCompat: Boolean = false,
    val maxDepth: Int = 20,
)

// ========== 标签配置 ==========

data class TagConfig(
    val name: String,
    val aliases: Set<String> = emptySet(),
    val selfClosing: Boolean = false,
    val rawContent: Boolean = false,
    val maxNesting: Int? = null,
    /** 参数模式：默认 key=value，`space` = key val key val 交替 */
    val paramMode: String = "keyValue",
    /** 预处理阶段直接移除（不进 AST） */
    val preprocessRemove: Boolean = false,
)

object TagRegistry {
    val configs: List<TagConfig> = listOf(
        // 基础样式
        TagConfig("bold", aliases = setOf("b")),
        TagConfig("italic", aliases = setOf("i")),
        TagConfig("underline", aliases = setOf("u")),
        TagConfig("strikethrough", aliases = setOf("del")),
        TagConfig("superscript", aliases = setOf("sup")),
        TagConfig("subscript", aliases = setOf("sub")),
        TagConfig("color"),
        TagConfig("size"),
        TagConfig("font"),
        // [l]/[r] 是独立的浮动块标签（官方 bbscode.js:3394 → <span class="left|right">），
        // 与 [align=xxx]（text-align）语义不同，不能作为 align 的别名归一
        TagConfig("left", aliases = setOf("l")),
        TagConfig("right", aliases = setOf("r")),
        TagConfig("align"),
        TagConfig("span"),

        // 链接
        TagConfig("url"),
        TagConfig("attach"),
        TagConfig("urlreplace", rawContent = true),

        // 引用
        TagConfig("quote", maxNesting = 10),

        // 列表
        TagConfig("list", maxNesting = 5),
        TagConfig("*", selfClosing = true),

        // 表格
        TagConfig("table"),
        TagConfig("tr"),
        TagConfig("td"),

        // 媒体
        TagConfig("img"),
        TagConfig("flash"),
        TagConfig("media"),
        TagConfig("iframe"),
        TagConfig("album"),

        // 折叠/随机
        TagConfig("collapse"),
        TagConfig("randomblock"),

        // 代码（内部不递归）
        TagConfig("code", rawContent = true),

        // 内部链接
        TagConfig("tid"),
        TagConfig("pid"),
        TagConfig("fid"),
        TagConfig("stid"),
        TagConfig("uid"),

        // 表情
        TagConfig("smile", aliases = setOf("s"), selfClosing = true),

        // 其他
        TagConfig("dice", rawContent = true),
        TagConfig("crypt", rawContent = true),
        TagConfig("heading", aliases = setOf("h")),
        TagConfig("lessernuke"),
        TagConfig("atUser", aliases = setOf("at")),

        // 版头/高级布局（参数为 key val 交替）
        TagConfig("fixsize", paramMode = "space", maxNesting = 2),
        TagConfig("style", paramMode = "space", maxNesting = 10),
        TagConfig("parentfitwidth", paramMode = "space"),
        TagConfig("aligntobottom"),
        TagConfig("extendtop"),

        // 注释/标记（预处理移除）
        TagConfig("comment", selfClosing = true, preprocessRemove = true),
        TagConfig("stripbr", selfClosing = true, preprocessRemove = true),
    )

    private val lookup: Map<String, TagConfig> = buildMap {
        for (cfg in configs) {
            put(cfg.name.lowercase(), cfg)
            for (alias in cfg.aliases) put(alias.lowercase(), cfg)
        }
    }

    /** 所有已知标签名（含别名），按长度降序，供正则优先匹配长名。 */
    val allNames: List<String> by lazy { lookup.keys.sortedByDescending { it.length } }

    fun resolve(raw: String): TagConfig? = lookup[raw.lowercase()]

    fun normalize(raw: String): String = resolve(raw)?.name ?: raw.lowercase()
}

// ========== 预处理 ==========

const val NL_PLACEHOLDER: Char = '\u0007'

private val TAG_NAME_PATTERN: String by lazy {
    TagRegistry.allNames.joinToString("|") { Regex.escape(it) }
}

/**
 * 标签正则（与 web-vite 一致，参数部分**不要求**以 `=`/空格开头）：
 * `[img-1]`、`[tid123]`、`[tid=123]`、`[td width=80]` 都要能匹配。
 */
private val TAG_REGEX: Regex by lazy {
    Regex("""^\[(/)?($TAG_NAME_PATTERN)([^\]]{0,200})?\]""", RegexOption.IGNORE_CASE)
}

/** 允许不写闭合标签、直接包到所在作用域末尾的标签（官方版头模板只写 `[fixsize …]`）。 */
private val SCOPE_TO_END_TAGS = setOf("fixsize")

private val HTML_ESCAPE_MAP = mapOf(
    '<' to "&lt;", '>' to "&gt;", '"' to "&quot;",
    '\'' to "&#39;", '$' to "&#36;", '\\' to "&#92;",
)

/** HTML 编码（不转 `&`，否则破坏已有实体）。 */
fun htmlEscape(text: String): String = buildString(text.length) {
    for (ch in text) append(HTML_ESCAPE_MAP[ch] ?: ch)
}

/** HTML 解码（`&lt; &gt; &quot; &amp;` + 十进制/十六进制实体）。 */
fun htmlUnescape(text: String): String {
    if (text.indexOf('&') < 0) return text
    return text
        .replace(Regex("""&(lt|gt|quot|amp);""")) { m ->
            when (m.groupValues[1]) {
                "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; else -> "&"
            }
        }
        .replace(Regex("""&#(\d+);""")) { m ->
            m.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: m.value
        }
        .replace(Regex("""&#x([0-9a-fA-F]+);""")) { m ->
            m.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: m.value
        }
}

/** 表情归一：`[s:1]` → `[smile=1]`，`[s:ac:goodjob]` → `[smile=ac:goodjob]`。 */
fun preprocessSmiles(text: String): String {
    var result = text.replace(Regex("""\[s:(\d+(?::\d+)*)\]""", RegexOption.IGNORE_CASE), "[smile=$1]")
    // 表情名不含 '['：`[^\]]+` 会越过表情名吞到下一个 ']'（如
    // `[s:ac:哭笑]<br/>[img]./x.jpg[/img]` 会把中间的 <br/>[img] 全当表情参数，
    // 导致后续标签丢失——实测 2026-12-09 tid=48057453 主楼）
    result = result.replace(
        Regex("""\[s:([a-z0-9]+):([^\[\]]+)\]""", RegexOption.IGNORE_CASE),
        "[smile=$1:$2]",
    )
    return result
}

/**
 * `[lessernuke1]` / `[lessernuke2]` / `[lessernuke3]` 归一成 `[lessernuke=N]`（+ 无数字的
 * `[lessernuke]` 闭合标记）。
 *
 * 为什么必须预处理：官方的级别是**标签名的一部分**（`bbscode.js:1406` 的
 * `/\[lessernuke(\d)?\]/`），而我们的标签表按「名字 + 参数」切分，`[lessernuke2]` 会先命中
 * 名字 `lessernuke`、把 `2` 当参数，随后 `[/lessernuke2]` 找不到配对的 `[/lessernuke]`，
 * 整块被当文本保留（实测就是「处罚块原样打出标签」）。归一成参数形态后，开闭标记回到同一
 * 个名字上，级别也顺手落在 `params["value"]`，两引擎取值口径一致（见 [NukeLevel]）。
 */
fun preprocessNukeLevels(text: String): String {
    if (!text.contains("lessernuke", ignoreCase = true)) return text
    return text
        .replace(Regex("""\[lessernuke(\d)\]""", RegexOption.IGNORE_CASE), "[lessernuke=$1]")
        .replace(Regex("""\[/lessernuke(\d)\]""", RegexOption.IGNORE_CASE), "[/lessernuke]")
}

/** `<br>` / `<br/>` / `<br />` → 换行占位符。 */
fun normalizeNewlines(text: String): String =
    text.replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), NL_PLACEHOLDER.toString())

/** 占位符 → 真实换行（提取纯文本时用）。 */
fun restoreNewlines(text: String): String = text.replace(NL_PLACEHOLDER, '\n')

/** 清理块级标签边界多余的换行占位符。 */
fun cleanBoundaryNewlines(text: String): String {
    val block = "quote|list|collapse|randomblock|lessernuke"
    return text
        .replace(Regex("""\u0007\s*(\[/?(?:$block)\])""", RegexOption.IGNORE_CASE), "$1")
        .replace(Regex("""(\[/?(?:$block)\])\s*\u0007""", RegexOption.IGNORE_CASE), "$1")
}

/**
 * 只对 BBCode 标签**外**的文本做 HTML 编码。
 *
 * 与旧实现不同：这里按「进标签后数 `[`/`]` 深度」扫描（对齐 web-vite
 * `escapeTextOutsideTags`），而不是整段正则跳过，标签内出现 `[` 也不会漏转义。
 */
fun escapeTextOutsideTags(text: String): String {
    val sb = StringBuilder(text.length)
    var i = 0
    var inTag = false
    var tagDepth = 0
    while (i < text.length) {
        val ch = text[i]
        if (!inTag && ch == '[') {
            val match = TAG_REGEX.find(text.substring(i))
            if (match != null && match.range.first == 0) {
                sb.append(ch)
                inTag = true
                tagDepth = 1
                i++
                continue
            }
        }
        if (inTag) {
            if (ch == '[') tagDepth++ else if (ch == ']') {
                tagDepth--
                if (tagDepth == 0) inTag = false
            }
            sb.append(ch)
        } else {
            sb.append(HTML_ESCAPE_MAP[ch] ?: ch)
        }
        i++
    }
    return sb.toString()
}

/** Markdown → BBCode（服务端 `opt & 65536`）。 */
fun markdownToBbscode(text: String): String {
    var result = text
    result = result.replace(Regex("""\*\*\*(.+?)\*\*\*"""), "[b][i]$1[/i][/b]")
    result = result.replace(Regex("""\*\*(.+?)\*\*"""), "[b]$1[/b]")
    result = result.replace(Regex("""\*(.+?)\*"""), "[i]$1[/i]")
    result = result.replace(Regex("""~~(.+?)~~"""), "[del]$1[/del]")
    val url = """[-a-zA-Z0-9@:%_+.~#?&/=]{2,256}\.[a-z]{2,4}\b(/[-a-zA-Z0-9@:%_+.~#?&/=]*)?"""
    result = result.replace(Regex("""!\[(?:.*?)]\($url\)"""), "[img]$1[/img]")
    result = result.replace(Regex("""\[([^\]]+)]\($url\)"""), "[url=$2]$1[/url]")
    return result
}

/** 通用预处理。顺序：换行 → 边界 → HTML 编码 → Markdown。 */
fun preprocess(
    text: String,
    preserveHtmlEntities: Boolean = false,
    markdownCompat: Boolean = false,
    cleanBoundaries: Boolean = true,
): String {
    var result = normalizeNewlines(text)
    if (cleanBoundaries) result = cleanBoundaryNewlines(result)
    if (!preserveHtmlEntities) result = escapeTextOutsideTags(result)
    if (markdownCompat) result = markdownToBbscode(result)
    return result
}

/** 预处理阶段整段移除的标签（comment / stripbr）。 */
fun preprocessRemoveTags(text: String): String {
    var result = text
    result = result.replace(Regex("""\[/?comment(?:\s[^\]]*)?]""", RegexOption.IGNORE_CASE), "")
    // [stripbr] 后面可能跟空格 / NUL / 占位符 / <br>，三种形态都要吞，
    // 否则版头里 `[style]…[/style][stripbr]<br/>` 会残留换行把绝对定位块挤开
    result = result.replace(
        Regex("""\[stripbr](?:[\s\u0000\u0007]|<br\s*/?>)*""", RegexOption.IGNORE_CASE),
        "",
    )
    return result
}

// ========== 主入口 ==========

fun parse(source: String, options: ParseOptions = ParseOptions()): ParseResult {
    val warnings = mutableListOf<String>()

    var text = preprocessSmiles(source)
    text = preprocessNukeLevels(text)
    text = preprocessRemoveTags(text)
    text = preprocess(
        text,
        preserveHtmlEntities = options.preserveHtmlEntities,
        markdownCompat = options.markdownCompat,
        cleanBoundaries = true,
    )

    val children = parseNodes(text, depth = 0, options = options, warnings = warnings)
    return ParseResult(
        children = children,
        source = source,
        preprocessed = text,
        warnings = warnings,
    )
}

private fun makeTextNode(content: String): TextNode = TextNode(content = htmlUnescape(content))

private fun parseNodes(
    text: String,
    depth: Int,
    options: ParseOptions,
    warnings: MutableList<String>,
): List<BbsNode> {
    val maxDepth = options.maxDepth
    if (depth > maxDepth) {
        warnings += "Maximum nesting depth $maxDepth exceeded"
        return listOf(makeTextNode(text))
    }

    val nodes = mutableListOf<BbsNode>()
    val buffer = StringBuilder()

    var i = 0
    while (i < text.length) {
        val ch = text[i]

        if (ch == NL_PLACEHOLDER) {
            if (buffer.isNotEmpty()) {
                nodes += makeTextNode(buffer.toString())
                buffer.clear()
            }
            nodes += NewlineNode()
            i++
            continue
        }

        if (ch != '[') {
            buffer.append(ch)
            i++
            continue
        }

        val match = TAG_REGEX.find(text.substring(i))
        if (match == null || match.range.first != 0) {
            buffer.append(ch)
            i++
            continue
        }

        val isClosing = match.groupValues[1] == "/"
        val rawTagName = match.groupValues[2]
        val rawParams = match.groupValues[3].takeIf { it.isNotEmpty() }
        val matchLen = match.value.length
        val canonicalName = TagRegistry.normalize(rawTagName)
        val cfg = TagRegistry.resolve(canonicalName)

        if (cfg == null) {
            buffer.append(ch)
            i++
            continue
        }

        // 未知标签被短别名吞掉：TAG_REGEX 允许标签名后直接跟参数（[img-1]、[tid123]），
        // 于是 `[spoiler]` 会先命中别名 `s`（表情）得到参数 `poiler`。官方参数一律以
        // `=` / `:` / 空格 / 数字 / `-` 起头，紧跟字母说明这是更长的未知标签。
        if (!isClosing && rawParams != null && rawParams.first().isLetter()) {
            buffer.append(ch)
            i++
            continue
        }

        // 表情只认官方形态 `[s:xxx]`（参数必须以 `:` 或 `=` 起头）；`[s]`、`[s123]` 按文本保留
        if (!isClosing && canonicalName == "smile" && rawParams != null &&
            rawParams.first() != ':' && rawParams.first() != '='
        ) {
            buffer.append(ch)
            i++
            continue
        }

        if (isClosing) {
            buffer.append(match.value)
            i += matchLen
            continue
        }

        val innerStart = i + matchLen
        val closePos = findCloseTag(text, innerStart, canonicalName, cfg)

        if (closePos == -1) {
            // `[fixsize …]` 官方从不写闭合，外框包到所在作用域结束
            if (canonicalName in SCOPE_TO_END_TAGS) {
                if (buffer.isNotEmpty()) {
                    nodes += makeTextNode(buffer.toString())
                    buffer.clear()
                }
                nodes += buildTagNode(
                    canonicalName, rawParams, text.substring(innerStart), cfg, depth, options, warnings,
                )
                return nodes
            }
            buffer.append(match.value)
            i += matchLen
            warnings += "Unclosed tag: [$rawTagName]"
            continue
        }

        if (buffer.isNotEmpty()) {
            nodes += makeTextNode(buffer.toString())
            buffer.clear()
        }

        val innerContent = text.substring(innerStart, closePos)
        // 自闭合标签（smile/*）没有闭标记：findCloseTag 返回 innerStart，
        // 若仍按闭标记长度跳过会吞掉后续真实内容（每个表情吞 8 字符）
        val closeTagEnd = if (cfg.selfClosing) innerStart else closePos + "[/$rawTagName]".length

        nodes += buildTagNode(canonicalName, rawParams, innerContent, cfg, depth, options, warnings)
        i = closeTagEnd
    }

    if (buffer.isNotEmpty()) nodes += makeTextNode(buffer.toString())
    return nodes
}

/** 栈式查找闭标签；找不到返回 -1。 */
private fun findCloseTag(
    text: String,
    searchFrom: Int,
    canonicalName: String,
    cfg: TagConfig,
): Int {
    if (cfg.selfClosing) return searchFrom

    val names = (listOf(canonicalName) + cfg.aliases).joinToString("|") { Regex.escape(it) }
    val openPat = Regex("""\[(?:$names)[^\]]{0,200}?]""", RegexOption.IGNORE_CASE)
    val closePat = Regex("""\[/(?:$names)]""", RegexOption.IGNORE_CASE)

    var depth = 1
    var pos = searchFrom
    while (pos <= text.length) {
        val window = text.substring(pos)
        val openMatch = openPat.find(window)
        val closeMatch = closePat.find(window)
        if (openMatch == null && closeMatch == null) return -1

        if (openMatch != null && (closeMatch == null || openMatch.range.first < closeMatch.range.first)) {
            depth++
            pos += openMatch.range.first + openMatch.value.length
        } else if (closeMatch != null) {
            depth--
            if (depth == 0) return pos + closeMatch.range.first
            pos += closeMatch.range.first + closeMatch.value.length
        } else {
            return -1
        }
    }
    return -1
}

private fun buildTagNode(
    canonicalName: String,
    rawParams: String?,
    innerContent: String,
    cfg: TagConfig,
    parentDepth: Int,
    options: ParseOptions,
    warnings: MutableList<String>,
): TagNode {
    val params = if (cfg.paramMode == "space") {
        parseSpaceParams(rawParams)
    } else {
        parseTagParams(canonicalName, rawParams)
    }
    val children = if (cfg.rawContent) {
        listOf(makeTextNode(innerContent))
    } else {
        parseNodes(innerContent, parentDepth + 1, options, warnings)
    }
    return TagNode(
        name = canonicalName,
        rawParams = rawParams,
        params = params,
        children = children,
    )
}

// ========== 参数解析（按标签名分派） ==========

private val TD_WIDTH_RE = Regex("""^width=?(auto|\d{0,2})""", RegexOption.IGNORE_CASE)
private val TD_COLSPAN_RE = Regex("""^colspan=?(\d{0,2})""", RegexOption.IGNORE_CASE)
private val TD_ROWSPAN_RE = Regex("""^rowspan=?(\d{0,2})""", RegexOption.IGNORE_CASE)
private val TD_TOP_RE = Regex("""^top(\s|$)""", RegexOption.IGNORE_CASE)

/** 内部链接标签：等号可选，值为数字（`tid=123` 与 `tid123` 等价）。 */
private val INTERNAL_LINK_TAGS = setOf("tid", "pid", "fid", "stid", "uid")

/**
 * 标签参数解析（对齐 web-vite `parseTagParams`）：
 * img / 内部链接 / list 直接取 `value`；table/tr/td 有专用逻辑；其余走通用 key=value。
 */
fun parseTagParams(tagName: String, raw: String?): Map<String, String> {
    if (raw == null) return emptyMap()
    var s = raw.trim()
    if (s.startsWith("=")) s = s.substring(1)
    if (s.isEmpty()) return emptyMap()

    val result = mutableMapOf<String, String>()

    if (tagName == "img" || tagName == "list" || tagName in INTERNAL_LINK_TAGS) {
        result["value"] = s
        return result
    }

    if (tagName == "table") {
        val m = TD_WIDTH_RE.find(s)
        if (m != null) {
            result["width"] = m.groupValues[1]
        } else {
            result["value"] = s
        }
        return result
    }

    if (tagName == "tr") {
        if (Regex("""\bth\b""", RegexOption.IGNORE_CASE).containsMatchIn(s)) {
            result["th"] = "true"
        } else {
            result["value"] = s
        }
        return result
    }

    if (tagName == "td") {
        if (Regex("""^\d+(\.\d+)?$""").matches(s)) {
            result["width"] = s
            return result
        }
        var rest = s
        TD_WIDTH_RE.find(rest)?.let {
            result["width"] = it.groupValues[1]
            rest = rest.substring(it.value.length).trim()
        }
        TD_COLSPAN_RE.find(rest)?.let {
            result["colspan"] = it.groupValues[1]
            rest = rest.substring(it.value.length).trim()
        }
        TD_ROWSPAN_RE.find(rest)?.let {
            result["rowspan"] = it.groupValues[1]
            rest = rest.substring(it.value.length).trim()
        }
        if (TD_TOP_RE.find(rest) != null) {
            result["verticalAlign"] = "top"
            rest = rest.replace(Regex("""^top(\s|$)""", RegexOption.IGNORE_CASE), "").trim()
        }
        if (rest.isNotEmpty()) {
            if (rest.contains('=')) {
                val eq = rest.indexOf('=')
                val key = rest.substring(0, eq).trim()
                val value = rest.substring(eq + 1).trim()
                if (key.isNotEmpty()) result[key] = value
            } else {
                result["value"] = rest
            }
        }
        return result
    }

    // 通用 key=value 模式（color/size/font/url/iframe/album/flash/code/collapse/align 等）
    val hasKeyValue = Regex("""(?:[\s,])[a-zA-Z][a-zA-Z0-9]*=""").find(" $s") != null
    if (hasKeyValue) {
        val parts = mutableListOf<String>()
        s.split(Regex("""\s+""")).forEach { seg ->
            when {
                seg.contains('=') -> seg.split(Regex(""",(?=[a-zA-Z]+=)""")).forEach { parts += it }
                seg.contains(',') -> seg.split(",").filter { it.isNotEmpty() }.forEach { parts += it }
                else -> parts += seg
            }
        }
        for (part in parts) {
            if (part.isEmpty()) continue
            val eq = part.indexOf('=')
            if (eq >= 0) {
                val key = part.substring(0, eq).trim()
                val value = part.substring(eq + 1).trim()
                if (key.isNotEmpty()) result[key] = value
            } else {
                result[part] = "true"
            }
        }
        return result
    }

    result["value"] = s
    return result
}

private val SPACE_PARAM_KEYS = setOf(
    // fixsize
    "width", "height", "background",
    // style
    "rotate", "scale", "margin", "padding",
    "clear", "float",
    "top", "right", "bottom", "left",
    "align",
    "border-radius", "line-height", "line",
    "font",
    "innerHTML",
    "src",
    "extendtop",
    "color",
    "background-repeat",
    "filter-drop-shadow",
    "dybg",
    "parentfitwidth",
    "aligntobottom",
    "randprop",
)

/**
 * 空格交替模式（fixsize / style）：
 * `[fixsize height 19.3 width 60 153]` → `{height:19.3, width:60, width_1:153}`
 */
fun parseSpaceParams(raw: String?): Map<String, String> {
    if (raw == null) return emptyMap()
    var s = raw.trim()
    if (s.startsWith("=")) s = s.substring(1)
    if (s.isEmpty()) return emptyMap()

    val result = mutableMapOf<String, String>()
    val tokens = s.split(Regex("""[\s,]+""")).filter { it.isNotEmpty() }

    var currentKey: String? = null
    var valueCount = 0
    for (token in tokens) {
        val lower = token.lowercase()
        if (lower in SPACE_PARAM_KEYS) {
            currentKey = lower
            valueCount = 0
            continue
        }
        val key = currentKey
        if (key == null) {
            result["value"] = token
        } else {
            result[if (valueCount == 0) key else "${key}_$valueCount"] = token
            valueCount++
        }
    }
    return result
}

// ========== 便捷函数 ==========

/** 只取纯文本（去掉所有 BBCode 标签，换行还原为 `\n`）。 */
fun extractText(source: String): String = nodesToString(parse(source).children)

fun nodesToString(nodes: List<BbsNode>): String = buildString {
    for (n in nodes) {
        when (n) {
            is TextNode -> append(n.content)
            is NewlineNode -> append('\n')
            is TagNode -> append(nodesToString(n.children))
        }
    }
}

// ========== JSON 输出（调试用，手写序列化，无需 Jackson） ==========

object BbsCodeJson {
    fun toJson(result: ParseResult): String = nodesToJson(result.children)

    fun nodesToJson(nodes: List<BbsNode>): String =
        buildString { appendNodes(this, nodes) }

    private fun appendNodes(sb: StringBuilder, nodes: List<BbsNode>) {
        sb.append('[')
        nodes.forEachIndexed { index, node ->
            if (index > 0) sb.append(',')
            when (node) {
                is TextNode -> {
                    sb.append("""{"type":"text","content":""")
                    appendString(sb, node.content)
                    sb.append('}')
                }
                is NewlineNode -> sb.append("""{"type":"newline"}""")
                is TagNode -> {
                    sb.append("""{"type":"tag","name":""")
                    appendString(sb, node.name)
                    sb.append(""","rawParams":""")
                    if (node.rawParams == null) sb.append("null") else appendString(sb, node.rawParams)
                    sb.append(""","params":{""")
                    var first = true
                    for ((k, v) in node.params) {
                        if (!first) sb.append(',')
                        first = false
                        appendString(sb, k)
                        sb.append(':')
                        appendString(sb, v)
                    }
                    sb.append(""","children":""")
                    appendNodes(sb, node.children)
                    sb.append('}')
                }
            }
        }
        sb.append(']')
    }

    private fun appendString(sb: StringBuilder, value: String) {
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else ->
                    if (ch < ' ') sb.append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                    else sb.append(ch)
            }
        }
        sb.append('"')
    }
}
