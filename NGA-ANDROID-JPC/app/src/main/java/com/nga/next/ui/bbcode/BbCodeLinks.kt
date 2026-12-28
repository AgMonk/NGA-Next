package com.nga.next.ui.bbcode

import com.nga.bbscode.TagNode
import com.nga.bbscode.atUserName
import com.nga.bbscode.tagInnerText
import com.nga.bbscode.tagValue
import com.nga.webapi.model.ANONYMOUS_PREFIX
import com.nga.webapi.model.anonymousNameOf

/**
 * 正文里的可点目标（6.2 / 6.8）。
 *
 * Compose 层只负责「把注解挂到 AnnotatedString 上」和「拿到点击后调谁」，**判断逻辑
 * 全在这个纯 Kotlin 文件里**——这样跳转语义能被 JVM 单测钉住，不用起模拟器。
 */
sealed interface BbCodeLink {
    /** `[url=…]` / `[bbslink=…]` / 裸链接。 */
    data class Url(val url: String) : BbCodeLink

    /** `[tid=…]`：另一个主题。 */
    data class Topic(val tid: Long) : BbCodeLink

    /**
     * `[pid=…]`：主题内楼层。
     *
     * 官方三种写法：`[pid=pid]`、`[pid=pid,tid]`、`[pid=pid,tid,page]`。第一段是 pid，
     * 第二段才是 tid（跨帖引用时靠它判断是不是同一个主题；第三段页码是发帖快照，不可信）。
     */
    data class Floor(val tid: Long?, val pid: Long) : BbCodeLink

    /** `[uid=…]`：用户中心。 */
    data class User(val uid: Long) : BbCodeLink

    /** `[@用户名]` / `[at=用户名]`：只能按名字走「找人」（11.6 的解析链路）。 */
    data class UserByName(val name: String) : BbCodeLink

    /** `[fid=…]`：版面。 */
    data class Forum(val fid: Long) : BbCodeLink
}

object BbCodeLinks {

    private val URL_RE = Regex("""^https?://""", RegexOption.IGNORE_CASE)

    /** 标签 → 可点目标；不可点的标签返回 null。 */
    fun of(tag: TagNode): BbCodeLink? = when (tag.name) {
        "url", "bbslink" -> urlOf(tag)
        // web-vite `tid`：`value || textOf(children)`，参数缺省时从标签间内容取 id
        "tid" -> (tagValue(tag) ?: tagInnerText(tag)).toLongOrNull()
            ?.takeIf { it > 0 }
            ?.let { BbCodeLink.Topic(it) }
        "pid" -> floorOf(tag)
        "uid" -> userOf(tag)
        "fid" -> (tagValue(tag) ?: tagInnerText(tag)).toLongOrNull()
            ?.takeIf { it > 0 }
            ?.let { BbCodeLink.Forum(it) }
        "atUser" -> atUserName(tag).takeIf { it.isNotEmpty() }?.let { BbCodeLink.UserByName(it) }
        // stid（合集）没有站内路由，按普通文本渲染
        else -> null
    }

    /** 负 uid 正则：`-3` 这类匿名桶 id（web-vite `/^-\d+$/` 同口径）。 */
    private val NEGATIVE_UID = Regex("^-\\d+$")

    /** 匿名串（`#anony_…`）或负 uid（匿名桶）：无用户中心可跳，不挂链接（web-vite 865-870）。 */
    fun isAnonymousUidValue(raw: String): Boolean =
        raw.startsWith(ANONYMOUS_PREFIX) || NEGATIVE_UID.matches(raw)

    private fun userOf(tag: TagNode): BbCodeLink.User? {
        val raw = tagValue(tag) ?: tagInnerText(tag).takeIf { it.isNotEmpty() } ?: return null
        if (isAnonymousUidValue(raw)) return null
        val uid = raw.toLongOrNull() ?: return null
        return BbCodeLink.User(uid)
    }

    /**
     * 匿名 `[uid]` 的展示名（对齐 web-vite `case 'uid'` / `anonymousUidDisplay`）：
     * - `[uid]#anony_<hex>[/uid]` / `[uid=#anony_<hex>]` → 换算中文匿名名；
     * - `[uid=-1]子师蒙癸祝戚[/uid]`（引用模板常见，负 uid + 已换算好的中文名）→ 用标签内名字，
     *   **不能**把 `-1` 当用户名显示，也不能生成用户中心链接；
     * 不是匿名 uid 返回 null。
     */
    fun anonymousDisplayOf(tag: TagNode): String? {
        if (tag.name != "uid") return null
        val raw = tagValue(tag)?.trim().orEmpty()
        val inner = tagInnerText(tag).trim()
        val isAnon = isAnonymousUidValue(raw) || isAnonymousUidValue(inner)
        if (!isAnon) return null
        val hex = when {
            raw.startsWith(ANONYMOUS_PREFIX) -> raw
            inner.startsWith(ANONYMOUS_PREFIX) -> inner
            else -> null
        }
        if (hex != null) {
            val converted = anonymousNameOf(hex)
            if (!converted.isNullOrEmpty() && converted != hex) return converted
        }
        return inner.takeIf { it.isNotEmpty() && !isAnonymousUidValue(it) } ?: "匿名"
    }

    /**
     * 链接的纯文本显示兜底（子节点无内容时使用）。
     *
     * 顺序：子节点文本 → 参数里的地址/用户名 → 标签原文兜底。`[url]https://a[/url]` 这种
     * 无参数写法，子节点文本本身就是地址。渲染层会优先递归渲染 `tag.children`（保留富文本），
     * 只有子节点为空时才用这里的兜底文案。
     */
    fun textOf(tag: TagNode): String {
        val inner = tagInnerText(tag)
        return when (tag.name) {
            "atUser" -> "@" + atUserName(tag)
            "url", "bbslink" -> inner.ifEmpty { tagValue(tag) ?: inner }
            "pid" -> inner.ifEmpty { "楼层 ${floorOf(tag)?.pid ?: ""}" }
            // 匿名 / 负 uid：显示换算后的中文匿名名或标签内名字，不回退负数 id
            "uid" -> anonymousDisplayOf(tag) ?: inner.ifEmpty { tagValue(tag).orEmpty() }
            else -> inner.ifEmpty { tagValue(tag) ?: "" }
        }
    }

    /** `[url=…]` / `[bbslink=…]` 的地址：参数优先（官方口径），无参数时用内部文本。 */
    private fun urlOf(tag: TagNode): BbCodeLink.Url? {
        val raw = (tagValue(tag) ?: tagInnerText(tag)).trim()
        if (raw.isEmpty()) return null
        return BbCodeLink.Url(raw)
    }

    /**
     * `[pid=pid]` / `[pid=pid,tid]` / `[pid=pid,tid,page]`：**第一段是 pid**，第二段才是 tid。
     *
     * 对齐 web-vite：`(value || textOf(children)).split(',')`；pid 无效或 `<= 0` 不产生链接
     * （渲染层退回纯文本子节点），避免生成点不动的假楼层链接。
     */
    private fun floorOf(tag: TagNode): BbCodeLink.Floor? {
        val raw = (tagValue(tag) ?: tagInnerText(tag)).trim()
        if (raw.isEmpty()) return null
        val parts = raw.split(',').map { it.trim().toLongOrNull() }
        val pid = parts.getOrNull(0)?.takeIf { it > 0 } ?: return null
        val tid = parts.getOrNull(1)?.takeIf { it > 0 }
        return BbCodeLink.Floor(tid = tid, pid = pid)
    }

    /** 裸链接（`http(s)://` 开头，且不含空白）——用于行内自动 linkify。 */
    fun bareUrlOf(text: String): String? {
        val t = text.trim()
        return if (URL_RE.containsMatchIn(t) && t.none { it.isWhitespace() }) t else null
    }
}

/**
 * 正文里的 `[@用户名]` 提及（官方 `bbscode.js:840`：`\[@(.{2,20}?)\]`）。
 *
 * 它不是一个 BBCode 标签，而是文本节点里的字面量，官方在 `arg.txt` 阶段用正则转成
 * `<a href='/nuke.php?func=ucp&…'>[@用户名]</a>`；本站改成点击后走「用户中心」路由。
 * 正则用 `[^\]\r\n]` 代替官方的 `.`，避免 `]` 被吞进去把多段提及并成一段；
 * 长度上限放宽到 30，与发帖 `mention` 字段提取口径一致。
 */
object BbCodeMentions {
    val REGEX = Regex("""\[@([^\]\r\n]{2,30}?)\]""")

    sealed interface Segment {
        data class Text(val text: String) : Segment
        /** [raw] 是原文 `[@xxx]`（显示用），[name] 是去括号后的用户名（反查用）。 */
        data class Mention(val raw: String, val name: String) : Segment
    }

    /** 把文本节点切成普通文本与提及片段。 */
    fun split(text: String): List<Segment> {
        if (text.isEmpty()) return emptyList()
        if (!text.contains("[@")) return listOf(Segment.Text(text))
        val out = ArrayList<Segment>()
        var last = 0
        for (m in REGEX.findAll(text)) {
            if (m.range.first > last) out += Segment.Text(text.substring(last, m.range.first))
            out += Segment.Mention(raw = m.value, name = m.groupValues[1].trim())
            last = m.range.last + 1
        }
        if (last < text.length) out += Segment.Text(text.substring(last))
        return out
    }
}