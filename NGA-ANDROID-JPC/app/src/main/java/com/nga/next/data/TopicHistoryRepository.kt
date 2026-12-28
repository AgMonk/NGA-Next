package com.nga.next.data

import com.nga.next.database.TopicHistoryDao
import com.nga.next.database.TopicHistoryEntity
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/** 浏览历史领域模型（与 Room 实体解耦，VM / 屏幕直接消费）。 */
data class TopicHistoryEntry(
    val tid: Long,
    val fid: Long,
    val title: String,
    val forumName: String?,
    /** 上次读到的页码（1 起）。 */
    val lastPage: Int,
    /** 上次定位到的楼层号 `lou`；`0` = 没定位到具体楼层（只记到页码）。 */
    val lastFloor: Int,
    val replyCount: Int,
    val lastReadAt: Long,
)

/**
 * 主题浏览历史仓库（B1.5 / A11）。抽接口是为了 VM 状态机可测（与 [FollowRepository] /
 * [FavoriteRepository] 同构）：JVM 单测用假实现，不依赖 Room。
 */
interface TopicHistoryRepository {

    /** 记录一次阅读：同 `tid` 覆盖更新；写完裁剪到 [MAX_ENTRIES] 条。 */
    suspend fun record(
        tid: Long,
        fid: Long,
        title: String,
        forumName: String?,
        page: Int,
        floor: Int,
        replyCount: Int,
    )

    /** 取某主题的历史记录（用于恢复上次阅读页）；没有返回 null。 */
    suspend fun resume(tid: Long): TopicHistoryEntry?

    /** 全量历史，按最近阅读时间倒序。 */
    suspend fun list(): List<TopicHistoryEntry>

    /** 单条删除。 */
    suspend fun remove(tid: Long)

    /** 清空全部历史。 */
    suspend fun clear()
}

class DefaultTopicHistoryRepository(private val dao: TopicHistoryDao) : TopicHistoryRepository {

    override suspend fun record(
        tid: Long,
        fid: Long,
        title: String,
        forumName: String?,
        page: Int,
        floor: Int,
        replyCount: Int,
    ) = recordWithTime(
        tid = tid,
        fid = fid,
        title = title,
        forumName = forumName,
        page = page,
        floor = floor,
        replyCount = replyCount,
        now = System.currentTimeMillis(),
    )

    /** 带时间戳入口（测试可注入固定 `now`）。 */
    suspend fun recordWithTime(
        tid: Long,
        fid: Long,
        title: String,
        forumName: String?,
        page: Int,
        floor: Int,
        replyCount: Int,
        now: Long,
    ) {
        dao.upsert(
            TopicHistoryEntity(
                tid = tid,
                fid = fid,
                title = title,
                forumName = forumName,
                lastPage = page,
                lastFloor = floor,
                replyCount = replyCount,
                lastReadAt = now,
            ),
        )
        // 只保留最新 MAX_ENTRIES 条：按最旧先删裁剪超出部分
        val excess = dao.count() - MAX_ENTRIES
        if (excess > 0) {
            dao.oldestIds(excess).forEach { dao.delete(it) }
        }
    }

    override suspend fun resume(tid: Long): TopicHistoryEntry? = dao.find(tid)?.toEntry()

    override suspend fun list(): List<TopicHistoryEntry> =
        dao.observe().first().map { it.toEntry() }

    override suspend fun remove(tid: Long) = dao.delete(tid)

    override suspend fun clear() = dao.clear()

    private fun TopicHistoryEntity.toEntry() = TopicHistoryEntry(
        tid = tid,
        fid = fid,
        title = title,
        forumName = forumName,
        lastPage = lastPage,
        lastFloor = lastFloor,
        replyCount = replyCount,
        lastReadAt = lastReadAt,
    )

    companion object {
        /** 最多保留最近 100 条浏览历史。 */
        const val MAX_ENTRIES: Int = 100
    }
}

private val HISTORY_DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

/**
 * 副标题：相对时间 + 停在的位置。
 * - 时间档：刚刚 / N 分钟前 / N 小时前 / 昨天 / N 天前 / yyyy-MM-dd；
 * - 位置：`第 N 页`；定位到具体楼层（`lastFloor > 0`）再拼 `· 第 M 楼`。
 */
fun historySubtitleOf(entry: TopicHistoryEntry, now: Long): String {
    val timePart = relativeReadTime(entry.lastReadAt, now)
    val pagePart = buildString {
        append("第 ").append(entry.lastPage.coerceAtLeast(1)).append(" 页")
        if (entry.lastFloor > 0) {
            append(" · 第 ").append(entry.lastFloor).append(" 楼")
        }
    }
    return "$timePart · $pagePart"
}

/** 标题兜底：去首尾空白；空标题回退占位文案。 */
fun historyTitleOf(title: String): String {
    val trimmed = title.trim()
    return trimmed.ifBlank { "（无标题主题）" }
}

private fun relativeReadTime(at: Long, now: Long): String {
    val diff = now - at
    if (diff <= 0L) return "刚刚"

    val zone = ZoneId.systemDefault()
    val readDate = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val days = ChronoUnit.DAYS.between(readDate, today)

    return when {
        // 同一天：按时分秒档位
        days <= 0L -> when {
            diff < 60_000L -> "刚刚"
            diff < 3_600_000L -> "${diff / 60_000L} 分钟前"
            else -> "${diff / 3_600_000L} 小时前"
        }
        days == 1L -> "昨天"
        days in 2..6L -> "$days 天前"
        else -> readDate.format(HISTORY_DATE_FMT)
    }
}
