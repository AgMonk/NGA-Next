package com.nga.next.data

import com.nga.next.database.ReportHistoryDao
import com.nga.next.database.ReportHistoryEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/** 举报记录领域模型（与 Room 实体解耦，VM / 屏幕直接消费）。 */
data class ReportHistoryRecord(
    val id: Long = 0L,
    val timestamp: Long,
    val username: String,
    val userId: Long? = null,
    val topicId: Long,
    val replyId: Long? = null,
    val title: String,
    val content: String,
    val reason: String,
)

/**
 * 举报记录仓库（A10 / B1.7）。抽接口是为了 VM 状态机可测（与 [TopicHistoryRepository] /
 * [TopicBookmarkRepository] 同构）：JVM 单测用假实现，不依赖 Room。
 *
 * 纯本地留存：服务端无举报历史查询接口（见 [ReportHistoryEntity] KDoc），这里不发任何请求。
 */
interface ReportHistoryRepository {

    /** 观察全量记录，按举报时间倒序。 */
    fun observeAll(): Flow<List<ReportHistoryRecord>>

    /** 全量记录，按举报时间倒序。 */
    suspend fun list(): List<ReportHistoryRecord>

    /** 落一条举报记录；不去重，每条单独成行。 */
    suspend fun record(entry: ReportHistoryRecord)

    /** 单条删除。 */
    suspend fun delete(id: Long)

    /** 清空全部举报记录。 */
    suspend fun clear()

    /** 关键字过滤（用户名 / 标题 / 正文 / 理由任一命中），按时间倒序。 */
    suspend fun search(keyword: String): List<ReportHistoryRecord>
}

class DefaultReportHistoryRepository(private val dao: ReportHistoryDao) : ReportHistoryRepository {

    override fun observeAll(): Flow<List<ReportHistoryRecord>> =
        dao.observeAll().map { entities -> entities.map { it.toRecord() } }

    override suspend fun list(): List<ReportHistoryRecord> =
        dao.list().map { it.toRecord() }

    override suspend fun record(entry: ReportHistoryRecord) {
        dao.insert(entry.toEntity())
    }

    override suspend fun delete(id: Long) = dao.delete(id)

    override suspend fun clear() = dao.clear()

    override suspend fun search(keyword: String): List<ReportHistoryRecord> {
        val kw = keyword.trim()
        if (kw.isEmpty()) return list()
        return dao.search("%$kw%").map { it.toRecord() }
    }

    private fun ReportHistoryEntity.toRecord() = ReportHistoryRecord(
        id = id,
        timestamp = timestamp,
        username = username,
        userId = userId,
        topicId = topicId,
        replyId = replyId,
        title = title,
        content = content,
        reason = reason,
    )

    private fun ReportHistoryRecord.toEntity() = ReportHistoryEntity(
        id = id,
        timestamp = timestamp,
        username = username,
        userId = userId,
        topicId = topicId,
        replyId = replyId,
        title = title,
        content = content,
        reason = reason,
    )
}

/**
 * 构造一条举报记录（纯函数，供 `TopicReadViewModel.submitReport` 成功后落库）。
 *
 * 归一规则：
 * - [pid] <= 0（主楼）→ [ReportHistoryRecord.replyId] = null；楼层 pid > 0 → replyId = pid；
 * - 匿名 / 无 uid（[userId] <= 0）→ userId = null；
 * - 用户名空白回退「未知用户」；标题 / 正文 / 理由去首尾空白后存空串（占位文案由 UI 层兜底）；
 * - [timestamp] 原样透传，调用方传 `System.currentTimeMillis()`。
 *
 * 重复举报不去重：与 `ReportDialog` 口径一致——重复举报会再开一单，每条都单独记录。
 */
fun reportHistoryRecordOf(
    tid: Long,
    pid: Long,
    title: String?,
    content: String?,
    username: String?,
    userId: Long?,
    reason: String,
    now: Long,
): ReportHistoryRecord {
    val safeUsername = username?.trim().orEmpty().ifBlank { "未知用户" }
    return ReportHistoryRecord(
        timestamp = now,
        username = safeUsername,
        userId = userId?.takeIf { it > 0L },
        topicId = tid,
        replyId = pid.takeIf { it > 0L },
        title = title?.trim().orEmpty(),
        content = content?.trim().orEmpty(),
        reason = reason.trim(),
    )
}

/**
 * 关键字过滤（纯逻辑，VM 单测可直接调）：大小写不敏感、忽略首尾空白；
 * 命中用户名 / 标题 / 正文 / 理由任一字段即算匹配；空关键字返回全部。
 */
fun matchesReportHistory(record: ReportHistoryRecord, keyword: String): Boolean {
    val kw = keyword.trim().lowercase()
    if (kw.isEmpty()) return true
    return record.username.lowercase().contains(kw) ||
        record.title.lowercase().contains(kw) ||
        record.content.lowercase().contains(kw) ||
        record.reason.lowercase().contains(kw)
}

/** 按时间戳倒序（最新在前）；纯逻辑，便于单测仓库 / VM 列表排序口径。 */
fun List<ReportHistoryRecord>.sortedByTimestampDesc(): List<ReportHistoryRecord> =
    sortedByDescending { it.timestamp }

private val REPORT_DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

/** 标题兜底：去首尾空白；空标题回退占位文案。 */
fun reportHistoryTitleOf(title: String): String {
    val trimmed = title.trim()
    return trimmed.ifBlank { "（无标题主题）" }
}

/** 正文兜底：去首尾空白；空白回退占位文案。仓库层不做 BBCode 渲染 / 截断。 */
fun reportHistoryContentOf(content: String): String {
    val trimmed = content.trim()
    return trimmed.ifBlank { "（该楼层没有正文）" }
}

/**
 * 副标题：相对时间 + 定位位置。
 * - 时间档：刚刚 / N 分钟前 / N 小时前 / 昨天 / N 天前 / yyyy-MM-dd；
 * - 位置：`楼层 #<replyId>`（replyId 非空，replyId 是回复 pid，不是楼层号 lou）；主楼标注「主楼」。
 */
fun reportHistorySubtitleOf(record: ReportHistoryRecord, now: Long): String {
    val timePart = relativeReportTime(record.timestamp, now)
    val locationPart = if (record.replyId != null) {
        "楼层 #${record.replyId}"
    } else {
        "主楼"
    }
    return "$timePart · $locationPart"
}

private fun relativeReportTime(at: Long, now: Long): String {
    val diff = now - at
    if (diff <= 0L) return "刚刚"

    val zone = ZoneId.systemDefault()
    val reportDate = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val days = ChronoUnit.DAYS.between(reportDate, today)

    return when {
        // 同一天：按时分秒档位
        days <= 0L -> when {
            diff < 60_000L -> "刚刚"
            diff < 3_600_000L -> "${diff / 60_000L} 分钟前"
            else -> "${diff / 3_600_000L} 小时前"
        }
        days == 1L -> "昨天"
        days in 2..6L -> "$days 天前"
        else -> reportDate.format(REPORT_DATE_FMT)
    }
}
