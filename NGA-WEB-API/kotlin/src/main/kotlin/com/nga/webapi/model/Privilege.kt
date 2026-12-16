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

/**
 * 权限正文的一个可渲染片段。
 *
 * 服务端正文里会夹用户中心链接，形如
 * `<a href='/nuke.php?func=ucp&uid=553117'>月弧</a>`（实测 2026-12-09，权限页只下发 uid 形态）；
 * UI 要能把用户名渲染成可点片段，跳站内用户中心，所以除纯文本外额外解析出 [UserLink]。
 */
sealed interface PrivilegePart {
    /** 普通正文文本（已去标签、解实体、归一空白）。 */
    data class Text(val text: String) : PrivilegePart

    /** 可点的用户中心链接：[uid] 用于站内跳转，[label] 是链接展示名。 */
    data class UserLink(val uid: Long, val label: String) : PrivilegePart
}

/** 权限页的一个分段：标题（`h4.til`）+ 归一后的纯文本正文（兼容旧调用）+ 可点片段列表。 */
data class PrivilegeSection(
    val title: String,
    val body: String,
    /** [body] 按文本 / 用户链接拆好的片段；空列表表示正文没有可点链接（纯文本场景）。 */
    val parts: List<PrivilegePart> = emptyList(),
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
 * 4. 正文里的 `func=ucp&uid=` 用户链接额外解析成 [PrivilegePart.UserLink]，纯文本字段 [PrivilegeSection.body]
 *    保持旧的去标签纯文本，兼容既有调用；
 * 5. 整页没有任何 `h4` 时，整段作为一节，title 用「版面权限」。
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
        val parts = privilegePartsOf(html)
        if (parts.isEmpty()) return PrivilegePage(emptyList())
        return PrivilegePage(
            listOf(
                PrivilegeSection(
                    title = "版面权限",
                    body = parts.joinToString("") { partLabel(it) },
                    parts = parts,
                ),
            ),
        )
    }

    val sections = mutableListOf<PrivilegeSection>()
    matches.forEachIndexed { index, match ->
        val title = normalizePrivilegeHtml(match.groupValues[1])
        val bodyStart = match.range.last + 1
        val bodyEnd = matches.getOrNull(index + 1)?.range?.first ?: html.length
        val rawBody = html.substring(bodyStart, bodyEnd)
        val parts = privilegePartsOf(rawBody)
        val body = parts.joinToString("") { partLabel(it) }
        // 标题与正文都为空的空段跳过（服务端偶发占位 h4）。
        if (title.isNotEmpty() || body.isNotEmpty()) {
            sections += PrivilegeSection(title = title, body = body, parts = parts)
        }
    }
    return PrivilegePage(sections)
}

/** 片段的纯文本形态：链接取展示名，文本取原文。 */
private fun partLabel(part: PrivilegePart): String = when (part) {
    is PrivilegePart.Text -> part.text
    is PrivilegePart.UserLink -> part.label
}

/**
 * 单段正文拆成 [PrivilegePart] 列表：`<a href='/nuke.php?func=ucp&uid=<UID>'>名</a>` 解成用户链接，
 * 其余文本去标签归一。没有可点链接时退化成单个 [PrivilegePart.Text]（或空列表）。
 */
internal fun privilegePartsOf(raw: String): List<PrivilegePart> {
    val anchors = ANCHOR_RE.findAll(raw).toList()
    if (anchors.isEmpty()) {
        val text = normalizePrivilegeHtml(raw)
        return if (text.isEmpty()) emptyList() else listOf(PrivilegePart.Text(text))
    }
    val parts = mutableListOf<PrivilegePart>()
    var cursor = 0
    anchors.forEach { match ->
        if (match.range.first > cursor) {
            val text = normalizePrivilegeHtml(raw.substring(cursor, match.range.first))
            if (text.isNotEmpty()) parts += PrivilegePart.Text(text)
        }
        val attrs = match.groupValues[1]
        val label = normalizePrivilegeHtml(match.groupValues[2])
        val href = HREF_RE.find(attrs)?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }
        val uid = href?.let { ucpUidOf(it) }
        when {
            uid != null -> parts += PrivilegePart.UserLink(uid, label.ifBlank { "UID:$uid" })
            label.isNotEmpty() -> parts += PrivilegePart.Text(label)
        }
        cursor = match.range.last + 1
    }
    if (cursor < raw.length) {
        val text = normalizePrivilegeHtml(raw.substring(cursor))
        if (text.isNotEmpty()) parts += PrivilegePart.Text(text)
    }
    return parts
}

/**
 * 从 href 里解析用户中心 uid（`/nuke.php?func=ucp&uid=123`，含绝对 / 相对形态、`&amp;` 转义）。
 * 只有 `func=ucp` 的旧式功能页链接才算用户中心；`__lib=ucp&__act=get` 是 API 形态，不匹配。
 */
internal fun ucpUidOf(href: String): Long? {
    val raw = href.replace("&amp;", "&", ignoreCase = true)
    val queryStart = raw.indexOf('?').takeIf { it >= 0 } ?: return null
    val query = raw.slice(queryStart + 1 until raw.length).substringBefore('#')
    var isUcp = false
    var uid: Long? = null
    query.split('&').forEach { pair ->
        val key = pair.substringBefore('=').trim()
        val value = pair.substringAfter('=', "").trim()
        when (key) {
            "func" -> isUcp = value == "ucp"
            "uid" -> uid = value.toLongOrNull()?.takeIf { it > 0L }
        }
    }
    return if (isUcp) uid else null
}

/** `<a>` 开标签：分组 1 = 属性串，分组 2 = 标签内文本。 */
private val ANCHOR_RE = Regex("(?is)<a\\b([^>]*)>(.*?)</a>")

/** 属性串里的 href（单 / 双 / 无引号皆可）。 */
private val HREF_RE = Regex("(?i)href\\s*=\\s*(?:'([^']*)'|\"([^\"]*)\"|([^\\s>]+))")

/** 单段归一：`<br>`→换行、去标签、实体两遍解码、压缩空白并去首尾。 */
private fun normalizePrivilegeHtml(raw: String): String {
    var s = raw.replace(Regex("(?i)<br\\s*/?>"), "\n")
    s = s.replace(Regex("<[^>]*>"), "")
    // 两遍：`&amp;#8203;` 这类二次转义要先解一层变成数字实体，再解一层成字符。
    s = Entities.unescape(Entities.unescape(s))
    return s.replace(Regex("[ \t]+"), " ").trim(' ', '\t')
}
