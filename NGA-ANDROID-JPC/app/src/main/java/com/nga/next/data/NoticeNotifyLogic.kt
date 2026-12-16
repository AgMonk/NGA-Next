package com.nga.next.data

import com.nga.webapi.model.NoticeBox
import com.nga.webapi.model.NoticeItem

/**
 * 提醒通知（分包 A）的纯逻辑：不触 Android / MMKV / WorkManager，便于 JVM 单测覆盖。
 *
 * 与展示层 [com.nga.next.viewmodel.NoticeViewModel] 同一套水位口径：
 * 水位 = 已处理条目的最大时间戳，之后只通知 `time > 水位` 的条目；空列表不推进水位。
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
 * 把条目列表组装成通知条目：按 [noticeKey] 去重（同 key 只保留第一条），输出顺序与入参一致。
 *
 * 标题取 subject，空白回落「NGA 提醒」；正文取「actorName：subject」，actorName / subject
 * 任一为空时省略对应片段，避免冒号悬空；两者皆空时正文为空串。
 */
fun buildNoticeEntries(items: List<NoticeItem>): List<NoticeNotifyEntry> {
    val seen = HashSet<String>()
    val out = mutableListOf<NoticeNotifyEntry>()
    for (item in items) {
        val key = noticeKey(item)
        if (!seen.add(key)) continue
        val actor = item.actorName.trim()
        val subject = item.subject.trim()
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
