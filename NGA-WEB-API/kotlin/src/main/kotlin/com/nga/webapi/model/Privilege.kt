package com.nga.webapi.model

import org.jsoup.nodes.Entities

/**
 * 版面权限信息（契约见 `TopicListApi.md` §7、`00-conventions.md` §9.18.3）。
 *
 * 接口：`GET /nuke.php?__lib=view_privilege&__act=view&fid=<fid>&__output=11&__inchst=UTF8`
 * （路径与参数来自官方 `__API.viewFPg`，`common.js:171-172`）。实测 `data` 是 **HTML 字符串数组**，
 * 拼接后是完整权限页；分段标题是 `h4.til`（如「版面层级」「满足以下条件可以访问」
 * 「可以发布主题」「可以发布回复」「可以无限制发布评论」）。
 *
 * 注意解码档位：**UTF-8**；`__output=1/8` 才是 GBK 字节直出，别用混。
 */

/** 权限页的一个分段：标题（`h4.til`）+ 归一后的正文（去标签、`<br>`→换行、实体两遍解码）。 */
data class PrivilegeSection(
    val title: String,
    val body: String,
)

/** 解析好的一页权限信息；[isEmpty] 表示没有任何可读分段（UI 可据此不弹空窗）。 */
data class PrivilegePage(
    val sections: List<PrivilegeSection>,
) {
    val isEmpty: Boolean get() = sections.isEmpty()
}

/**
 * 纯函数：把 `view_privilege` 返回的 HTML 字符串片段数组拼成完整权限页并归一。
 *
 * 处理顺序：
 * 1. 片段按服务端顺序拼接；
 * 2. 按 `<h4` 切分段，标题取 `h4.til` 内文本；
 * 3. 正文去标签、`<br>`→换行、HTML 实体**两遍**解码（服务端常做二次转义，
 *    对齐 Kotlin `StrUtils.decode` 与 web-vite `decode`，`00-conventions.md` §9.27）；
 * 4. 整页没有任何 `h4` 时，整段作为一节，title 用「版面权限」。
 *
 * 不做任何网络 / 时间依赖，便于 JVM 单测直接喂 HTML 断言。
 */
internal fun privilegePageOf(htmlSegments: List<String>): PrivilegePage {
    if (htmlSegments.isEmpty()) return PrivilegePage(emptyList())
    val html = htmlSegments.joinToString("")

    // 收集所有 h4 段：标题段 + 紧随其后的正文；正文到下一个 h4 为止。
    val h4Regex = Regex("(?is)<h4\\b[^>]*>(.*?)</h4>")
    val matches = h4Regex.findAll(html).toList()
    if (matches.isEmpty()) {
        val body = normalizePrivilegeHtml(html)
        return PrivilegePage(listOf(PrivilegeSection(title = "版面权限", body = body)))
    }

    val sections = mutableListOf<PrivilegeSection>()
    matches.forEachIndexed { index, match ->
        val title = normalizePrivilegeHtml(match.groupValues[1])
        val bodyStart = match.range.last + 1
        val bodyEnd = matches.getOrNull(index + 1)?.range?.first ?: html.length
        val body = normalizePrivilegeHtml(html.substring(bodyStart, bodyEnd))
        // 标题与正文都为空的空段跳过（服务端偶发占位 h4）。
        if (title.isNotEmpty() || body.isNotEmpty()) {
            sections += PrivilegeSection(title = title, body = body)
        }
    }
    return PrivilegePage(sections)
}

/** 单段归一：`<br>`→换行、去标签、实体两遍解码、压缩空白并去首尾。 */
private fun normalizePrivilegeHtml(raw: String): String {
    var s = raw.replace(Regex("(?i)<br\\s*/?>"), "\n")
    s = s.replace(Regex("<[^>]*>"), "")
    // 两遍：`&amp;#8203;` 这类二次转义要先解一层变成数字实体，再解一层成字符。
    s = Entities.unescape(Entities.unescape(s))
    return s.replace(Regex("[ \t]+"), " ").trim()
}
