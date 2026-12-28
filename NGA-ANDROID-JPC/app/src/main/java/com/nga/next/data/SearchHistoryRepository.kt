package com.nga.next.data

import com.nga.next.database.SearchHistoryDao
import com.nga.next.database.SearchHistoryEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** 搜索历史类型：三类共用 `search_history` 一张表，以 type 列隔离。 */
enum class SearchHistoryKind {
    TOPIC,
    FORUM,
    USER,
}

/**
 * 搜索历史仓库：记录 / 观察 / 删除 / 清空。
 *
 * 口径（2026-12-22 用户确认）：
 * - 同一类型同一关键词只保留一条，再次搜索只刷新 `used_at`；
 * - 每类最多保留 [MAX_PER_KIND] 条，超出后裁剪最旧的；
 * - 空白关键词不记录。
 */
interface SearchHistoryRepository {
    fun observe(kind: SearchHistoryKind, limit: Int = MAX_PER_KIND): Flow<List<String>>
    suspend fun record(kind: SearchHistoryKind, keyword: String)
    suspend fun delete(kind: SearchHistoryKind, keyword: String)
    suspend fun clear(kind: SearchHistoryKind)

    companion object {
        const val MAX_PER_KIND = 20
    }
}

class DefaultSearchHistoryRepository(
    private val dao: SearchHistoryDao,
    private val clock: () -> Long = { System.currentTimeMillis() },
) : SearchHistoryRepository {

    override fun observe(kind: SearchHistoryKind, limit: Int): Flow<List<String>> =
        dao.observe(kind.name, limit).map { rows -> rows.map(SearchHistoryEntity::keyword) }

    override suspend fun record(kind: SearchHistoryKind, keyword: String) {
        val kw = keyword.trim()
        if (kw.isEmpty()) return
        dao.upsert(SearchHistoryEntity(type = kind.name, keyword = kw, usedAt = clock()))
        val overflow = dao.overflowKeywords(kind.name, SearchHistoryRepository.MAX_PER_KIND)
        if (overflow.isNotEmpty()) dao.deleteKeywords(kind.name, overflow)
    }

    override suspend fun delete(kind: SearchHistoryKind, keyword: String) {
        dao.delete(kind.name, keyword.trim())
    }

    override suspend fun clear(kind: SearchHistoryKind) {
        dao.clear(kind.name)
    }
}