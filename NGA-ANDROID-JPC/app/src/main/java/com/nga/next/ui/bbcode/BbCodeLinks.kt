package com.nga.next.ui.bbcode

import com.nga.bbscode.BbsNode
import com.nga.bbscode.NewlineNode
import com.nga.bbscode.TagNode
import com.nga.bbscode.TextNode
import com.nga.bbscode.atUserName
import com.nga.bbscode.tagInnerText
import com.nga.bbscode.tagValue

/**
 * 正文里的可点目标（6.2 / 6.8）。
 *
 * Compose 层只负责「把注解挂到 AnnotatedString 上」和「拿到点击后调谁」，**判断逻辑
 * 全在这个纯 Kotlin 文件里**——这样跳转语义能被 JVM 单测钉住，不用起模拟器。
 */
sealed interface BbCodeLink {
    /** `[url=…]` / 裸链接。 */
    data class Url(val url: String) : BbCodeLink

    /** `[tid=…]`：另一个主题。 */
    data class Topic(val tid: Long) : BbCodeLink

    /**
     * `[pid=…]`：主题内楼层。
     *
     * 官方两种写法：`[pid=pid]` 与引用头的 `[pid=tid,pid]`。前者拿不到 tid，
     * 只在本帖内定位；后者能带出 tid（跨帖引用时靠它判断是不是同一个主题）。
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
        "url" -> urlOf(tag)
        "tid" -> idOf(tag)?.let { BbCodeLink.Topic(it) }
        "pid" -> floorOf(tag)
        "uid" -> idOf(tag)?.let { BbCodeLink.User(it) }
        "fid" -> idOf(tag)?.let { BbCodeLink.Forum(it) }
        "atUser" -> atUserName(tag).takeIf { it.isNotEmpty() }?.let { BbCodeLink.UserByName(it) }
        // stid（合集）没有站内路由，按普通文本渲染
        else -> null
    }

    /**
     * 链接显示文本。
     *
     * 顺序：子节点文本 → 参数里的地址/用户名 → 标签原文兜底。`[url]https://a[/url]` 这种
     * 无参数写法，子节点文本本身就是地址。
     */
    fun textOf(tag: TagNode): String {
        val inner = tagInnerText(tag)
        return when (tag.name) {
            "atUser" -> "@" + atUserName(tag)
            "url" -> inner.ifEmpty { tagValue(tag) ?: inner }
            "pid" -> inner.ifEmpty { "楼层 ${floorOf(tag)?.pid ?: ""}" }
            else -> inner.ifEmpty { tagValue(tag) ?: "" }
        }
    }

    /** `[url=…]` 的地址：参数优先（官方口径），无参数时用内部文本。 */
    private fun urlOf(tag: TagNode): BbCodeLink.Url? {
        val raw = (tagValue(tag) ?: tagInnerText(tag)).trim()
        if (raw.isEmpty()) return null
        return BbCodeLink.Url(raw)
    }

    private fun idOf(tag: TagNode): Long? = tagValue(tag)?.toLongOrNull()

    /** `[pid=pid]` / `[pid=pid,tid]` / `[pid=pid,tid,page]`：**第一段是 pid**，第二段才是 tid。 */
    private fun floorOf(tag: TagNode): BbCodeLink.Floor? {
        val raw = tagValue(tag) ?: return null
        val parts = raw.split(',').mapNotNull { it.trim().toLongOrNull() }
        return when (parts.size) {
            0 -> null
            1 -> BbCodeLink.Floor(tid = null, pid = parts[0])
            else -> BbCodeLink.Floor(
                tid = parts[1].takeIf { it > 0 },
                pid = parts[0],
            )
        }
    }

    /** 裸链接（`http(s)://` 开头，且不含空白）——用于行内自动 linkify。 */
    fun bareUrlOf(text: String): String? {
        val t = text.trim()
        return if (URL_RE.containsMatchIn(t) && t.none { it.isWhitespace() }) t else null
    }
}

/**
 * 引用头（6.2）。
 *
 * 实测形态（`read-47389174` 的 `__R[0].content`）是：
 * ```
 * [quote][pid=878796110,47389174,1]Reply[/pid] [b]Post by [uid=1679055]名字[/uid] (2026-08-18 11:07):[/b]<br/><br/>正文…[/quote]
 * ```
 * 两个坑都在这里踩过：
 * 1. `pid` 参数是 **pid,tid,page**（第一段是 pid），不是 tid,pid；
 * 2. 头行的「Post by …(时间)」整体被 `[b]` 包着，按顶层节点扫描会在 `[b]` 处断掉，
 *    结果作者和时间丢失、头行被当正文再渲染一遍——所以先把前导样式包裹展开再扫。
 *
 * 解析出 tid/pid/uid/时间后，宿主就能做「点作者看资料」「点引用头跳原楼」。
 */
data class QuoteHeader(
    val tid: Long?,
    val pid: Long?,
    val authorUid: Long?,
    val authorName: String?,
    val time: String?,
    /** 正文在 `children` 里的起始下标。 */
    val bodyStart: Int,
)

object QuoteHeaders {

    private val MARKER_RE = Regex("""(Reply\s+to|Reply|Post\s+by|\bby\b|@)""", RegexOption.IGNORE_CASE)
    private val TIME_RE = Regex("""\((\d{4}-\d{1,2}-\d{1,2}\s+\d{1,2}:\d{2})\)""")

    /** 头行可能被这些行内样式整体包住，扫描前要展开。 */
    private val HEADER_WRAPPERS = setOf("bold", "italic", "underline", "strikethrough", "color", "size", "span")

    fun parse(children: List<BbsNode>): QuoteHeader? {
        if (children.isEmpty()) return null
        // 头行可能整段被 `[b]` 等行内样式包住，扫描前先摊平（渲染仍用原始节点）
        val tokens = flattenInline(children)
        val scanned = scan(tokens) ?: return null
        return QuoteHeader(
            tid = scanned.tid,
            pid = scanned.pid,
            authorUid = scanned.uid,
            authorName = scanned.name,
            time = scanned.time,
            bodyStart = topIndexAfter(children, scanned.consumed),
        )
    }

    /** 摊平后的第 `consumedTokens` 个 token 落在哪个**顶层**节点上（= 正文起点）。 */
    private fun topIndexAfter(children: List<BbsNode>, consumedTokens: Int): Int {
        var acc = 0
        children.forEachIndexed { index, node ->
            val count = countInlineTokens(listOf(node))
            if (consumedTokens < acc + count) return index
            acc += count
        }
        return children.size
    }

    private data class Scanned(
        val tid: Long?,
        val pid: Long?,
        val uid: Long?,
        val name: String?,
        val time: String?,
        val consumed: Int,
    )

    private fun scan(nodes: List<BbsNode>): Scanned? {
        var tid: Long? = null
        var pid: Long? = null
        var uid: Long? = null
        var name: String? = null
        var time: String? = null
        var sawMarker = false
        var index = 0

        while (index < nodes.size) {
            val node = nodes[index]
            if (node is TagNode) {
                when (node.name) {
                    "pid" -> {
                        // 实测参数是 `pid,tid,page`
                        val parts = (tagValue(node) ?: "").split(',')
                            .mapNotNull { it.trim().toLongOrNull() }
                        if (parts.isNotEmpty()) pid = parts[0]
                        if (parts.size >= 2) tid = parts[1].takeIf { it > 0 }
                        sawMarker = true
                        index++
                        continue
                    }
                    "tid" -> {
                        tid = tagValue(node)?.toLongOrNull() ?: tid
                        sawMarker = true
                        index++
                        continue
                    }
                    "uid" -> {
                        uid = tagValue(node)?.toLongOrNull()
                        name = tagInnerText(node).takeIf { it.isNotEmpty() } ?: name
                        index++
                        continue
                    }
                    // 头行里出现别的标签（图片/代码/引用…），说明正文开始了
                    else -> return finish(tid, pid, uid, name, time, index, sawMarker)
                }
            }
            if (node is TextNode) {
                val text = node.content
                val timeMatch = TIME_RE.find(text)
                val looksHeader = MARKER_RE.containsMatchIn(text) || timeMatch != null || text.trim().isEmpty()
                if (!sawMarker && !looksHeader) return null
                if (!looksHeader) return finish(tid, pid, uid, name, time, index, sawMarker)
                timeMatch?.let { time = it.groupValues[1] }
                index++
                continue
            }
            // 换行 = 头行结束；把这行的换行一起吃掉，正文从下一行开始
            return finish(tid, pid, uid, name, time, index + 1, sawMarker)
        }
        return finish(tid, pid, uid, name, time, index, sawMarker)
    }

    private fun finish(
        tid: Long?,
        pid: Long?,
        uid: Long?,
        name: String?,
        time: String?,
        bodyStart: Int,
        sawMarker: Boolean,
    ): Scanned? {
        // 认定成「引用头」的条件：有 pid/tid 标记，或者有 uid + 时间括号（官方简化引用格式）。
        // 只出现 uid 不算——`[quote][uid=7]某人[/uid] 随便说点啥[/quote]` 是正文，不是头行。
        val recognized = sawMarker || (uid != null && time != null)
        if (!recognized) return null
        return Scanned(tid, pid, uid, name, time, bodyStart)
    }

    /** 展开行内样式包裹（只摊一层 + 递归，块级标签保持原子）。 */
    private fun flattenInline(nodes: List<BbsNode>): List<BbsNode> = nodes.flatMap { node ->
        if (node is TagNode && node.name in HEADER_WRAPPERS) flattenInline(node.children) else listOf(node)
    }

    private fun countInlineTokens(nodes: List<BbsNode>): Int = nodes.sumOf { node ->
        if (node is TagNode && node.name in HEADER_WRAPPERS) countInlineTokens(node.children) else 1
    }
}
