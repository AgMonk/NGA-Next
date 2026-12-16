package com.nga.next.data

import com.nga.next.database.TopicBookmarkDao
import com.nga.next.database.TopicBookmarkEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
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
 * 楼层书签仓库（分包 B）：内存假 DAO 覆盖写入覆盖、倒序、容量裁剪、单条删除、清空；
 * 纯函数 [bookmarkSubtitleOf] / [bookmarkTitleOf] / [bookmarkSummaryOf] 的时间档与兜底文案
 * 在这里一并回归。不引 Robolectric、不建 inMemory Room。
 */
class TopicBookmarkRepositoryTest {

    private val zone: ZoneId = ZoneId.systemDefault()
    private val today: LocalDate = LocalDate.now(zone)
    private val dateFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    private fun epochMillis(date: LocalDate, hour: Int = 12): Long =
        date.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    private fun entry(
        at: Long,
        page: Int = 2,
        lou: Int = 0,
        title: String = "测试主题",
        summary: String = "正文摘要",
    ) = TopicBookmarkEntry(
        tid = 1,
        pid = 100,
        lou = lou,
        page = page,
        title = title,
        summary = summary,
        createdAt = at,
    )

    private class FakeBookmarkDao : TopicBookmarkDao {
        val rows = LinkedHashMap<Pair<Long, Long>, TopicBookmarkEntity>()

        override fun observe(): Flow<List<TopicBookmarkEntity>> =
            flowOf(rows.values.sortedByDescending { it.createdAt })

        override fun listByTopic(tid: Long): Flow<List<TopicBookmarkEntity>> =
            flowOf(rows.values.filter { it.tid == tid }.sortedByDescending { it.createdAt })

        override suspend fun find(tid: Long, pid: Long): TopicBookmarkEntity? = rows[tid to pid]

        override suspend fun upsert(entity: TopicBookmarkEntity) {
            rows[entity.tid to entity.pid] = entity
        }

        override suspend fun delete(tid: Long, pid: Long) {
            rows.remove(tid to pid)
        }

        override suspend fun clear() {
            rows.clear()
        }

        override suspend fun count(): Int = rows.size

        override suspend fun oldest(limit: Int): List<TopicBookmarkEntity> =
            rows.values.sortedBy { it.createdAt }.take(limit)
    }

    // ---------------------------------------------------------------- 仓库读写

    @Test
    fun `add 覆盖同 tid+pid 的旧记录并刷新快照`() = runTest {
        val dao = FakeBookmarkDao()
        val repo = DefaultTopicBookmarkRepository(dao)
        val now = System.currentTimeMillis()

        repo.addWithTime(
            tid = 1, pid = 100, lou = 0, page = 2,
            title = "旧标题", summary = "旧摘要", now = now,
        )
        repo.addWithTime(
            tid = 1, pid = 100, lou = 18, page = 5,
            title = "新标题", summary = "新摘要", now = now + 1_000,
        )

        assertEquals("同一 tid+pid 只留最新一行", 1, dao.rows.size)
        val saved = repo.list().single()
        assertEquals(5, saved.page)
        assertEquals(18, saved.lou)
        assertEquals("新标题", saved.title)
        assertEquals("新摘要", saved.summary)
        assertEquals(now + 1_000, saved.createdAt)
    }

    @Test
    fun `list 按收藏时间倒序`() = runTest {
        val dao = FakeBookmarkDao()
        val repo = DefaultTopicBookmarkRepository(dao)
        val base = epochMillis(today)

        repo.addWithTime(tid = 1, pid = 101, lou = 3, page = 1, title = "甲", summary = "s", now = base)
        repo.addWithTime(tid = 1, pid = 102, lou = 9, page = 1, title = "乙", summary = "s", now = base + 2_000)
        repo.addWithTime(tid = 1, pid = 103, lou = 5, page = 1, title = "丙", summary = "s", now = base + 1_000)

        val list = repo.list()
        assertEquals(listOf(102L, 103L, 101L), list.map { it.pid })
    }

    @Test
    fun `listByTopic 只返回指定主题且按时间倒序`() = runTest {
        val dao = FakeBookmarkDao()
        val repo = DefaultTopicBookmarkRepository(dao)
        val base = epochMillis(today)

        repo.addWithTime(tid = 1, pid = 101, lou = 3, page = 1, title = "甲", summary = "s", now = base)
        repo.addWithTime(tid = 2, pid = 201, lou = 3, page = 1, title = "乙", summary = "s", now = base + 1_000)

        val topicOne = dao.listByTopic(1).first()
        assertEquals(listOf(101L), topicOne.map { it.pid })
    }

    @Test
    fun `add 超过上限裁剪最旧记录只留 100 条`() = runTest {
        val dao = FakeBookmarkDao()
        val repo = DefaultTopicBookmarkRepository(dao)
        val base = epochMillis(today)

        repeat(DefaultTopicBookmarkRepository.MAX_ENTRIES + 1) { i ->
            repo.addWithTime(
                tid = (i + 1).toLong(), pid = 90_000L + i,
                lou = 1, page = 1, title = "主题${i + 1}", summary = "s",
                now = base + i * 1_000,
            )
        }

        assertEquals(DefaultTopicBookmarkRepository.MAX_ENTRIES, dao.count())
        assertNull("最旧的 tid=1 被裁剪", dao.find(1, 90_000L))
        assertEquals("最新的 tid=101 保留", 101L, dao.find(101, 90_100L)?.tid)
    }

    @Test
    fun `remove 按 tid+pid 删除单条记录`() = runTest {
        val dao = FakeBookmarkDao()
        val repo = DefaultTopicBookmarkRepository(dao)
        val now = epochMillis(today)

        repo.addWithTime(tid = 1, pid = 101, lou = 3, page = 1, title = "甲", summary = "s", now = now)
        repo.addWithTime(tid = 1, pid = 102, lou = 9, page = 1, title = "乙", summary = "s", now = now)

        repo.remove(1, 101)

        assertNull(dao.find(1, 101))
        assertEquals(102L, dao.find(1, 102)?.pid)
        assertEquals(1, dao.count())
    }

    @Test
    fun `clear 清空全部记录`() = runTest {
        val dao = FakeBookmarkDao()
        val repo = DefaultTopicBookmarkRepository(dao)
        val now = epochMillis(today)

        repo.addWithTime(tid = 1, pid = 101, lou = 3, page = 1, title = "甲", summary = "s", now = now)
        repo.addWithTime(tid = 1, pid = 102, lou = 9, page = 1, title = "乙", summary = "s", now = now)

        repo.clear()

        assertTrue(repo.list().isEmpty())
        assertEquals(0, dao.count())
    }

    // ---------------------------------------------------------------- 副标题时间档

    @Test
    fun `副标题 一分钟内显示刚刚`() {
        val now = epochMillis(today)
        val subtitle = bookmarkSubtitleOf(entry(at = now - 30_000L), now)
        assertTrue(subtitle.startsWith("刚刚"))
        assertTrue(subtitle.endsWith("第 2 页"))
    }

    @Test
    fun `副标题 分钟档显示 N 分钟前`() {
        val now = epochMillis(today)
        val subtitle = bookmarkSubtitleOf(entry(at = now - 30 * 60_000L), now)
        assertTrue(subtitle.startsWith("30 分钟前"))
    }

    @Test
    fun `副标题 小时档显示 N 小时前`() {
        val now = epochMillis(today)
        val subtitle = bookmarkSubtitleOf(entry(at = now - 5 * 3_600_000L), now)
        assertTrue(subtitle.startsWith("5 小时前"))
    }

    @Test
    fun `副标题 昨天显示昨天`() {
        val now = epochMillis(today)
        val yesterday = epochMillis(today.minusDays(1))
        val subtitle = bookmarkSubtitleOf(entry(at = yesterday), now)
        assertTrue(subtitle.startsWith("昨天"))
    }

    @Test
    fun `副标题 几天前显示 N 天前`() {
        val now = epochMillis(today)
        val threeDaysAgo = epochMillis(today.minusDays(3))
        val subtitle = bookmarkSubtitleOf(entry(at = threeDaysAgo), now)
        assertTrue(subtitle.startsWith("3 天前"))
    }

    @Test
    fun `副标题 一周以上显示日期 yyyy-MM-dd`() {
        val now = epochMillis(today)
        val old = today.minusDays(40)
        val subtitle = bookmarkSubtitleOf(entry(at = epochMillis(old)), now)
        assertTrue(subtitle.startsWith(old.format(dateFmt)))
    }

    @Test
    fun `副标题 定位到楼层时拼第 M 楼`() {
        val now = epochMillis(today)
        // 59s 才算「刚刚」；整 60s 归「1 分钟前」（见下一条分钟档用例）
        val subtitle = bookmarkSubtitleOf(entry(at = now - 59_000L, page = 3, lou = 18), now)
        assertEquals("刚刚 · 第 3 页 · 第 18 楼", subtitle)
    }

    @Test
    fun `副标题 楼主只显示页码不带楼`() {
        val now = epochMillis(today)
        val subtitle = bookmarkSubtitleOf(entry(at = now - 59_000L, page = 2, lou = 0), now)
        assertEquals("刚刚 · 第 2 页", subtitle)
        assertFalse(subtitle.contains("楼"))
    }

    // ---------------------------------------------------------------- 标题兜底

    @Test
    fun `bookmarkTitleOf 空白标题回退占位文案`() {
        assertEquals("（无标题主题）", bookmarkTitleOf(""))
        assertEquals("（无标题主题）", bookmarkTitleOf("   \t\n  "))
    }

    @Test
    fun `bookmarkTitleOf 去掉首尾空白`() {
        assertEquals("标题", bookmarkTitleOf("  标题  "))
    }

    // ---------------------------------------------------------------- 摘要兜底

    @Test
    fun `bookmarkSummaryOf 空白摘要回退占位文案`() {
        assertEquals("（本楼没有正文）", bookmarkSummaryOf(""))
        assertEquals("（本楼没有正文）", bookmarkSummaryOf("   \t\n  "))
    }

    @Test
    fun `bookmarkSummaryOf 去掉首尾空白`() {
        assertEquals("正文", bookmarkSummaryOf("  正文  "))
    }
}
