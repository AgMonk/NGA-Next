package com.nga.next.ui.bbcode

import com.nga.bbscode.BbsNode
import com.nga.bbscode.NewlineNode
import com.nga.bbscode.TagNode
import com.nga.bbscode.TextNode

/** 回复模板（`Reply to … Post by …`）与引用模板（`[pid]… Post by …`）的区分。 */
internal enum class QuoteTemplateKind {
    /** 回复模板：`[b]Reply to [pid=…]Reply[/pid] Post by …[/b]`（归一后套在 quote 里）。 */
    REPLY,

    /** 引用模板：`[quote][pid=…]Reply[/pid] [b]Post by …[/b]…正文[/quote]`。 */
    QUOTE,
}

/**
 * 从 quote 子节点开头识别出来的回复/引用模板头。
 *
 * @property action 模板头里的 `[pid]`（Floor）或 `[tid]`（Topic），决定「回复」按钮点击行为；
 *         `[pid]` 点击仍走原来的楼层跳转（`BbCodeContext.onOpenFloor`），功能不变。
 * @property floor 仅当 action 是 [BbCodeLink.Floor] 时存在；有它才在「回复」右侧挂「+」按钮。
 * @property uid 被回复人的数字 uid（匿名/无效 uid 为 null，此时名字不可点）。
 * @property userName 被回复人显示名（已去掉 `[uid]` 标签、匿名串已归一）。
 * @property time 从模板头里按 `yyyy-MM-dd HH:mm` 匹配出的时间（不含前后括号）。
 * @property body 模板头之后、已去掉开头 `<br>` 换行的正文节点。
 */
internal data class QuoteTemplateHeader(
    val kind: QuoteTemplateKind,
    val action: BbCodeLink?,
    val floor: BbCodeLink.Floor?,
    val uid: Long?,
    val userName: String,
    val time: String,
    val body: List<BbsNode>,
)

/**
 * 时间格式固定 `yyyy-MM-dd HH:mm`（两位月日时分）；前后有没有 `()` / `（）` 都不影响匹配，
 * 渲染时只取匹配到的这一段，括号不会带进界面。
 */
private val TEMPLATE_TIME = Regex("""\d{4}-\d{2}-\d{2} \d{2}:\d{2}""")

/**
 * 识别 quote 开头的回复/引用模板头；不是模板返回 null（走普通引用块渲染）。
 *
 * 支持的模板形态（均来自线上真实回复）：
 * 1. 引用：`[quote][pid=pid,tid,1]Reply[/pid] [b]Post by [uid=…]名字[/uid] (时间):[/b]<br/><br/>正文[/quote]`
 * 2. 回复归一后：`[quote][b]Reply to [pid=…]Reply[/pid] Post by [uid=…]名字[/uid] (时间)[/b][/quote]`
 * 3. 没有 `[pid]` 的降级形态：`[quote][b]Post by [uid=…]名字[/uid] 时间:[/b]正文[/quote]`
 *
 * 判定必须同时满足：开头（可选一个 pid/tid）是 bold 节点、含 `Post by`、含合法时间，
 * 避免把引用正文里普通的加粗句子误判成模板。
 */
internal fun extractQuoteTemplateHeader(nodes: List<BbsNode>): QuoteTemplateHeader? {
    var idx = 0
    while (idx < nodes.size && nodes[idx].isIgnorableGap()) idx++

    // 引用模板的 pid 在 bold 外面的同级：`[pid=…]Reply[/pid] [b]Post by …[/b]`
    var action: BbCodeLink? = null
    val first = nodes.getOrNull(idx) as? TagNode
    if (first != null) {
        val leading = when (first.name) {
            "pid" -> BbCodeLinks.of(first) as? BbCodeLink.Floor
            "tid" -> BbCodeLinks.of(first) as? BbCodeLink.Topic
            else -> null
        }
        if (leading != null) {
            action = leading
            idx++
            while (idx < nodes.size && nodes[idx].isIgnorableGap()) idx++
        }
    }

    val bold = nodes.getOrNull(idx) as? TagNode
    if (bold == null || bold.name != "bold") return null
    val headerText = flattenNodesText(bold.children)
    val lower = headerText.lowercase()
    val postByIdx = lower.indexOf("post by")
    if (postByIdx < 0) return null
    val timeMatch = TEMPLATE_TIME.find(headerText) ?: return null
    val time = timeMatch.value
    val timeStart = timeMatch.range.first

    // 回复模板：pid/tid 嵌在 bold 里；引用模板通常已经在上面取到。
    // 只在时间之前找模板头内的链接，避免把后面正文（或未闭合 bold）里的链接误认成模板头。
    if (action == null) action = firstLinkBefore(bold.children, timeStart)

    // 用户链接只认到 [uid] 标签为止：只取时间之前、模板头内的第一个 uid 标签，
    // 不把时间或 [uid] 之后的正文卷进用户链接。
    val uidTag = firstTagNamedBefore(bold.children, "uid", timeStart)
    val uid = uidTag?.let { BbCodeLinks.of(it) as? BbCodeLink.User }?.uid
    val userName = uidTag?.let { uidDisplayName(it, time) }
        ?: nameBeforeTime(headerText, postByIdx, time)
    if (userName.isEmpty()) return null

    val isReply = lower.contains("reply to")
    val body = nodes.drop(idx + 1).dropWhile { it.isIgnorableGap() }
    return QuoteTemplateHeader(
        kind = if (isReply) QuoteTemplateKind.REPLY else QuoteTemplateKind.QUOTE,
        action = action,
        floor = action as? BbCodeLink.Floor,
        uid = uid,
        userName = userName,
        time = time,
        body = body,
    )
}

private fun BbsNode.isIgnorableGap(): Boolean = when (this) {
    is NewlineNode -> true
    is TextNode -> content.isBlank()
    else -> false
}

private fun flattenNodesText(nodes: List<BbsNode>): String = buildString {
    for (node in nodes) {
        when (node) {
            is TextNode -> append(node.content)
            is NewlineNode -> append('\n')
            is TagNode -> append(flattenNodesText(node.children))
        }
    }
}

/** 在扁平文本坐标 `timeStart` 之前查找第一个指定标签（只扫描模板头前缀，不越过时间）。 */
private fun firstTagNamedBefore(
    nodes: List<BbsNode>,
    name: String,
    timeStart: Int,
): TagNode? {
    var pos = 0
    fun walk(list: List<BbsNode>): TagNode? {
        for (node in list) {
            if (pos > timeStart) return null
            when (node) {
                is TextNode -> pos += node.content.length
                is NewlineNode -> pos += 1
                is TagNode -> {
                    if (node.name == name) return node
                    walk(node.children)?.let { return it }
                }
            }
        }
        return null
    }
    return walk(nodes)
}

/** 模板头里取链接：`pid` 优先（Floor），没有再看 `tid`（Topic）。 */
private fun firstLinkBefore(nodes: List<BbsNode>, timeStart: Int): BbCodeLink? {
    firstTagNamedBefore(nodes, "pid", timeStart)?.let { pid ->
        (BbCodeLinks.of(pid) as? BbCodeLink.Floor)?.let { return it }
    }
    firstTagNamedBefore(nodes, "tid", timeStart)?.let { tid ->
        (BbCodeLinks.of(tid) as? BbCodeLink.Topic)?.let { return it }
    }
    return null
}

/** `[uid]` 标签内只取到标签结束为止；即便标签内误包了时间，也在时间前截断。 */
private fun uidDisplayName(uidTag: TagNode, time: String): String {
    BbCodeLinks.anonymousDisplayOf(uidTag)?.let { return it }
    val inner = flattenNodesText(uidTag.children)
        .substringBefore(time)
        .trim()
        .trim('(', ')', '（', '）', ':', '：', ' ', '\u3000')
        .trim()
    if (inner.isNotEmpty()) return inner
    return BbCodeLinks.textOf(uidTag).substringBefore(time).trim()
}

/** 没有 `[uid]` 标签（例如匿名模板已被归一成纯文本）时，从 `Post by … 时间` 里截名字。 */
private fun nameBeforeTime(headerText: String, postByIdx: Int, time: String): String {
    val afterPostBy = headerText.substring(postByIdx + "post by".length)
    val beforeTime = if (afterPostBy.contains(time)) afterPostBy.substringBefore(time) else afterPostBy
    return beforeTime
        .trim()
        .trim('(', ')', '（', '）', ':', '：', ' ', '\u3000')
        .trim()
}