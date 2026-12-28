package com.nga.webapi.core

/**
 * `nuke.php?func=ucp` **HTML 形态**的 `var __UCPUSER ={...};` 提取
 * （实测见 `UserApi.md` §4：该形态不受 `ucp get` 的 8 次/90s 限流）。
 *
 * 用**花括号配平**扫描而不是正则：用户签名/简介里会出现 `;`、`}` 与转义引号，
 * `var __UCPUSER =(.+);` 这类正则会截错（参考项目 `ts-nga-local` 踩过的坑）。
 */
object UcpUserHtml {

    private const val MARKER = "var __UCPUSER"

    /** 从整页 HTML 里抠出 `{...}` 的 JSON 串；找不到配对花括号时返回 null。 */
    fun extract(html: String?): String? {
        val text = html.orEmpty()
        val at = text.indexOf(MARKER)
        if (at < 0) return null
        val start = text.indexOf('{', at)
        if (start < 0) return null

        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until text.length) {
            val c = text[i]
            if (inString) {
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> inString = false
                }
                continue
            }
            when (c) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return text.substring(start, i + 1)
                }
            }
        }
        return null
    }
}
