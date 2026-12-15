package com.nga.webapi.core

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * NGA 全站响应是 GB18030 字节流，且**不允许**让 OkHttp 去猜（它会按 UTF-8 解成乱码）。
 * 约定见 `00-conventions.md`：一律 `responseBody.bytes()` 后再解码。
 *
 * 有两种解码策略，别混用：
 * - [decode]：默认 GB18030，适用于 99% 的 `.php` 响应（`charset=GBK` 声明也算这一类）。
 * - [decodeStrictUtf8ThenGb18030]：**只给「服务端原样存、原样吐」的字段用**（典型是
 *   `ucp get/set_block_word` 的三行配置串，见 `00-conventions.md` §9.50）。历史数据里
 *   同时存在 UTF-8 与 GBK 两种存法，必须先严格验 UTF-8，非法才回退。
 */
object NgaCharset {
    val GB18030: Charset = Charset.forName("GB18030")

    fun decode(bytes: ByteArray): String = String(bytes, GB18030)

    /**
     * `__output` 系列 JSON 端点（`thread.php` / `read.php` / `forum.php` 等声明
     * `text/json; charset=UTF-8`）是真 UTF-8，按 GB18030 解会把中文变成「娴嬭瘯」这类乱码。
     */
    fun decodeUtf8(bytes: ByteArray): String = String(bytes, Charsets.UTF_8)

    /** 全文替换 UTF-8 替换符（解码错误兜底用，避免 U+FFFD 扩散进 UI）。 */
    fun decodeLenient(bytes: ByteArray): String = decode(bytes).replace('\uFFFD', ' ')

    /**
     * UTF-8 **严格**解码优先，遇到非法字节序列才回退 GB18030。
     *
     * 为什么不能看 `Content-Type`：`nuke.php` 对所有这类端点固定声明 `charset=GBK`，
     * 与真实字节编码无关（§9.50 第 4 条）。
     */
    fun decodeStrictUtf8ThenGb18030(bytes: ByteArray): String {
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) {
            decode(bytes)
        }
    }
}
