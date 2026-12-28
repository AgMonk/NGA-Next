package com.nga.next.data

import com.nga.webapi.model.NoticeBox
import com.nga.webapi.model.NoticeItem
import com.nga.webapi.model.NoticeType

/**
 * 提醒消息与通知的纯逻辑：不触 Android / MMKV / WorkManager，便于 JVM 单测覆盖。
 *
 * 只有一个清空水位，且只由用户执行「清空」推进；查询结果统一与已有数据合并，
 * 后台轮询按「水位之后且不在本地已读表中」判定未读并推送通知。
 */

/**
 * 一条待发送的通知条目。
 *
 * @property key 去重 key（与提醒列表行 key 口径一致），同时作为通知身份去重依据。
 * @property title 通知标题（subject 空白回落「NGA 提醒」）。
 * @property body 通知正文（「actorName：subject」，空白字段不造成冒号悬空）。
 * @property item 原始条目，供点击跳转落地页携带 tid/pid 等上下文。
 */
data class NoticeNotifyEntry(
    val key: String,
    val title: String,
    val body: String,
    val item: NoticeItem,
)

/**
 * 去重 key：`type-time-tid-pid`，与 `NoticeScreen` 行 key 逐字同口径（§9.24.1）。
 */
fun noticeKey(item: NoticeItem): String =
    "${item.type}-${item.time}-${item.tid}-${item.pid}"

/**
 * 将一次查询结果与当前已有数据合并（三分类分别按 [noticeKey] 去重）：
 * - 已有条目保留，查询结果中同 key 的条目覆盖旧值；
 * - 每个分类合并后按时间倒序；
 * - 服务端标量 `unread` / `lasttime` 取本次查询结果。
 */
fun mergeNoticeBox(existing: NoticeBox, fetched: NoticeBox): NoticeBox {
    fun mergeBucket(old: List<NoticeItem>, new: List<NoticeItem>): List<NoticeItem> {
        val byKey = LinkedHashMap<String, NoticeItem>()
        old.forEach { byKey[noticeKey(it)] = it }
        new.forEach { byKey[noticeKey(it)] = it }
        return byKey.values.sortedByDescending { it.time }
    }
    return NoticeBox(
        reply = mergeBucket(existing.reply, fetched.reply),
        message = mergeBucket(existing.message, fetched.message),
        system = mergeBucket(existing.system, fetched.system),
        unread = fetched.unread,
        lasttime = fetched.lasttime,
    )
}

/**
 * 轮询层判定需要推送通知的未读条目：
 * 水位之后（`time > watermark`）且不在本地已读表中，按 [noticeKey] 去重并按时间倒序。
 */
fun unreadNoticeItems(
    box: NoticeBox,
    watermark: Long,
    readKeys: Collection<String>,
): List<NoticeItem> {
    val readSet = readKeys.toHashSet()
    return newNoticeItems(box, watermark)
        .filter { noticeKey(it) !in readSet }
        .distinctBy { noticeKey(it) }
}

/**
 * 平铺 reply + message + system 三分类信箱，按水位过滤后按时间倒序。
 *
 * - [watermark] <= 0（无记录 / 未清空）时不过滤，全部保留；
 * - 仅保留 `time > watermark` 的条目（§9.24.1：`time <= 水位` 的已处理条目不重复通知）；
 * - 输出按 time 倒序，最新的在前。
 */
fun newNoticeItems(box: NoticeBox, watermark: Long): List<NoticeItem> {
    val merged = box.reply + box.message + box.system
    val filtered = if (watermark <= 0L) merged else merged.filter { it.time > watermark }
    return filtered.sortedByDescending { it.time }
}

/**
 * type 17（累积获得赞数）的统一文案：主题标题取条目 `subject` 字段。
 * 标题缺失时用「该主题」兜底，避免出现双空格或空标题。
 */
fun noticeUpvoteText(subject: String): String {
    val title = subject.trim()
    return if (title.isBlank()) {
        "你在该主题中的发言累积又获得了10个赞"
    } else {
        "你在 $title 中的发言累积又获得了10个赞"
    }
}

/**
 * 把条目列表组装成通知条目：按 [noticeKey] 去重（同 key 只保留第一条），输出顺序与入参一致。
 *
 * 标题取 subject，空白回落「NGA 提醒」；正文取「actorName：subject」，actorName / subject
 * 任一为空时省略对应片段，避免冒号悬空；两者皆空时正文为空串。
 * type 17 单独使用 [noticeUpvoteText] 作为正文，标题固定为「点赞提醒」。
 */
fun buildNoticeEntries(items: List<NoticeItem>): List<NoticeNotifyEntry> {
    val seen = HashSet<String>()
    val out = mutableListOf<NoticeNotifyEntry>()
    for (item in items) {
        val key = noticeKey(item)
        if (!seen.add(key)) continue
        val actor = item.actorName.trim()
        val subject = item.subject.trim()
        if (item.type == NoticeType.UPVOTE) {
            out += NoticeNotifyEntry(
                key = key,
                title = "点赞提醒",
                body = noticeUpvoteText(subject),
                item = item,
            )
            continue
        }
        val title = subject.ifBlank { "NGA 提醒" }
        val body = when {
            actor.isBlank() && subject.isBlank() -> ""
            actor.isBlank() -> subject
            subject.isBlank() -> actor
            else -> "$actor：$subject"
        }
        out += NoticeNotifyEntry(key = key, title = title, body = body, item = item)
    }
    return out
}

/**
 * 列表内的最大时间戳；空列表返回 0L（供水位推进判定：0 = 不推进，§9.24.1）。
 */
fun maxNoticeTime(items: List<NoticeItem>): Long =
    items.maxOfOrNull { it.time } ?: 0L

/**
 * 系统通知的展示摘要：把一批新未读提醒合并成**一条**通知的内容。
 *
 * - 只有一条时直接用该条的标题 / 正文；
 * - 多条时标题带「N 条新消息」，正文取最新一条（[entries] 已按时间倒序），
 *   展开文本逐行列出每条「标题：正文」（正文为空或与标题相同时只列标题）；
 * - 空列表返回空摘要（调用方不应发通知）。
 */
data class NoticeNotifyDigest(
    val title: String,
    val text: String,
    val bigText: String,
)

fun buildNoticeDigest(entries: List<NoticeNotifyEntry>): NoticeNotifyDigest {
    if (entries.isEmpty()) return NoticeNotifyDigest(title = "", text = "", bigText = "")
    val latest = entries.first()
    if (entries.size == 1) {
        val body = latest.body.ifBlank { latest.title }
        return NoticeNotifyDigest(title = latest.title, text = body, bigText = body)
    }
    val title = "NGA 提醒（${entries.size} 条新消息）"
    val text = latest.body.ifBlank { latest.title }
    val bigText = entries.joinToString("\n") { entry ->
        when {
            entry.body.isBlank() || entry.body == entry.title -> entry.title
            else -> "${entry.title}：${entry.body}"
        }
    }
    return NoticeNotifyDigest(title = title, text = text, bigText = bigText)
}
