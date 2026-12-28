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
import java.time.format.DateTimeFormatter

/**
 * 浏览历史仓库（B1.5 / A11）：内存假 DAO 覆盖写入覆盖、倒序、容量裁剪、单条删除、清空；
 * 纯函数 [historySubtitleOf] / [historyTitleOf] 的时间档与兜底文案在这里一并回归。
 * 不引 Robolectric、不建 inMemory Room。
 */
class TopicHistoryRepositoryTest {

    private val zone: ZoneId = ZoneId.systemDefault()
    private val today: LocalDate = LocalDate.now(zone)
    private val dateFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    private fun epochMillis(date: LocalDate, hour: Int = 12): Long =
        date.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    private fun entry(
        at: Long,
        page: Int = 2,
        floor: Int = 0,
        title: String = "测试主题",
    ) = TopicHistoryEntry(
        tid = 1,
        fid = 7,
        title = title,
        forumName = "网事杂谈",
        lastPage = page,
        lastFloor = floor,
        replyCount = 12,
        lastReadAt = at,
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

    // ---------------------------------------------------------------- 副标题时间档

    @Test
    fun `副标题 一分钟内显示刚刚`() {
        val now = epochMillis(today)
        val subtitle = historySubtitleOf(entry(at = now - 30_000L), now)
        assertTrue(subtitle.startsWith("刚刚"))
        assertTrue(subtitle.endsWith("第 2 页"))
    }

    @Test
    fun `副标题 分钟档显示 N 分钟前`() {
        val now = epochMillis(today)
        val subtitle = historySubtitleOf(entry(at = now - 30 * 60_000L), now)
        assertTrue(subtitle.startsWith("30 分钟前"))
    }

    @Test
    fun `副标题 小时档显示 N 小时前`() {
        val now = epochMillis(today)
        val subtitle = historySubtitleOf(entry(at = now - 5 * 3_600_000L), now)
        assertTrue(subtitle.startsWith("5 小时前"))
    }

    @Test
    fun `副标题 昨天显示昨天`() {
        val now = epochMillis(today)
        val yesterday = epochMillis(today.minusDays(1))
        val subtitle = historySubtitleOf(entry(at = yesterday), now)
        assertTrue(subtitle.startsWith("昨天"))
    }

    @Test
    fun `副标题 几天前显示 N 天前`() {
        val now = epochMillis(today)
        val threeDaysAgo = epochMillis(today.minusDays(3))
        val subtitle = historySubtitleOf(entry(at = threeDaysAgo), now)
        assertTrue(subtitle.startsWith("3 天前"))
    }

    @Test
    fun `副标题 一周以上显示日期 yyyy-MM-dd`() {
        val now = epochMillis(today)
        val old = today.minusDays(40)
        val subtitle = historySubtitleOf(entry(at = epochMillis(old)), now)
        assertTrue(subtitle.startsWith(old.format(dateFmt)))
    }

    @Test
    fun `副标题 定位到楼层时拼第 M 楼`() {
        val now = epochMillis(today)
        // 59s 才算「刚刚」；整 60s 归「1 分钟前」（见下一条分钟档用例）
        val subtitle = historySubtitleOf(entry(at = now - 59_000L, page = 3, floor = 18), now)
        assertEquals("刚刚 · 第 3 页 · 第 18 楼", subtitle)
    }

    @Test
    fun `副标题 未定位楼层只显示页码不带楼`() {
        val now = epochMillis(today)
        val subtitle = historySubtitleOf(entry(at = now - 59_000L, page = 2, floor = 0), now)
        assertEquals("刚刚 · 第 2 页", subtitle)
        assertFalse(subtitle.contains("楼"))
    }

    // ---------------------------------------------------------------- 标题兜底

    @Test
    fun `historyTitleOf 空白标题回退占位文案`() {
        assertEquals("（无标题主题）", historyTitleOf(""))
        assertEquals("（无标题主题）", historyTitleOf("   \t\n  "))
    }

    @Test
    fun `historyTitleOf 去掉首尾空白`() {
        assertEquals("标题", historyTitleOf("  标题  "))
    }
}
