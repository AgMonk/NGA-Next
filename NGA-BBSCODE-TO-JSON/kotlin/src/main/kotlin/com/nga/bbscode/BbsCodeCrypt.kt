/*
 * `[crypt]…[/crypt]` 密文解密（移植官方 `NGA-OFFICIAL-JS/data/bbscode.js`）。
 *
 * 官方口径（bbscode.js:666-674、4424-4500）：
 *   1. 正文里的 `[crypt]XXX[/crypt]` 中 XXX 是**客户端密文**，不是明文；
 *   2. 用户在弹框输入密码 → `ubbcode.decrypt(pass, cache[id])`；
 *   3. 解密 = `rc4(pass, e(XXX))`：
 *      - `e()` 先把 `c()` 阶段用 4 个符号替换掉的 `%uXXXX` 还原成 JS 转义串
 *        （`~!#|^()=]`;,:{}` 这 16 个符号 ↔ 0-f，见 `cT/eT`），
 *      - 再 `unescape()`：`%uXXXX` → 码元、`%XX` → Latin-1 字符；
 *      - 最后 RC4 对称解密（密钥就是密码本身，KSA + PRGA 标准实现）。
 *
 * 所以密码校验、内容还原全部在客户端完成，服务端不参与——这一点与「加密内容一律
 * 无法解密」的早期结论不同，实测依据见 `NGA-BBSCODE-TO-JSON/docs/tag-reference.md`
 * 的 crypt 小节与官方 JS 行号。
 *
 * 纯 Kotlin、无 Android 依赖。
 */

package com.nga.bbscode

object BbsCodeCrypt {

    /** `e()` 的逆表：符号 → 十六进制位（官方 `crypt.eT`）。 */
    private val SYMBOL_TO_HEX: Map<Char, Int> = mapOf(
        '~' to 0x0, '!' to 0x1, '#' to 0x2, '|' to 0x3,
        '^' to 0x4, '(' to 0x5, ')' to 0x6, '=' to 0x7,
        '`' to 0x8, ']' to 0x9, ';' to 0xa, ',' to 0xb,
        '?' to 0xc, ':' to 0xd, '{' to 0xe, '}' to 0xf,
    )

    /**
     * 解密一段 `[crypt]` 密文。
     *
     * @return 明文 BBCode；密码错 / 密文不是合法密文时返回 null（调用方给「密码错误」，
     *         不去猜「解出来是乱码」）。
     */
    fun decrypt(password: String, cipherText: String): String? {
        if (password.isEmpty()) return null
        val decoded = decode(cipherText) ?: return null
        val plain = rc4(password, decoded)
        // 明文一定是可打印文本：解错密码会得到一堆控制字符，据此报「密码错误」
        return if (plain.all { it == '\n' || it == '\r' || it == '\t' || it.code >= 0x20 }) plain else null
    }

    /** `e()` + `unescape()`：符号四元组 / `%uXXXX` / `%XX` → 原始码元。 */
    fun decode(cipherText: String): String? {
        val out = StringBuilder(cipherText.length)
        var i = 0
        while (i < cipherText.length) {
            val ch = cipherText[i]
            // 四符号一组 = 一个 %uXXXX
            if (ch in SYMBOL_TO_HEX && i + 3 < cipherText.length) {
                val a = SYMBOL_TO_HEX[ch]
                val b = SYMBOL_TO_HEX[cipherText[i + 1]]
                val c = SYMBOL_TO_HEX[cipherText[i + 2]]
                val d = SYMBOL_TO_HEX[cipherText[i + 3]]
                if (a != null && b != null && c != null && d != null) {
                    out.append(((a shl 12) or (b shl 8) or (c shl 4) or d).toChar())
                    i += 4
                    continue
                }
            }
            // 兼容还没换符号的旧密文：%uXXXX
            if (ch == '%' && i + 5 < cipherText.length && cipherText[i + 1] == 'u') {
                val code = cipherText.substring(i + 2, i + 6).toIntOrNull(16)
                if (code != null) {
                    out.append(code.toChar())
                    i += 6
                    continue
                }
            }
            // %XX：Latin-1 字节
            if (ch == '%' && i + 2 < cipherText.length) {
                val code = cipherText.substring(i + 1, i + 3).toIntOrNull(16)
                if (code != null) {
                    out.append(code.toChar())
                    i += 3
                    continue
                }
            }
            out.append(ch)
            i++
        }
        return out.toString()
    }

    /** 标准 RC4：密钥 = 密码码元，按官方 `crypt.rc4` 逐行对齐。 */
    fun rc4(key: String, input: String): String {
        if (key.isEmpty()) return input
        val s = IntArray(256) { it }
        var j = 0
        for (i in 0 until 256) {
            j = (j + s[i] + key[i % key.length].code) and 0xFF
            val t = s[i]; s[i] = s[j]; s[j] = t
        }
        val out = StringBuilder(input.length)
        var i2 = 0
        var j2 = 0
        for (k in input.indices) {
            i2 = (i2 + 1) and 0xFF
            j2 = (j2 + s[i2]) and 0xFF
            val t = s[i2]; s[i2] = s[j2]; s[j2] = t
            out.append((input[k].code xor s[(s[i2] + s[j2]) and 0xFF]).toChar())
        }
        return out.toString()
    }
}
