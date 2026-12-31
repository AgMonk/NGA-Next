package com.nga.next.data

import com.nga.next.database.TopicHistoryDao
import com.nga.next.database.TopicHistoryEntity
import com.nga.webapi.model.TopicSummary
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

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
    /** 主题作者 uid（`__T.authorid`）；`0` = 未知（v14 之前的旧记录，或匿名主题）。 */
    val authorUid: Long = 0,
    /** 主题作者用户名（`__T.author`）；空串 = 未知。历史页关键字搜索也匹配这位。 */
    val authorName: String = "",
    /** 最后回复者用户名（`__T.lastposter`）；空串 = 未记录。 */
    val lastPoster: String = "",
    /** 主题发帖时间（秒，`__T.postdate`）；`0` = 未记录（旧记录，行内不显示发帖时间）。 */
    val postDate: Long = 0,
)

/**
 * 主题浏览历史仓库（B1.5 / A11）。抽接口是为了 VM 状态机可测（与 [FollowRepository] /
 * [FavoriteRepository] 同构）：JVM 单测用假实现，不依赖 Room。
 */
interface TopicHistoryRepository {

    /**
     * 记录一次阅读：同 `tid` 覆盖更新；写完裁剪到 [MAX_ENTRIES] 条。
     *
     * [authorUid] / [authorName] / [lastPoster] / [postDate] 取自主题头 `__T`，
     * 回包缺字段时传 0 / 空串，仓库会沿用旧记录里的值（不把已记好的作者抹掉）。
     */
    suspend fun record(
        tid: Long,
        fid: Long,
        title: String,
        forumName: String?,
        page: Int,
        floor: Int,
        replyCount: Int,
        authorUid: Long = 0,
        authorName: String = "",
        lastPoster: String = "",
        postDate: Long = 0,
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
        authorUid: Long,
        authorName: String,
        lastPoster: String,
        postDate: Long,
    ) = recordWithTime(
        tid = tid,
        fid = fid,
        title = title,
        forumName = forumName,
        page = page,
        floor = floor,
        replyCount = replyCount,
        now = System.currentTimeMillis(),
        authorUid = authorUid,
        authorName = authorName,
        lastPoster = lastPoster,
        postDate = postDate,
    )

    /**
     * 带时间戳入口（测试可注入固定 `now`）。
     *
     * 作者 / 最后回复者 / 发帖时间这三列是「尽力而为」的附加信息：本次回包没带（缓存命中、
     * 错误页、旧版本写入）时沿用同 tid 旧行里的值，否则 REPLACE 会把已经记好的作者清空。
     */
    suspend fun recordWithTime(
        tid: Long,
        fid: Long,
        title: String,
        forumName: String?,
        page: Int,
        floor: Int,
        replyCount: Int,
        now: Long,
        authorUid: Long = 0,
        authorName: String = "",
        lastPoster: String = "",
        postDate: Long = 0,
    ) {
        val previous = if (authorUid <= 0 || authorName.isBlank() || lastPoster.isBlank() || postDate <= 0) {
            dao.find(tid)
        } else {
            null
        }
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
                authorUid = authorUid.takeIf { it > 0 } ?: previous?.authorUid ?: 0,
                authorName = authorName.ifBlank { previous?.authorName ?: "" },
                lastPoster = lastPoster.ifBlank { previous?.lastPoster ?: "" },
                postDate = postDate.takeIf { it > 0 } ?: previous?.postDate ?: 0,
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
        authorUid = authorUid,
        authorName = authorName,
        lastPoster = lastPoster,
        postDate = postDate,
    )

    companion object {
        /** 最多保留最近 100 条浏览历史。 */
        const val MAX_ENTRIES: Int = 100
    }
}

/** 行内时间槽位用的「我浏览该帖的时间」：库里是毫秒，行组件（[TopicSummary]）吃秒。 */
fun TopicHistoryEntry.browseAtSeconds(): Long = lastReadAt / 1000

/**
 * 把本地历史记录投影成主题列表行的数据形状（`ui/forum/TopicRow` 的入参）。
 *
 * 字段落位（对齐主题列表页的观感）：
 * - `subject` ← 标题；`author` / `authorid` ← 作者名 / 作者 uid；
 * - `lastposter` + `replies` ← 最后回复者与回复数（行内「最后回复者(N)」）；
 * - `postdate` ← 主题发帖时间（行内左侧时间；旧记录为 0 时行组件不渲染）；
 * - `lastpost` ← **我浏览该帖的时间**（行内右侧时间，历史页显式标注「浏览」）；
 * - `parent[2]` ← 版面名（主题列表里这一位是合集名，历史页用版面名替代，位置一致）。
 */
fun TopicHistoryEntry.toTopicSummary(): TopicSummary = TopicSummary(
    tid = tid,
    fid = fid,
    subject = title,
    author = authorName,
    authorid = authorUid.toString(),
    replies = replyCount,
    postdate = postDate,
    lastpost = browseAtSeconds(),
    lastposter = lastPoster,
    parent = forumName?.takeIf { it.isNotBlank() }?.let { name ->
        buildJsonObject { put("2", JsonPrimitive(name)) }
    },
)

/** 关键字匹配：标题或作者用户名（去首尾空白、忽略大小写）；空白关键字视为全部匹配。 */
fun TopicHistoryEntry.matchesKeyword(keyword: String): Boolean {
    val kw = keyword.trim()
    if (kw.isEmpty()) return true
    return title.contains(kw, ignoreCase = true) || authorName.contains(kw, ignoreCase = true)
}

/**
 * 行内作者名能不能点：历史行点作者名进用户中心，只有记到了作者 uid 的记录才有目标页。
 *
 * 迁移前的老记录（`author_uid` 默认 0）和没拿到 `__T` 的帖子一律不可点，避免跳进空用户页。
 */
val TopicHistoryEntry.canOpenAuthor: Boolean get() = authorUid > 0L

/** 行尾提示：上次读到的位置（`上次读到 第 N 页` / 再加 `· 第 M 楼`）。 */fun historyLocationLabel(entry: TopicHistoryEntry): String = buildString {
    append("上次读到 第 ").append(entry.lastPage.coerceAtLeast(1)).append(" 页")
    if (entry.lastFloor > 0) {
        append(" · 第 ").append(entry.lastFloor).append(" 楼")
    }
}
