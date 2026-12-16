package com.nga.next.data

import com.nga.next.database.EmojiHistoryDao
import com.nga.next.database.EmojiHistoryEntity

/** 表情类型：官方 `[s:...]` 表情。 */
const val EMOJI_KIND_SMILE = "smile"

/** 表情类型：第三方附件表情（`[img]...[/img]`）。 */
const val EMOJI_KIND_IMG = "img"

/** 历史分组最多展示的条数（对齐旧 App 默认 20）。 */
const val HISTORY_LIMIT: Int = 20

/** 表情使用历史领域模型（与 Room 实体解耦，面板直接消费）。 */
data class EmojiHistoryEntry(
    /** 主键：官方表情码 / 第三方附件相对路径。 */
    val code: String,
    /** [EMOJI_KIND_SMILE] / [EMOJI_KIND_IMG]。 */
    val kind: String,
    /** 可直接插入正文的完整 BBCode 串。 */
    val snippet: String,
    /** 网格渲染用地址（官方查表 URL；第三方附件相对路径）。 */
    val renderUrl: String,
    /** 累计使用次数。 */
    val useCount: Int,
    /** 最近一次使用时间戳。 */
    val lastUsed: Long,
)

/**
 * 表情使用历史仓库（对齐旧 App `EmojiHistory` / `EmojiHistoryDao`）。
 *
 * 抽接口是为了 VM / 面板可测（与 [TopicBookmarkRepository] 同构）：JVM 单测用假实现，
 * 不依赖 Room。只记使用次数与最近使用时间，不做服务端同步。
 */
interface EmojiHistoryRepository {

    /** 记录一次使用：已有条目次数 +1、刷新最近使用时间；新条目次数记 1。 */
    suspend fun record(kind: String, code: String, snippet: String, renderUrl: String)

    /** 最常使用：按次数倒序，最多 [limit] 条。 */
    suspend fun frequent(limit: Int = HISTORY_LIMIT): List<EmojiHistoryEntry>

    /** 最近使用：按时间倒序，最多 [limit] 条。 */
    suspend fun recent(limit: Int = HISTORY_LIMIT): List<EmojiHistoryEntry>

    /** 清空历史。 */
    suspend fun clear()
}

class DefaultEmojiHistoryRepository(private val dao: EmojiHistoryDao) : EmojiHistoryRepository {

    override suspend fun record(kind: String, code: String, snippet: String, renderUrl: String) =
        recordWithTime(kind, code, snippet, renderUrl, now = System.currentTimeMillis())

    /** 带时间戳入口（测试可注入固定 `now`）。 */
    suspend fun recordWithTime(
        kind: String,
        code: String,
        snippet: String,
        renderUrl: String,
        now: Long,
    ) {
        val existing = dao.find(code)
        val nextCount = (existing?.useCount ?: 0) + 1
        dao.upsert(
            EmojiHistoryEntity(
                code = code,
                kind = kind,
                insertSnippet = snippet,
                renderUrl = renderUrl,
                useCount = nextCount,
                lastUsed = now,
            ),
        )
    }

    override suspend fun frequent(limit: Int): List<EmojiHistoryEntry> =
        dao.listByCount(limit).map { it.toEntry() }

    override suspend fun recent(limit: Int): List<EmojiHistoryEntry> =
        dao.listByTimestamp(limit).map { it.toEntry() }

    override suspend fun clear() = dao.clear()

    private fun EmojiHistoryEntity.toEntry() = EmojiHistoryEntry(
        code = code,
        kind = kind,
        snippet = insertSnippet,
        renderUrl = renderUrl,
        useCount = useCount,
        lastUsed = lastUsed,
    )

}

/** 历史分组在面板最前的两个标签；空分组由面板自行隐藏。 */
const val EMOJI_GROUP_FREQUENT = "最常使用"
const val EMOJI_GROUP_RECENT = "最近使用"
