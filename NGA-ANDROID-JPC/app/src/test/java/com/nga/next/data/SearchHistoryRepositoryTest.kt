package com.nga.next.data

import com.nga.next.database.SearchHistoryDao
import com.nga.next.database.SearchHistoryEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 搜索历史仓库口径：同类去重刷新时间、三类隔离、每类 20 条裁剪、空白不记录。 */
class SearchHistoryRepositoryTest {

    private class FakeSearchHistoryDao : SearchHistoryDao {
        private val rows = mutableMapOf<Pair<String, String>, SearchHistoryEntity>()
        private val version = MutableStateFlow(0)

        private fun ordered(type: String): List<SearchHistoryEntity> =
            rows.values.filter { it.type == type }.sortedByDescending { it.usedAt }

        override fun observe(type: String, limit: Int): Flow<List<SearchHistoryEntity>> =
            version.map { ordered(type).take(limit) }

        override suspend fun list(type: String): List<SearchHistoryEntity> = ordered(type)

        override suspend fun upsert(entity: SearchHistoryEntity) {
            rows[entity.type to entity.keyword] = entity
            version.value++
        }

        override suspend fun overflowKeywords(type: String, keep: Int): List<String> =
            ordered(type).drop(keep).map { it.keyword }

        override suspend fun deleteKeywords(type: String, keywords: List<String>) {
            keywords.forEach { rows.remove(type to it) }
            version.value++
        }

        override suspend fun delete(type: String, keyword: String) {
            rows.remove(type to keyword)
            version.value++
        }

        override suspend fun clear(type: String) {
            rows.keys.filter { it.first == type }.forEach { rows.remove(it) }
            version.value++
        }

        override suspend fun clearAll() {
            rows.clear()
            version.value++
        }

        override suspend fun count(type: String): Int = ordered(type).size
    }

    @Test
    fun `trim 空白不记录 同类去重 跨类隔离`() = runTest {
        var now = 100L
        val dao = FakeSearchHistoryDao()
        val repo = DefaultSearchHistoryRepository(dao) { now++ }

        repo.record(SearchHistoryKind.TOPIC, "  显卡 ")
        repo.record(SearchHistoryKind.TOPIC, "   ")
        repo.record(SearchHistoryKind.TOPIC, "显卡")
        repo.record(SearchHistoryKind.FORUM, "显卡")
        repo.record(SearchHistoryKind.USER, "39841854")

        assertEquals(1, dao.count(SearchHistoryKind.TOPIC.name))
        assertEquals(1, dao.count(SearchHistoryKind.FORUM.name))
        assertEquals(1, dao.count(SearchHistoryKind.USER.name))
        // 同类再次搜索：刷新 used_at 但不新增；跨类同关键词各留一条
        assertEquals(listOf("显卡"), repo.observe(SearchHistoryKind.TOPIC).first())
        assertEquals(listOf("39841854"), repo.observe(SearchHistoryKind.USER).first())
    }

    @Test
    fun `每类最多保留20条 裁剪最旧记录`() = runTest {
        var now = 1L
        val dao = FakeSearchHistoryDao()
        val repo = DefaultSearchHistoryRepository(dao) { now++ }

        for (i in 1..25) {
            repo.record(SearchHistoryKind.TOPIC, "词$i")
            repo.record(SearchHistoryKind.USER, "用户$i")
        }

        val topics = repo.observe(SearchHistoryKind.TOPIC).first()
        assertEquals(SearchHistoryRepository.MAX_PER_KIND, topics.size)
        assertEquals("词25", topics.first())
        assertEquals("词6", topics.last())
        assertEquals("用户25", repo.observe(SearchHistoryKind.USER).first().first())
        assertEquals(20, dao.count(SearchHistoryKind.USER.name))
    }

    @Test
    fun `删除单条与清空只影响当前类型`() = runTest {
        val dao = FakeSearchHistoryDao()
        val repo = DefaultSearchHistoryRepository(dao) { 1L }
        repo.record(SearchHistoryKind.TOPIC, "a")
        repo.record(SearchHistoryKind.TOPIC, "b")
        repo.record(SearchHistoryKind.FORUM, "a")

        repo.delete(SearchHistoryKind.TOPIC, "a")
        assertTrue(repo.observe(SearchHistoryKind.TOPIC).first().none { it == "a" })
        assertEquals(1, dao.count(SearchHistoryKind.FORUM.name))

        repo.clear(SearchHistoryKind.TOPIC)
        assertTrue(repo.observe(SearchHistoryKind.TOPIC).first().isEmpty())
        assertEquals(listOf("a"), repo.observe(SearchHistoryKind.FORUM).first())
    }
}