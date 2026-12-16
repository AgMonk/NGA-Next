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
     * 匿名 `[uid]` 的展示名（对齐 web-vite `case 'uid'`）：`#anony_…` / 负 uid 无用户中心可跳，
     * 显示匿名化名；不是匿名 uid 返回 null。
     */
    fun anonymousDisplayOf(tag: TagNode): String? {
        if (tag.name != "uid") return null
        val raw = tagValue(tag) ?: tagInnerText(tag).takeIf { it.isNotEmpty() } ?: return null
        if (!isAnonymousUidValue(raw)) return null
        return anonymousNameOf(raw) ?: tagInnerText(tag).takeIf { it.isNotEmpty() } ?: raw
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
            // 匿名 uid：参数是 `#anony_<hex>`，显示中文匿名名；换不出再退内部文本/原串
            "uid" -> {
                val raw = tagValue(tag) ?: ""
                when {
                    raw.startsWith(ANONYMOUS_PREFIX) -> anonymousNameOf(raw) ?: inner.ifEmpty { raw }
                    else -> inner.ifEmpty { raw }
                }
            }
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