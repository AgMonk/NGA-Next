package com.nga.next.ui.forum

import androidx.compose.ui.graphics.Color

/**
 * 主题标题的自定义样式（`topic_misc` 的 `_BIT1` 位）。
 *
 * 契约来源：官方 `common.js:3773-3812`（topicMiscVar）+ `common.js:7487-7498`（标题渲染位），
 * 与 web-vite `utils/topicMisc.ts` 的 `unpackTopicMisc` / `titleStyleFromBit1` 同一套口径：
 *
 * - 编码：标准 base64（`A-Za-z0-9+/`）→ 字节流，每 5 字节一组：`id(1) + 大端 uint32`，
 *   `id=1` 的那组就是 `bit1`；非法形态（`~` / `~1` 结尾）视为无样式。
 * - 位：1=红 2=蓝 4=绿 8=橙 16=银 32=粗体 64=斜体 128=下划线；
 *   颜色互斥按 red > blue > green > orange > silver 优先，B/I/U 任一存在即加粗。
 *
 * 2026-12-15 用户口径：「主题列表标题的样式效果未实现」——原标题只看了 `fontBits and 32`，
 * 红/蓝/绿/橙/银与斜体/下划线带来的加粗全部丢了。
 */
object TopicTitleStyle {

    /** 标题样式结果；`color == null` 表示沿用主题默认文字色。 */
    data class Style(val color: Color?, val bold: Boolean) {
        val hasStyle: Boolean get() = color != null || bold
    }

    private const val B64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    private const val FONT_RED = 1
    private const val FONT_BLUE = 2
    private const val FONT_GREEN = 4
    private const val FONT_ORANGE = 8
    private const val FONT_SILVER = 16
    private const val FONT_B = 32
    private const val FONT_I = 64
    private const val FONT_U = 128

    /** 与 web-vite 的 `.red/.blue/.green/.orange/.silver` 观感对齐（深色主题下也足够可读）。 */
    private val RED = Color(0xFFD03A3A)
    private val BLUE = Color(0xFF2F6FE0)
    private val GREEN = Color(0xFF2E9B52)
    private val ORANGE = Color(0xFFE08A00)
    private val SILVER = Color(0xFF8A93A6)

    /** `topic_misc` → 标题样式；空串/非法 base64/带 `~` 结尾标记一律返回无样式。 */
    fun of(topicMisc: String?): Style = styleOfBit1(bit1Of(topicMisc))

    /** 直接按位算样式（单测入口）。 */
    fun styleOfBit1(bit1: Int): Style {
        if (bit1 == 0) return Style(null, false)
        val color = when {
            bit1 and FONT_RED != 0 -> RED
            bit1 and FONT_BLUE != 0 -> BLUE
            bit1 and FONT_GREEN != 0 -> GREEN
            bit1 and FONT_ORANGE != 0 -> ORANGE
            bit1 and FONT_SILVER != 0 -> SILVER
            else -> null
        }
        val bold = bit1 and (FONT_B or FONT_I or FONT_U) != 0
        return Style(color, bold)
    }

    /** 解出 `_BIT1`；解不出返回 0。 */
    fun bit1Of(topicMisc: String?): Int {
        val raw = topicMisc?.trim().orEmpty()
        if (raw.isEmpty() || raw.endsWith("~") || raw.endsWith("~1")) return 0
        val bytes = decodeBase64(raw)
        var i = 0
        while (i + 5 <= bytes.size) {
            if (bytes[i].toInt() == 1) {
                return be32(bytes, i + 1)
            }
            i += 5
        }
        return 0
    }

    private fun be32(bytes: ByteArray, at: Int): Int =
        ((bytes[at].toInt() and 0xFF) shl 24) or
            ((bytes[at + 1].toInt() and 0xFF) shl 16) or
            ((bytes[at + 2].toInt() and 0xFF) shl 8) or
            (bytes[at + 3].toInt() and 0xFF)

    /** 标准 base64 解码（与官方 `b642bin` 同语义：忽略非表内字符）。 */
    private fun decodeBase64(s: String): ByteArray {
        val out = ArrayList<Byte>(s.length * 3 / 4)
        var buf = 0
        var bits = 0
        for (ch in s) {
            val v = B64.indexOf(ch)
            if (v < 0) continue
            buf = (buf shl 6) + v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.add(((buf ushr bits) and 0xFF).toByte())
            }
        }
        return out.toByteArray()
    }
}