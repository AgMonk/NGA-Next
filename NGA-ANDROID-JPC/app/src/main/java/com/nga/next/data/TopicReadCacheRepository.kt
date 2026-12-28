package com.nga.next.data

import com.nga.next.database.TopicReadCache
import com.nga.next.database.TopicReadCacheDao
import com.nga.webapi.model.TopicPage
import kotlinx.serialization.json.Json

/**
 * 正文视图模式（D22）。**必须进缓存主键**：同一主题同一页在不同视图下楼层集合完全不同，
 * 共用 key 会让「只看楼主」把正常视图顶掉。
 */
enum class TopicReadViewMode(val wire: String) {
    NORMAL("normal"),
    AUTHOR("author"),
    ANON("anon"),
    ME("me"),
    REVERSE("reverse"),
    READ_ONLY("read_only"),
}

/** `topic_read_cache.flags` 位含义（D22）。命中缓存时按它还原回复/编辑入口。 */
object TopicReadFlags {
    const val LOCKED = 1
    const val CAN_REPLY = 2
    const val NEED_LOGIN = 4
    const val HIDDEN_FLOOR = 8

    /** 从页面本身能推出来的位；`canReply` / `needLogin` 只有调用方知道，单独传。 */
    fun of(page: TopicPage, canReply: Boolean = false, needLogin: Boolean = false): Int {
        var f = 0
        if ((page.header?.locked ?: 0) != 0) f = f or LOCKED
        if (canReply) f = f or CAN_REPLY
        if (needLogin) f = f or NEED_LOGIN
        // 有楼层缺失（审核/隐藏/已删）时 lou 槽位会留空，UI 要按槽位补占位
        if (page.posts.size < expectedRows(page)) f = f or HIDDEN_FLOOR
        return f
    }

    private fun expectedRows(page: TopicPage): Int {
        if (page.rowsPage <= 0) return page.posts.size
        val totalPages = (page.totalRows + page.rowsPage - 1) / page.rowsPage
        return if (page.page < totalPages) page.rowsPage
        else (page.totalRows - (page.page - 1) * page.rowsPage).coerceIn(0, page.rowsPage)
    }
}

/**
 * 主题正文缓存（`topic_read_cache`，开发计划 §5.8 / D22）。
 *
 * 与通用 [CacheRepository] 分开：正文一条 payload 很大，且要按 `tid + page + 视图` 查询、
 * 按 `tid` 整组失效（发帖/回复后「发完看不到自己帖子」）。
 *
 * 口径：
 * - TTL 2 分钟（相对时长），过期即视为未命中（D14 不做离线可读）；
 * - 单条 payload 超 [MAX_PAYLOAD_BYTES] 不缓存，防止超长页把库吃满；
 * - 未登录/只读统一 `uid = 0`，与登录态严格隔离；
 * - **「只看 TA」的目标用户编进 `view_mode`**（`author#<uid>`），不新增列：表的物理主键仍是
 *   `tid+page+view_mode+anon_key+uid`，但对 AUTHOR 视图而言 `view_mode` 已经唯一确定目标用户。
 *   这样避免为一张 TTL 2 分钟、随时可丢弃的缓存表做 v2→v3 迁移；`authorid` 一旦成为列就得进主键，
 *   SQLite 只能重建表，收益不抵风险（见 §5.8）。
 */
class TopicReadCacheRepository(private val dao: TopicReadCacheDao) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        encodeDefaults = true
    }

    /** 命中且未过期才返回；过期行顺手删掉。 */
    suspend fun load(
        tid: Long,
        page: Int,
        viewMode: TopicReadViewMode,
        anonKey: String = "",
        uid: Long = 0L,
        authorId: Long = 0L,
        now: Long = System.currentTimeMillis(),
    ): TopicPage? {
        val key = viewKey(viewMode, authorId)
        val row = dao.find(tid, page, key, anonKey, uid) ?: return null
        if (row.expiresAt <= now) {
            dao.delete(tid, page, key, anonKey, uid)
            return null
        }
        return runCatching { json.decodeFromString(TopicPage.serializer(), row.payload) }
            .getOrElse {
                // 解析不动说明 schema 变过，当未命中并清掉这一条，别让坏数据一直占着主键
                dao.delete(tid, page, key, anonKey, uid)
                null
            }
    }

    /** 只读 flags（命中缓存时用，不必重解页面）。 */
    suspend fun flags(
        tid: Long,
        page: Int,
        viewMode: TopicReadViewMode,
        anonKey: String = "",
        uid: Long = 0L,
        authorId: Long = 0L,
    ): Int = dao.find(tid, page, viewKey(viewMode, authorId), anonKey, uid)?.flags ?: 0

    /**
     * 写入一页。`ttlMillis` 默认 [DEFAULT_TTL_MILLIS]；
     * payload 超限直接跳过（不报错——缓存失败不该挡住页面展示）。
     */
    suspend fun save(
        tid: Long,
        page: TopicPage,
        viewMode: TopicReadViewMode,
        anonKey: String = "",
        uid: Long = 0L,
        authorId: Long = 0L,
        flags: Int = TopicReadFlags.of(page),
        ttlMillis: Long = DEFAULT_TTL_MILLIS,
        now: Long = System.currentTimeMillis(),
    ) {
        val payload = runCatching { json.encodeToString(TopicPage.serializer(), page) }.getOrNull() ?: return
        if (payload.toByteArray(Charsets.UTF_8).size > MAX_PAYLOAD_BYTES) return
        dao.put(
            TopicReadCache(
                tid = tid,
                page = page.page,
                viewMode = viewKey(viewMode, authorId),
                anonKey = anonKey,
                uid = uid,
                flags = flags,
                payload = payload,
                createdAt = now,
                expiresAt = now + ttlMillis,
            )
        )
    }

    /** 写操作（发帖/回复/编辑/删帖）成功后按 `tid` 整组失效。 */
    suspend fun invalidateTopic(tid: Long) = dao.deleteByTopic(tid)

    suspend fun purgeExpired(now: Long = System.currentTimeMillis()): Int = dao.purgeExpired(now)

    suspend fun clearAll() = dao.clearAll()

    /** 设置页统计：条数与 payload 字节数。 */
    suspend fun count(): Int = dao.count()

    suspend fun usedBytes(): Long = dao.payloadBytes()

    companion object {
        /** §5.8 表 29：正文 2 分钟 + 失效联动。 */
        const val DEFAULT_TTL_MILLIS: Long = 2 * 60 * 1000L

        /** §5.8 容量：单条上限 512 KB。 */
        const val MAX_PAYLOAD_BYTES: Int = 512 * 1024

        /** 缓存主键里的视图部分：`author` 视图把目标 uid 编进 `view_mode`（`author#123`）。 */
        private fun viewKey(viewMode: TopicReadViewMode, authorId: Long): String =
            if (viewMode == TopicReadViewMode.AUTHOR && authorId > 0L) {
                "${viewMode.wire}#$authorId"
            } else {
                viewMode.wire
            }
    }
}
