package com.nga.next.ui.bbcode

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/**
 * 楼内 BBCode 的**临时**轻量渲染器。
 *
 * 定位：先让正文页能看到「像样」的内容（换行、引用、加粗、颜色、链接、图片占位），
 * 正式的 47 标签全集与双引擎（原生 / WebView）仍在计划 §14 任务 5–7，
 * 这个类到时候整体被 `NGA-BBSCODE-TO-JSON/kotlin` 的产物替换，**不要在这里堆语义**。
 *
 * 已知取舍：
 * - `[img]` 只出「[图片]」占位（图片管线是任务 8，含 Referer/UA 与 404 换节点）；
 * - `[s:x]` 表情只出「[表情]」占位（表情分类映射见 web-vite 的 `emotion` 资源）；
 * - `[collapse]` 直接展开（展开态是 UI 层的事，不在这里做交互）。
 */
object BbCodeLite {

    private val TOKEN = Regex("""<br\s*/?>|\[/?(?:b|i|u|d|del|s|color|size|url|img|quote|code|list|\*|collapse|cancel|pid|uid|tid|album|flash|audio|video|table|tr|td|h|align|font|quote2)(?:=[^\[\]]*)?]""", RegexOption.IGNORE_CASE)

    /** `[s:a2:干杯]` / `[s:1:2:xxx.png]` 表情，占位到表情资源接上为止。 */
    private val EMOTE = Regex("""\[s:[^\[\]:]+(?::[^\[\]:]+)?:[^\[\]]*]""", RegexOption.IGNORE_CASE)

    private val NUMERIC_ENTITY = Regex("""&#(\d{1,5});""")

    /** 整段 `[img]…[/img]` 先摘掉，否则图片路径会当正文露出来（实测主楼就是 `[img]./mon_…[/img]`）。 */
    private val IMG_BLOCK = Regex("""\[img][^\[\]]*\[/img]""", RegexOption.IGNORE_CASE)

    fun render(raw: String, baseSize: TextUnit = 15.sp): AnnotatedString = buildAnnotatedString {
        val cleaned = EMOTE.replace(IMG_BLOCK.replace(unescapeHtml(raw)) { "[图片]" }) { "[表情]" }
        var bold = false
        var italic = false
        var underline = false
        var strike = false
        var code = false
        var quote = 0
        val colors = ArrayDeque<Color>()
        val sizes = ArrayDeque<Float>()

        fun pushStyle() {
            val style = SpanStyle(
                fontWeight = if (bold) FontWeight.Bold else null,
                fontStyle = if (italic) FontStyle.Italic else null,
                textDecoration = when {
                    underline && strike -> TextDecoration.combine(
                        listOf(TextDecoration.Underline, TextDecoration.LineThrough),
                    )
                    underline -> TextDecoration.Underline
                    strike -> TextDecoration.LineThrough
                    else -> null
                },
                color = colors.lastOrNull() ?: if (quote > 0) Color(0xFF9E9E9E) else Color.Unspecified,
                fontSize = sizes.lastOrNull()?.let { (baseSize.value * it).sp } ?: TextUnit.Unspecified,
            )
            pushStyle(style)
        }

        var cursor = 0
        fun emit(text: String) {
            if (text.isEmpty()) return
            pushStyle()
            append(text)
            pop()
        }

        for (m in TOKEN.findAll(cleaned)) {
            if (m.range.first > cursor) emit(cleaned.substring(cursor, m.range.first))
            cursor = m.range.last + 1

            val token = m.value
            if (token.startsWith("<br")) {
                emit("\n")
                continue
            }
            val closing = token.startsWith("[/")
            val name = token.drop(if (closing) 2 else 1).substringBefore(']').substringBefore('=').lowercase()
            val arg = if (token.contains('=')) token.substringAfter('=').dropLast(1) else ""

            when (name) {
                "b" -> bold = !closing
                "i" -> italic = !closing
                "u" -> underline = !closing
                "d", "del", "s", "cancel" -> strike = !closing
                "color", "font" -> if (closing) colors.removeLastOrNull() else colors.addLast(parseColor(arg))
                "size" -> if (closing) sizes.removeLastOrNull() else sizes.addLast(parseSize(arg))
                "url" -> if (!closing && arg.isNotBlank()) { /* 链接正文按正文样式，链接地址暂不落地 */ }
                "img", "album", "flash", "audio", "video" -> if (!closing) emit("[图片]")
                "collapse" -> if (!closing) emit("\n▶ " + arg.ifBlank { "折叠内容" } + "\n")
                "quote", "quote2" -> {
                    if (closing) quote = (quote - 1).coerceAtLeast(0) else quote++
                    emit(if (closing) "\n" else "\n┃ ")
                }
                "code" -> code = !closing
                "list" -> emit("\n")
                "*" -> emit("\n· ")
                "pid", "uid", "tid" -> emit(if (closing) "" else "#")
                "table", "tr" -> emit("\n")
                "td", "h", "align" -> Unit
            }
        }
        if (cursor < cleaned.length) emit(cleaned.substring(cursor))

        // code 段没做等宽：只在末尾提示一段内容的边界，避免误以为渲染缺失
        if (code) Unit
    }

    /**
     * 正文里会夹 HTML 实体，而且是**多层**的：实测楼内既有 `&amp;#160;`（服务端把 `&#160;`
     * 又转义了一次），也有转义更深的 `&amp;amp;#10;`（真机 2026-12-15 在 12.2 讨论楼见到
     * 界面上直接印出 `&#10;`）。固定解两轮不够，这里解到「不再变化」为止，上限 4 轮兜住死循环。
     *
     * 2026-12-15 起对外可见：**纯文本场景（列表标题、关注动态文案）也复用本函数**。
     * 它只处理 HTML 实体（`&amp;` / `&#10;` / `&nbsp;` 等），不碰 BBCode 标签，
     * 所以标题用它解一遍不会把 `[b]` 之类的标签解出来。
     */
    fun unescapeHtml(raw: String): String {
        var text = raw
        repeat(4) {
            val before = text
            text = text
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&apos;", "'")
                .replace("&nbsp;", " ")
            text = NUMERIC_ENTITY.replace(text) { m ->
                m.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: m.value
            }
            if (text == before) return text
        }
        return text
    }

    /** `[color=red]` / `[color=#ff0000]` / `[color=rgb(1,2,3)]`，不认识的落回默认色。 */
    private fun parseColor(arg: String): Color {
        val v = arg.trim().lowercase()
        return when (v) {
            "red" -> Color(0xFFE53935)
            "blue" -> Color(0xFF1E88E5)
            "green" -> Color(0xFF43A047)
            "orange" -> Color(0xFFFB8C00)
            "purple" -> Color(0xFF8E24AA)
            "silver", "gray", "grey" -> Color(0xFF9E9E9E)
            "black" -> Color(0xFF000000)
            "white" -> Color(0xFFFFFFFF)
            "darkred" -> Color(0xFFB71C1C)
            else -> {
                val hex = v.removePrefix("#")
                val parsed = hex.toLongOrNull(16)
                if (parsed != null && (hex.length == 6 || hex.length == 8)) {
                    Color(if (hex.length == 6) (0xFF000000L or parsed) else parsed)
                } else {
                    Color.Unspecified
                }
            }
        }
    }

    /** `[size=120%]` / `[size=5]`：百分比按比例，纯数字按 NGA 的档位粗略映射。 */
    private fun parseSize(arg: String): Float = when {
        arg.endsWith("%") -> (arg.dropLast(1).toFloatOrNull() ?: 100f) / 100f
        else -> when (arg.trim().toIntOrNull()) {
            0 -> 0.75f
            1 -> 0.9f
            2 -> 1f
            3 -> 1.15f
            4 -> 1.3f
            else -> 1.0f
        }
    }
}

