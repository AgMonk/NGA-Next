package com.nga.webapi.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * 图床（`attach.php`）上传响应的「单引号 JS 对象字面量」解析。
 *
 * 契约（`ResourceApi.md` §12）：`upload` / `uupload` / `uget` 返回形如
 * `window.script_muti_get_var_store={data:{url:'|.a/63137267_0.jpg?n', isImg:'jpg'}}` 的裸字面量：
 * 键无引号、值用**单引号**，与 nuke.php 的双引号 JSON 不同。所以先做单引号→双引号的安全转换，
 * 再交给 [LooseJson.normalize]（剥壳 + 补裸键引号）。转换按「字符串内/外」状态扫描，
 * 双引号字符串里的单引号（如英文撇号）原样保留。
 */
object JsLiteral {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** 单引号 JS 字面量 → JSON 字符串（单引号字符串转为双引号并转义 `"` / 控制字符）。 */
    fun quoteSingleStrings(src: String): String {
        val out = StringBuilder(src.length + 16)
        var i = 0
        var inDouble = false
        while (i < src.length) {
            val c = src[i]
            if (inDouble) {
                out.append(c)
                if (c == '\\' && i + 1 < src.length) {
                    out.append(src[i + 1])
                    i += 2
                    continue
                }
                if (c == '"') inDouble = false
                i++
                continue
            }
            if (c == '"') {
                inDouble = true
                out.append(c)
                i++
                continue
            }
            if (c != '\'') {
                out.append(c)
                i++
                continue
            }
            // 单引号字符串：逐字符转录成 JSON 双引号字符串
            out.append('"')
            i++
            while (i < src.length) {
                val ch = src[i]
                if (ch == '\\' && i + 1 < src.length) {
                    val next = src[i + 1]
                    when (next) {
                        '\'' -> out.append('\'')
                        '"' -> out.append("\\\"")
                        '\\' -> out.append("\\\\")
                        'n' -> out.append("\\n")
                        'r' -> out.append("\\r")
                        't' -> out.append("\\t")
                        else -> out.append('\\').append(next)
                    }
                    i += 2
                    continue
                }
                if (ch == '\'') {
                    out.append('"')
                    i++
                    break
                }
                if (ch == '"') out.append("\\\"") else out.append(ch)
                i++
            }
        }
        return out.toString()
    }

    /** 剥壳 + 单引号归一 + 裸键补引号，返回可交给 kotlinx.serialization 的 JSON 文本。 */
    fun normalize(raw: String): String = LooseJson.normalize(quoteSingleStrings(raw))

    /** 解析成 [JsonObject]；非对象 / 解析失败返回 null。 */
    fun parseObject(raw: String): JsonObject? =
        runCatching { json.parseToJsonElement(normalize(raw)) as? JsonObject }.getOrNull()

    /** 解析成任意 [JsonElement]；解析失败返回 null。 */
    fun parse(raw: String): JsonElement? =
        runCatching { json.parseToJsonElement(normalize(raw)) }.getOrNull()
}