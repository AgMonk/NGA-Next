package com.nga.next.data

import com.nga.next.database.EmojiHistoryDao
import com.nga.next.database.EmojiHistoryEntity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 表情使用历史仓库：内存假 DAO 覆盖「新条目计数 1、重复累计 +1、刷新时间、
 * 最常 / 最近排序、清空」。不引 Robolectric、不建 inMemory Room。
 */
class EmojiHistoryRepositoryTest {

    private class FakeDao : EmojiHistoryDao {
        val rows = LinkedHashMap<String, EmojiHistoryEntity>()

        override suspend fun find(code: String): EmojiHistoryEntity? = rows[code]

        override suspend fun upsert(entity: EmojiHistoryEntity) {
            rows[entity.code] = entity
        }

        override suspend fun listByCount(limit: Int): List<EmojiHistoryEntity> =
            rows.values.sortedWith(
                compareByDescending<EmojiHistoryEntity> { it.useCount }.thenByDescending { it.lastUsed },
            ).take(limit)

        override suspend fun listByTimestamp(limit: Int): List<EmojiHistoryEntity> =
            rows.values.sortedByDescending { it.lastUsed }.take(limit)

        override suspend fun delete(code: String) {
            rows.remove(code)
        }

        override suspend fun clear() {
            rows.clear()
        }

        override suspend fun count(): Int = rows.size
    }

    @Test
    fun `新条目记录一次计数为 1`() = runTest {
        val dao = FakeDao()
        val repo = DefaultEmojiHistoryRepository(dao)

        repo.record(EMOJI_KIND_SMILE, "[s::1]", "[s::1]", "https://img/x.gif")
        val entry = repo.frequent().single()

        assertEquals("[s::1]", entry.code)
        assertEquals(1, entry.useCount)
        assertEquals(EMOJI_KIND_SMILE, entry.kind)
    }

    @Test
    fun `重复记录累计次数并刷新最近使用时间`() = runTest {
        val dao = FakeDao()
        val repo = DefaultEmojiHistoryRepository(dao)

        repo.recordWithTime(EMOJI_KIND_SMILE, "[s::1]", "[s::1]", "u", now = 1000)
        repo.recordWithTime(EMOJI_KIND_SMILE, "[s::1]", "[s::1]", "u", now = 2000)
        repo.recordWithTime(EMOJI_KIND_SMILE, "[s::1]", "[s::1]", "u", now = 3000)

        val entry = repo.frequent().single()
        assertEquals(3, entry.useCount)
        assertEquals(3000L, entry.lastUsed)
    }

    @Test
    fun `最常使用按次数倒序`() = runTest {
        val dao = FakeDao()
        val repo = DefaultEmojiHistoryRepository(dao)

        // a 用 1 次，b 用 3 次，c 用 2 次
        repo.recordWithTime(EMOJI_KIND_SMILE, "a", "a", "u", now = 100)
        repeat(3) { repo.recordWithTime(EMOJI_KIND_SMILE, "b", "b", "u", now = 100) }
        repeat(2) { repo.recordWithTime(EMOJI_KIND_SMILE, "c", "c", "u", now = 100) }

        assertEquals(listOf("b", "c", "a"), repo.frequent().map { it.code })
    }

    @Test
    fun `最近使用按时间倒序`() = runTest {
        val dao = FakeDao()
        val repo = DefaultEmojiHistoryRepository(dao)

        repo.recordWithTime(EMOJI_KIND_IMG, "./mon_a", "[img]./mon_a[/img]", "./mon_a", now = 100)
        repo.recordWithTime(EMOJI_KIND_IMG, "./mon_b", "[img]./mon_b[/img]", "./mon_b", now = 300)
        repo.recordWithTime(EMOJI_KIND_IMG, "./mon_c", "[img]./mon_c[/img]", "./mon_c", now = 200)

        assertEquals(listOf("./mon_b", "./mon_c", "./mon_a"), repo.recent().map { it.code })
    }

    @Test
    fun `清空历史后无条目`() = runTest {
        val dao = FakeDao()
        val repo = DefaultEmojiHistoryRepository(dao)

        repo.record(EMOJI_KIND_SMILE, "[s::1]", "[s::1]", "u")
        repo.clear()

        assertTrue(repo.frequent().isEmpty())
        assertTrue(repo.recent().isEmpty())
    }
}
