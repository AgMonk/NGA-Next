package com.nga.next.data

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/**
 * 登录用户名（`ngaPassportUrlencodedUname`）的自适应百分号解码。
 *
 * 为什么不能固定一种编码：
 * NGA 不同入口下发的同一个用户名，百分号编码既可能是 GB18030（GBK 系，
 * 如 `%D6%D0%CE%C4` → 中文），也可能是 UTF-8（如 `%E4%B8%AD%E6%96%87` → 中文），
 * 甚至会出现不规范的 `%u4E2D%u6587` 形式。旧 App 走的是
 * `URLDecoder.decode(cookie, NgaCookie.CHARSET)`（整串 Cookie 按 GBK 系解码），
 * 而 nga-kot `UserCenterArgument` 对 `__inchst=UTF8` 的入口显式按 utf-8 解码、
 * 其余按 gbk 解码——实测两种编码在真实 Cookie 里都出现过。固定用 GB18030 去解
 * UTF-8 字节流，就会得到「涓枃」这类典型乱码；反过来固定 UTF-8 也会漏掉 GBK 名。
 *
 * 解码顺序（[decode]）：
 * 1. 空白 / null 直接返回空串；
 * 2. 先吃掉非标准 `%uXXXX`（UTF-16 码元，大小写 hex 都认）；
 * 3. 再把 `%XX` 与明文 ASCII 汇成字节流，**先按严格 UTF-8 解**（REPORT，解出
 *    替换字符 `U+FFFD` 也算失败），解不通再退回 GB18030；
 * 4. 串里没有任何 `%` 时原样返回（明文 / ASCII 都不动，保证重复解码幂等）；
 * 5. 不把 `+` 转成空格（NGA 用 `%20` 表示空格，用户名里真的可能出现 `+`）；
 * 6. 任何解析异常都兜住，返回原串，绝不抛给调用方。
 *
 * 注意：本解码器不碰网络层与 Cookie 头拼装，只负责展示名与落库名的解码。
 */
object UnameDecoder {

    private val GB18030: Charset = Charset.forName("GB18030")

    private const val REPLACEMENT_CHAR: Char = '\uFFFD'

    /**
     * 解码原始百分号编码串；null / 空白返回空串，解码失败原样返回入参。
     */
    fun decode(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return runCatching { decodeInternal(raw) }.getOrElse { raw }
    }

    private fun decodeInternal(raw: String): String {
        if ('%' !in raw) return raw

        val sb = StringBuilder()
        val buf = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < raw.length) {
            val c = raw[i]

            // 非标准 %uXXXX：UTF-16 码元，直接落到结果串，不进字节流。
            if (c == '%' && i + 5 < raw.length && raw[i + 1].equals('u', ignoreCase = true)) {
                val hex = raw.substring(i + 2, i + 6)
                val code = hex.toIntOrNull(16)
                if (code != null) {
                    flushBuffer(buf, sb)
                    sb.append(code.toChar())
                    i += 6
                    continue
                }
            }

            // 标准 %XX：解成单字节进缓冲。
            if (c == '%' && i + 2 < raw.length) {
                val hex = raw.substring(i + 1, i + 3)
                val byte = hex.toIntOrNull(16)
                if (byte != null) {
                    buf.write(byte)
                    i += 3
                    continue
                }
            }

            if (c.code < 0x80) {
                // 明文 ASCII：按字节进缓冲。
                buf.write(c.code)
            } else {
                // 裸非 ASCII：已经是明文，直接保留，不按单字节写出，避免把中文截断成乱码。
                flushBuffer(buf, sb)
                sb.append(c)
            }
            i++
        }
        flushBuffer(buf, sb)
        return sb.toString()
    }

    /** 字节缓冲先严格 UTF-8 解，失败退回 GB18030；空缓冲什么都不做。 */
    private fun flushBuffer(buf: java.io.ByteArrayOutputStream, sb: StringBuilder) {
        if (buf.size() == 0) return
        val bytes = buf.toByteArray()
        val decoded = utf8Decode(bytes) ?: String(bytes, GB18030)
        sb.append(decoded)
        buf.reset()
    }

    /** 严格 UTF-8 解码：malformed / unmappable 直接 REPORT；出现替换字符也判失败。 */
    private fun utf8Decode(bytes: ByteArray): String? {
        val decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return runCatching { decoder.decode(ByteBuffer.wrap(bytes)).toString() }
            .getOrNull()
            ?.takeIf { REPLACEMENT_CHAR !in it }
    }
}
