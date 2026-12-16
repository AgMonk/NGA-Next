package com.nga.webapi.core

/**
 * NGA 的「裸 JS 字面量」处理（web-vite `parseLooseJson` 的 Kotlin 版）。
 *
 * 官方多个接口返回的不是合法 JSON：键名没有引号、整体被 `window.xxx=` 或
 * `js_func(...)` 包裹、甚至 `script_muti_get_var_store` 前缀。
 * 这里只做三件事：剥壳、补裸键引号、值位的 `""` 归一，解析仍交给 kotlinx.serialization。
 *
 * **必须按「字符串内 / 字符串外」扫描着改**：有个贴子（`tid=35183539`）的
 * `__F.custom_level` 是一个**字符串**，内容本身就是裸键字面量
 * `[{r:100,n:"临时盒饭"},…]`。早期用整串正则补引号，会把字符串内部的 `,n:`
 * 也改掉、插入裸 `"`，把一个合法响应改坏成 `Unexpected JSON token`。
 * 所以这里全部改成带状态的手写扫描，字符串外才动手。
 */
object LooseJson {

    /** `window.script_muti_get_var_store` 这类前缀，出现在 `nga_index/get_all_forums` 等接口。 */
    private val WRAPPER_PREFIX = Regex("^\\s*(window\\.)?[A-Za-z_$][A-Za-z0-9_$.]*\\s*(=\\s*)?\\(?\\s*")

    /**
     * 剥掉外层包裹，只留 JSON 主体。
     * 支持：`window.__DATA = {...};`、`foo({...})`、`foo = {...}` 以及裸 `{...}`。
     */
    fun stripWrapper(raw: String): String {
        // 实测 `set_avatar get&edit=1` / `set_sign get_edit` 会把
        // `<script>window.script_muti_get_var_store={...}</script>` 整段包在 `<html>` 里；
        // 先切到 marker 之后，再走既有的首 `{`/末 `}` 截取。
        val marker = "window.script_muti_get_var_store="
        val markerAt = raw.indexOf(marker)
        val body = if (markerAt >= 0) raw.substring(markerAt + marker.length) else raw
        val trimmed = body.trim().removeSuffix(";").trim()
        val start = trimmed.indexOfFirst { it == '{' || it == '[' }
        if (start < 0) return trimmed
        val end = trimmed.lastIndexOfAny(charArrayOf('}', ']'))
        if (end < start) return trimmed
        if (markerAt >= 0) return trimmed.substring(start, end + 1)
        if (start == 0) return trimmed
        val head = trimmed.substring(0, start)
        // 只有「像函数调用 / 赋值」的头部才剥；否则原样返回，避免吃掉正文
        if (!WRAPPER_PREFIX.matches(head.trim().ifEmpty { "x" }) && head.isNotBlank()) return trimmed
        return trimmed.substring(start, end + 1)
    }

    /** 给裸键补引号；字符串内部的同名形态一字不动。 */
    fun quoteBareKeys(json: String): String = Builder(json).toJson()

    /** 值位置的 `""` 归一成 `null`；字符串内部的 `""` 不动。 */
    fun emptyStringToNull(json: String): String = Builder(json).toJson()

    /** 一步到位：剥壳 + 补引号 + 空串归一。 */
    fun normalize(raw: String): String = Builder(stripWrapper(raw)).toJson()

    /**
     * 值位置的 `""` 改写成 `null`。
     *
     * 为什么需要：NGA 同一字段在不同端点上会回 `""`、`null` 或数字（实测 `__T.quote_to`
     * 是字符串 `""`、`__T.jdata` 是字符串、`__U.mute_time` 是 `""`）。数字字段收到 `""`
     * 会让整行 decode 失败，而 `coerceInputValues` 只兜 `null` 不兜空串。
     * 这里统一成 `null`，由模型默认值接住（字符串仍是 `""`，数字是 `0`）。
     */
    private fun isBareIdentStart(c: Char): Boolean =
        c in 'A'..'Z' || c in 'a'..'z' || c == '_' || c == '$'

    private fun isBareIdentPart(c: Char): Boolean = isBareIdentStart(c) || c in '0'..'9'

    /**
     * 单趟扫描：字符串外补裸键引号、把「值位空串」换成 `null`；字符串内原样复制。
     *
     * 一个类收口三处调用，避免三份拷贝走偏（历史 bug 就是这么来的）。
     */
    private class Builder(private val src: String) {
        private val out = StringBuilder(src.length + 32)

        fun toJson(): String {
            var i = 0
            var inString = false
            while (i < src.length) {
                val c = src[i]
                if (inString) {
                    if (c == '\\' && i + 1 < src.length) {
                        out.append(c).append(src[i + 1])
                        i += 2
                        continue
                    }
                    if (c == '"') inString = false
                    out.append(c)
                    i++
                    continue
                }
                if (c == '"') {
                    // 值位空串 token：`""` 之后（跳过空白）是 , } ] 才是「空值」；
                    // 字符串开头的 `""` 属于正文，按原样走。
                    if (i + 1 < src.length && src[i + 1] == '"') {
                        var j = i + 2
                        while (j < src.length && src[j].isWhitespace()) j++
                        val next = if (j < src.length) src[j] else ' '
                        if (next == ',' || next == '}' || next == ']') {
                            out.append("null")
                            i += 2
                            continue
                        }
                    }
                    inString = true
                    out.append(c)
                    i++
                    continue
                }
                if (c == '{' || c == ',' || c == '[') {
                    out.append(c)
                    i++
                    val wsStart = i
                    while (i < src.length && src[i].isWhitespace()) i++
                    val ws = src.substring(wsStart, i)
                    // 裸键：`{` / `,` 后紧跟标识符 + 冒号
                    if (i < src.length && isBareIdentStart(src[i])) {
                        var j = i
                        while (j < src.length && isBareIdentPart(src[j])) j++
                        var k = j
                        while (k < src.length && src[k].isWhitespace()) k++
                        if (k < src.length && src[k] == ':') {
                            out.append(ws).append('"').append(src, i, j).append('"')
                            i = j
                            continue
                        }
                    }
                    out.append(ws)
                    continue
                }
                out.append(c)
                i++
            }
            return out.toString()
        }
    }
}
