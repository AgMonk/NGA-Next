package com.nga.webapi.model

import java.nio.charset.Charset

/**
 * NGA 登录态三元组（`ngaPassportUid` / `ngaPassportUrlencodedUname` / `ngaPassportCid`）。
 *
 * 三个值都来自 WebView 登录后的 Cookie 串；**只落这三个**，其它 Cookie（尤其是
 * `ngaPassportSession` 之类）既不需要也不应该保存。
 *
 * 坑：`ngaPassportUrlencodedUname` 是 **GB18030 百分号编码**（不是 UTF-8），
 * 用 `URLDecoder.decode(s, "UTF-8")` 解中文名会乱码；拼 Cookie 头时必须按 GB18030 编。
 */
data class NgaCookie(
    val uid: Long,
    /** 原始百分号编码串，原样回送服务端，不解码。 */
    val unameEncoded: String,
    val cid: String,
) {
    /** 展示用的用户名（GB18030 解码）；主要用于调试与「曾用名」对照，不参与请求。 */
    val unameHint: String
        get() = runCatching { percentDecode(unameEncoded, NgaCookieCodec.GB18030) }.getOrElse { unameEncoded }

    /**
     * 拼 `Cookie` 头。`unameEncoded` 为空（粘贴导入缺 uname、尚未补齐时的临时三元组）时
     * 只带 uid + cid 两段，不输出空的 `ngaPassportUrlencodedUname=`。
     */
    fun toHeader(): String = buildString {
        append("ngaPassportUid=$uid; ")
        if (unameEncoded.isNotEmpty()) append("ngaPassportUrlencodedUname=$unameEncoded; ")
        append("ngaPassportCid=$cid")
    }
}

object NgaCookieCodec {
    val GB18030: Charset = Charset.forName("GB18030")

    private val KEYS = listOf("ngaPassportUid", "ngaPassportUrlencodedUname", "ngaPassportCid")

    /**
     * 从 WebView 的 Cookie 串（或 `CookieManager.getCookie` 的结果）里抽三元组。
     * 缺必填项返回 null —— 半套 Cookie 会让 ucp 把用户名匿名化，不如直接判未登录。
     *
     * @param requireUname 是否要求 `ngaPassportUrlencodedUname`。默认 true（WebView 登录必须完整）。
     *   手工粘贴导入传 false：只需要 uid + cid，用户名由调用方拿这两段 Cookie 查用户信息补齐；
     *   此时返回值里的 `unameEncoded` 可能为空串。
     */
    fun parse(cookieHeader: String?, requireUname: Boolean = true): NgaCookie? {
        if (cookieHeader.isNullOrBlank()) return null
        val map = HashMap<String, String>()
        cookieHeader.split(';').forEach { part ->
            val idx = part.indexOf('=')
            if (idx <= 0) return@forEach
            val key = part.substring(0, idx).trim()
            if (key in KEYS) map[key] = part.substring(idx + 1).trim()
        }
        val uid = map["ngaPassportUid"]?.toLongOrNull() ?: return null
        if (uid <= 0) return null
        val uname = map["ngaPassportUrlencodedUname"].orEmpty()
        val cid = map["ngaPassportCid"] ?: return null
        if (uname.isEmpty() && requireUname) return null
        if (cid.isEmpty()) return null
        return NgaCookie(uid = uid, unameEncoded = uname, cid = cid)
    }

    /**
     * 手工录入用户名时用：把明文用户名编成服务端要的 GB18030 百分号编码。
     * 只编码非 ASCII（NGA 的名是数字/字母时保持原样即可）。
     */
    fun encodeUname(plain: String): String = percentEncode(plain, GB18030)
}

/** 百分号编码（GB18030 字节流），只保留 RFC 3986 unreserved 字符。 */
internal fun percentEncode(text: String, charset: Charset): String {
    val sb = StringBuilder()
    text.toByteArray(charset).forEach { b ->
        val c = b.toInt() and 0xFF
        val ch = c.toChar()
        if (ch.isLetterOrDigit() && c < 0x80 || ch in "-._~") sb.append(ch)
        else sb.append('%').append("%02X".format(c))
    }
    return sb.toString()
}

internal fun percentDecode(text: String, charset: Charset): String {
    val out = java.io.ByteArrayOutputStream()
    var i = 0
    while (i < text.length) {
        val c = text[i]
        if (c == '%' && i + 2 < text.length) {
            val hex = text.substring(i + 1, i + 3).toIntOrNull(16)
            if (hex != null) {
                out.write(hex)
                i += 3
                continue
            }
        }
        if (c == '+') {
            out.write(' '.code)
        } else {
            out.write(c.toString().toByteArray(charset))
        }
        i++
    }
    return String(out.toByteArray(), charset)
}

/** 供 UI 显示「UID 12345」占位用：拿不到用户名时不要显示裸空。 */
fun NgaCookie.displayName(): String = unameHint.ifBlank { "UID $uid" }
