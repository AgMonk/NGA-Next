package com.nga.next.data

import com.nga.next.database.TopicHistoryDao
import com.nga.next.database.TopicHistoryEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * 浏览历史仓库（B1.5 / A11）：内存假 DAO 覆盖写入覆盖、倒序、容量裁剪、单条删除、清空、
 * 作者/最后回复者落库与沿用；纯函数 [toTopicSummary] / [matchesKeyword] /
 * [historyLocationLabel] 的口径在这里一并回归。不引 Robolectric、不建 inMemory Room。
 */
class TopicHistoryRepositoryTest {

    private val zone: ZoneId = ZoneId.systemDefault()
    private val today: LocalDate = LocalDate.now(zone)

    private fun epochMillis(date: LocalDate, hour: Int = 12): Long =
        date.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    private fun entry(
        at: Long,
        page: Int = 2,
        floor: Int = 0,
        title: String = "测试主题",
        authorUid: Long = 9527,
        authorName: String = "某作者",
        lastPoster: String = "某回复者",
    ) = TopicHistoryEntry(
        tid = 1,
        fid = 7,
        title = title,
        forumName = "网事杂谈",
        lastPage = page,
        lastFloor = floor,
        replyCount = 12,
        lastReadAt = at,
        authorUid = authorUid,
        authorName = authorName,
        lastPoster = lastPoster,
        postDate = 1_700_000_000L,
    )

    private class FakeHistoryDao : TopicHistoryDao {
        val rows = LinkedHashMap<Long, TopicHistoryEntity>()

        override fun observe(): Flow<List<TopicHistoryEntity>> =
            flowOf(rows.values.sortedByDescending { it.lastReadAt })

        override suspend fun find(tid: Long): TopicHistoryEntity? = rows[tid]

        override suspend fun upsert(entity: TopicHistoryEntity) {
            rows[entity.tid] = entity
        }

        override suspend fun delete(tid: Long) {
            rows.remove(tid)
        }

        override suspend fun clear() {
            rows.clear()
        }

        override suspend fun count(): Int = rows.size

        override suspend fun oldestIds(limit: Int): List<Long> =
            rows.values.sortedBy { it.lastReadAt }.take(limit).map { it.tid }
    }

    // ---------------------------------------------------------------- 仓库读写

    @Test
    fun `record 覆盖同 tid 的旧记录`() = runTest {
        val dao = FakeHistoryDao()
        val repo = DefaultTopicHistoryRepository(dao)
        val now = System.currentTimeMillis()

        repo.recordWithTime(
            tid = 1, fid = 7, title = "旧标题", forumName = "网事杂谈",
            page = 2, floor = 0, replyCount = 3, now = now,
        )
        repo.recordWithTime(
            tid = 1, fid = 7, title = "新标题", forumName = "水区",
            page = 5, floor = 18, replyCount = 12, now = now + 1_000,
        )

        val resumed = repo.resume(1)
        assertEquals("同一 tid 只留最新一行", 1, dao.rows.size)
        assertEquals(5, resumed?.lastPage)
        assertEquals(18, resumed?.lastFloor)
        assertEquals(12, resumed?.replyCount)
        assertEquals("新标题", resumed?.title)
        assertEquals("水区", resumed?.forumName)
    }

    @Test
    fun `list 按最近阅读时间倒序`() = runTest {
        val dao = FakeHistoryDao()
        val repo = DefaultTopicHistoryRepository(dao)
        val base = epochMillis(today)

        repo.recordWithTime(1, 7, "甲", null, 1, 0, 1, now = base)
        repo.recordWithTime(2, 7, "乙", null, 1, 0, 1, now = base + 2_000)
        repo.recordWithTime(3, 7, "丙", null, 1, 0, 1, now = base + 1_000)

        val list = repo.list()
        assertEquals(listOf(2L, 3L, 1L), list.map { it.tid })
    }

    @Test
    fun `record 超过上限裁剪最旧记录只留 100 条`() = runTest {
        val dao = FakeHistoryDao()
        val repo = DefaultTopicHistoryRepository(dao)
        val base = epochMillis(today)

        repeat(DefaultTopicHistoryRepository.MAX_ENTRIES + 1) { i ->
            repo.recordWithTime(
                tid = (i + 1).toLong(), fid = 7, title = "主题${i + 1}", forumName = null,
                page = 1, floor = 0, replyCount = 0, now = base + i * 1_000,
            )
        }

        assertEquals(DefaultTopicHistoryRepository.MAX_ENTRIES, dao.count())
        assertNull("最旧的 tid=1 被裁剪", repo.resume(1))
        assertEquals("最新的 tid=101 保留", 101L, repo.resume(101)?.tid)
    }

    @Test
    fun `remove 按 tid 删除单条记录`() = runTest {
        val dao = FakeHistoryDao()
        val repo = DefaultTopicHistoryRepository(dao)
        val now = epochMillis(today)

        repo.recordWithTime(1, 7, "甲", null, 1, 0, 1, now = now)
        repo.recordWithTime(2, 7, "乙", null, 1, 0, 1, now = now)

        repo.remove(1)

        assertNull(repo.resume(1))
        assertEquals(2L, repo.resume(2)?.tid)
        assertEquals(1, dao.count())
    }

    @Test
    fun `clear 清空全部记录`() = runTest {
        val dao = FakeHistoryDao()
        val repo = DefaultTopicHistoryRepository(dao)
        val now = epochMillis(today)

        repo.recordWithTime(1, 7, "甲", null, 1, 0, 1, now = now)
        repo.recordWithTime(2, 7, "乙", null, 1, 0, 1, now = now)

        repo.clear()

        assertTrue(repo.list().isEmpty())
        assertEquals(0, dao.count())
    }

    // ---------------------------------------------------------------- 作者 / 最后回复者

    @Test
    fun `record 落库作者、最后回复者与发帖时间`() = runTest {
        val dao = FakeHistoryDao()
        val repo = DefaultTopicHistoryRepository(dao)
        val now = epochMillis(today)

        repo.recordWithTime(
            tid = 1, fid = 7, title = "主题", forumName = "网事杂谈",
            page = 2, floor = 5, replyCount = 30, now = now,
            authorUid = 9527, authorName = "楼主甲", lastPoster = "回复者乙", postDate = 1_700_000_000,
        )

        val saved = repo.resume(1)
        assertEquals(9527L, saved?.authorUid)
        assertEquals("楼主甲", saved?.authorName)
        assertEquals("回复者乙", saved?.lastPoster)
        assertEquals(1_700_000_000L, saved?.postDate)
    }

    @Test
    fun `record 缺作者信息时沿用旧记录不清空`() = runTest {
        val dao = FakeHistoryDao()
        val repo = DefaultTopicHistoryRepository(dao)
        val now = epochMillis(today)

        repo.recordWithTime(
            tid = 1, fid = 7, title = "主题", forumName = "网事杂谈",
            page = 2, floor = 0, replyCount = 30, now = now,
            authorUid = 9527, authorName = "楼主甲", lastPoster = "回复者乙", postDate = 1_700_000_000,
        )
        // 第二次回包没带 __T（缓存命中 / 错误页）：不能把已记好的作者抹成空
        repo.recordWithTime(
            tid = 1, fid = 7, title = "主题", forumName = "网事杂谈",
            page = 3, floor = 0, replyCount = 31, now = now + 1_000,
        )

        val saved = repo.resume(1)
        assertEquals(3, saved?.lastPage)
        assertEquals(9527L, saved?.authorUid)
        assertEquals("楼主甲", saved?.authorName)
        assertEquals("回复者乙", saved?.lastPoster)
        assertEquals(1_700_000_000L, saved?.postDate)
    }

    @Test
    fun `toTopicSummary 落位主题列表行的字段`() {
        val entry = entry(at = epochMillis(today), page = 3, floor = 18)

        val topic = entry.toTopicSummary()

        assertEquals(1L, topic.tid)
        assertEquals(7L, topic.fid)
        assertEquals("测试主题", topic.subject)
        assertEquals("某作者", topic.author)
        assertEquals("9527", topic.authorid)
        assertEquals("某回复者", topic.lastposter)
        assertEquals(12, topic.replies)
        assertEquals(1_700_000_000L, topic.postdate)
        // 标题右侧显示版面名（主题列表里这一位是合集名）
        assertEquals("网事杂谈", topic.parentName)
    }

    @Test
    fun `toTopicSummary 的 lastpost 是我浏览该帖的时间`() {
        val readAt = 1_766_000_000_000L // 毫秒
        val topic = entry(at = readAt).toTopicSummary()

        assertEquals("毫秒换成秒", readAt / 1000, topic.lastpost)
        assertEquals(readAt / 1000, entry(at = readAt).browseAtSeconds())
    }

    @Test
    fun `toTopicSummary 无版面名时不带 parent`() {
        val topic = entry(at = epochMillis(today)).copy(forumName = null).toTopicSummary()
        assertNull(topic.parent)
        assertNull(topic.parentName)
    }

    @Test
    fun `toTopicSummary 旧记录无发帖时间时 postdate 为 0`() {
        val topic = entry(at = epochMillis(today)).copy(postDate = 0).toTopicSummary()
        assertEquals(0L, topic.postdate)
    }

    // ---------------------------------------------------------------- 位置提示

    @Test
    fun `位置提示 只到页码`() {
        assertEquals("上次读到 第 2 页", historyLocationLabel(entry(at = 0, page = 2, floor = 0)))
    }

    @Test
    fun `位置提示 定位到楼层再拼第 M 楼`() {
        assertEquals("上次读到 第 3 页 · 第 18 楼", historyLocationLabel(entry(at = 0, page = 3, floor = 18)))
    }

    // ---------------------------------------------------------------- 关键字匹配

    @Test
    fun `关键字命中标题`() {
        assertTrue(entry(at = 0, title = "原神 7.3 版本前瞻").matchesKeyword("原神"))
    }

    @Test
    fun `关键字命中作者用户名`() {
        assertTrue(entry(at = 0, title = "无关标题", authorName = "张三丰").matchesKeyword("三丰"))
    }

    @Test
    fun `关键字忽略大小写且去首尾空白`() {
        assertTrue(entry(at = 0, title = "Steam Deck 体验").matchesKeyword("  steam "))
    }

    @Test
    fun `空关键字视为全部匹配`() {
        assertTrue(entry(at = 0).matchesKeyword(""))
        assertTrue(entry(at = 0).matchesKeyword("   "))
    }

    @Test
    fun `都不命中时返回 false`() {
        assertFalse(entry(at = 0, title = "甲", authorName = "乙").matchesKeyword("丙"))
    }

    @Test
    fun `旧记录没有作者仍可按标题搜到`() {
        val legacy = entry(at = 0, title = "旧记录标题").copy(authorName = "")
        assertTrue(legacy.matchesKeyword("旧记录"))
        assertFalse(legacy.matchesKeyword("某作者"))
    }

    // ---------------------------------------------------------------- 作者名可点

    @Test
    fun `记到作者 uid 的行作者名可点`() {
        assertTrue(entry(at = 0).copy(authorUid = 9527).canOpenAuthor)
    }

    @Test
    fun `作者 uid 缺失或为 0 的行作者名不可点`() {
        assertFalse(entry(at = 0).copy(authorUid = 0).canOpenAuthor)
        assertFalse(entry(at = 0).copy(authorUid = -1).canOpenAuthor)
    }
}
