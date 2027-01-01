package com.nga.next.data

import com.nga.next.database.TopicBookmarkDao
import com.nga.next.database.TopicBookmarkEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/** 楼层书签领域模型（与 Room 实体解耦，VM / 抽屉直接消费）。 */
data class TopicBookmarkEntry(
    val tid: Long,
    val pid: Long,
    /** 楼层号 `lou`；`0` = 楼主。 */
    val lou: Int,
    /** 所在页码（1 起）。 */
    val page: Int,
    /** 主题标题快照。 */
    val title: String,
    /** 楼层摘要快照（原始文本，渲染 / 截断在 UI 层做）。 */
    val summary: String,
    val createdAt: Long,
)

/**
 * 楼层书签仓库（分包 B）。抽接口是为了 VM 状态机可测（与 [TopicHistoryRepository]
 * 同构）：JVM 单测用假实现，不依赖 Room。
 */
interface TopicBookmarkRepository {

    /** 收藏一个楼层：同 `(tid, pid)` 覆盖更新并刷新 `createdAt`；写完裁剪到 [MAX_ENTRIES] 条。 */
    suspend fun add(
        tid: Long,
        pid: Long,
        lou: Int,
        page: Int,
        title: String,
        summary: String,
    )

    /** 单条删除。 */
    suspend fun remove(tid: Long, pid: Long)

    /** 清空全部书签。 */
    suspend fun clear()

    /** 全量书签，按收藏时间倒序。 */
    suspend fun list(): List<TopicBookmarkEntry>

    /** 观察全量书签，按收藏时间倒序。 */
    fun observe(): Flow<List<TopicBookmarkEntry>>
}

class DefaultTopicBookmarkRepository(private val dao: TopicBookmarkDao) : TopicBookmarkRepository {

    override suspend fun add(
        tid: Long,
        pid: Long,
        lou: Int,
        page: Int,
        title: String,
        summary: String,
    ) = addWithTime(
        tid = tid,
        pid = pid,
        lou = lou,
        page = page,
        title = title,
        summary = summary,
        now = System.currentTimeMillis(),
    )

    /** 带时间戳入口（测试可注入固定 `now`）。 */
    suspend fun addWithTime(
        tid: Long,
        pid: Long,
        lou: Int,
        page: Int,
        title: String,
        summary: String,
        now: Long,
    ) {
        dao.upsert(
            TopicBookmarkEntity(
                tid = tid,
                pid = pid,
                lou = lou,
                page = page,
                title = title,
                summary = summary,
                createdAt = now,
            ),
        )
        // 只保留最新 MAX_ENTRIES 条：按最旧先删裁剪超出部分
        val excess = dao.count() - MAX_ENTRIES
        if (excess > 0) {
            dao.oldest(excess).forEach { dao.delete(it.tid, it.pid) }
        }
    }

    override suspend fun remove(tid: Long, pid: Long) = dao.delete(tid, pid)

    override suspend fun clear() = dao.clear()

    override suspend fun list(): List<TopicBookmarkEntry> =
        dao.observe().first().map { it.toEntry() }

    override fun observe(): Flow<List<TopicBookmarkEntry>> =
        dao.observe().map { entities -> entities.map { it.toEntry() } }

    private fun TopicBookmarkEntity.toEntry() = TopicBookmarkEntry(
        tid = tid,
        pid = pid,
        lou = lou,
        page = page,
        title = title,
        summary = summary,
        createdAt = createdAt,
    )

    companion object {
        /** 最多保留最近 100 条楼层书签。 */
        const val MAX_ENTRIES: Int = 100
    }
}

private val BOOKMARK_DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

/** 标题兜底：去首尾空白；空标题回退占位文案。 */
fun bookmarkTitleOf(title: String): String {
    val trimmed = title.trim()
    return trimmed.ifBlank { "（无标题主题）" }
}

/**
 * 副标题：相对时间 + `第 N 页`；定位到具体楼层（`lou > 0`）再拼 `· 第 M 楼`，
 * 口径与主题历史页的位置提示（[historyLocationLabel]）一致。
 *
 * 时间档：刚刚 / N 分钟前 / N 小时前 / 昨天 / N 天前 / yyyy-MM-dd。
 */
fun bookmarkSubtitleOf(entry: TopicBookmarkEntry, now: Long): String {
    val timePart = relativeBookmarkTime(entry.createdAt, now)
    val pagePart = buildString {
        append("第 ").append(entry.page.coerceAtLeast(1)).append(" 页")
        if (entry.lou > 0) {
            append(" · 第 ").append(entry.lou).append(" 楼")
        }
    }
    return "$timePart · $pagePart"
}

/** 摘要兜底：去首尾空白；空白回退占位文案。仓库层不做 BBCode 渲染 / 截断。 */
fun bookmarkSummaryOf(content: String): String {
    val trimmed = content.trim()
    return trimmed.ifBlank { "（本楼没有正文）" }
}

private fun relativeBookmarkTime(at: Long, now: Long): String {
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
        else -> readDate.format(BOOKMARK_DATE_FMT)
    }
}
