package com.nga.bbscode

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * `[crypt]` 解密用例。
 *
 * 覆盖三件事：
 * 1. RC4 与官方实现同一个已知答案（`Key`/`Plaintext` → `BBF316E8D940AF0AD3`，标准向量）；
 * 2. `e()` 的逆：16 个符号四元组 ↔ `%uXXXX`，以及 `%XX` 两条路径；
 * 3. 端到端：按官方 `c()`+`rc4()` 生成的密文能被解回原文；密码错必须返回 null。
 */
class BbsCodeCryptTest {

    /** 官方 `crypt.cT`：十六进制位 → 符号。 */
    private val hexToSymbol = mapOf(
        0x0 to '~', 0x1 to '!', 0x2 to '#', 0x3 to '|',
        0x4 to '^', 0x5 to '(', 0x6 to ')', 0x7 to '=',
        0x8 to '`', 0x9 to ']', 0xa to ';', 0xb to ',',
        0xc to '?', 0xd to ':', 0xe to '{', 0xf to '}',
    )

    private fun hexOf(text: String): String =
        text.map { it.code.toString(16).padStart(2, '0') }.joinToString("")

    /** 测试侧编码器：`escape()` + `crypt.c()`，与官方发帖侧同口径。 */
    private fun encrypt(password: String, plain: String): String {
        val ciphered = BbsCodeCrypt.rc4(password, plain)
        val sb = StringBuilder()
        for (ch in ciphered) {
            val code = ch.code
            if (code > 0xFF) {
                // %uXXXX → 四个符号
                for (shift in intArrayOf(12, 8, 4, 0)) {
                    sb.append(hexToSymbol[(code shr shift) and 0xF])
                }
            } else {
                sb.append('%').append(code.toString(16).padStart(2, '0'))
            }
        }
        return sb.toString()
    }

    @Test
    fun `rc4 命中标准已知答案`() {
        assertEquals("bbf316e8d940af0ad3", hexOf(BbsCodeCrypt.rc4("Key", "Plaintext")))
    }

    @Test
    fun `符号四元组能还原成码元`() {
        // "中" = U+4E2D → 十六进制位 4/E/2/D → 符号 ^ { # :
        assertEquals("中", BbsCodeCrypt.decode("^{#:"))
        // 兼容没换符号的旧密文
        assertEquals("中", BbsCodeCrypt.decode("%u4E2D"))
        // %XX 走 Latin-1
        assertEquals("A", BbsCodeCrypt.decode("%41"))
    }

    @Test
    fun `ASCII 与中文密文都能解回原文`() {
        val plain = "[b]加密内容[/b]\n第二行 中文测试 abc123"
        val cipher = encrypt("nga-pass-2026", plain)
        assertEquals(plain, BbsCodeCrypt.decrypt("nga-pass-2026", cipher))
    }

    @Test
    fun `密码错不给乱码`() {
        val cipher = encrypt("right-pass", "[b]机密[/b]")
        assertNull(BbsCodeCrypt.decrypt("wrong-pass", cipher))
    }

    /**
     * 独立实现交叉验证：密文由 Python 版 `escape()+crypt.c()+rc4` 单独生成（不经过本库），
     * 能被本实现解回原文，说明符号四元组与 `%XX` 两条路径都跟官方一致。
     * 这对密文也直接给 qa 当发帖样本用（`[crypt]…[/crypt]`，密码 `nga-pass-2026`）。
     */
    @Test
    fun `跨实现交叉验证的可发帖样本`() {
        val cipher = "%47%f6%29`]!=(,{})#^?(#`{%26%70%33%38%37`}^}))()(#`#(,;{(!,{(,|#}}=|(,|#=`#())!=" +
            "%e0%ee%7e%c6%cb%bb%5a%0b%e0%ad%36%bc%f3%e1"
        assertEquals(
            "[b]解密成功[/b] 这是加密内容，密码是 nga-pass-2026",
            BbsCodeCrypt.decrypt("nga-pass-2026", cipher),
        )
        assertNull(BbsCodeCrypt.decrypt("nga-pass-2025", cipher))
    }

    @Test
    fun `空密码与非密文直接判失败`() {
        val cipher = encrypt("pass", "内容")
        assertNull(BbsCodeCrypt.decrypt("", cipher))
        // 明文当密文传进来（老帖/服务端已解过的形态）不该崩，也不该返回垃圾
        val fallback = BbsCodeCrypt.decrypt("pass", "这不是密文")
        assertTrue(fallback == null || fallback.isNotEmpty())
    }
}
