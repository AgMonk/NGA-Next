package com.nga.next.data

import com.nga.next.database.IpTraceDao
import com.nga.next.database.IpTraceEntity
import com.nga.next.database.ProfileReportDao
import com.nga.next.database.ProfileReportEntity
import com.nga.next.database.RevealResultDao
import com.nga.next.database.RevealResultEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A24 分析数据管理：内存假 DAO 覆盖 stats 聚合（ip_trace + reveal_result + profile_report）、
 * 三表 clearAll 清空、formatBytes 边界，以及 [IpTraceRepository] 记录开关的门控逻辑。
 *
 * 不引 Robolectric、不建 inMemory Room；门控通过注入 `() -> Boolean` 完成，不依赖 MMKV 初始化。
 */
class AnalyticsDataTest {

    /** 匿名识破结论表假 DAO：只关心 count / bytes / clear，其余方法按空实现。 */
    private class FakeRevealDao(
        private val rows: Int = 0,
        private val bytes: Long = 0L,
    ) : RevealResultDao {
        var cleared = false

        override suspend fun find(tid: Long, anonKey: String, targetUid: Long): RevealResultEntity? = null
        override suspend fun findById(id: Long): RevealResultEntity? = null
        override suspend fun listByTid(tid: Long): List<RevealResultEntity> = emptyList()
        override fun observeAll(): Flow<List<RevealResultEntity>> = flowOf(emptyList())
        override suspend fun listAll(): List<RevealResultEntity> = emptyList()
        override suspend fun listUnfinished(running: String, aborted: String, failed: String): List<RevealResultEntity> = emptyList()
        override suspend fun upsert(entity: RevealResultEntity) = Unit
        override suspend fun delete(id: Long) = Unit
        override suspend fun deleteByUniqueKey(tid: Long, anonKey: String, targetUid: Long) = Unit
        override suspend fun count(): Int = if (cleared) 0 else rows
        override suspend fun bytes(): Long = if (cleared) 0L else bytes
        override suspend fun clear() { cleared = true }
    }

    /** 用户画像报告表假 DAO：只关心 count / bytes / clear。 */
    private class FakeProfileDao(
        private val rows: Int = 0,
        private val bytes: Long = 0L,
    ) : ProfileReportDao {
        var cleared = false

        override suspend fun upsert(entity: ProfileReportEntity): Long = entity.id
        override suspend fun findById(id: Long): ProfileReportEntity? = null
        override fun observeAll(): Flow<List<ProfileReportEntity>> = flowOf(emptyList())
        override suspend fun listAll(): List<ProfileReportEntity> = emptyList()
        override suspend fun listByUid(uid: Long): List<ProfileReportEntity> = emptyList()
        override suspend fun latestIncomplete(): ProfileReportEntity? = null
        override suspend fun delete(id: Long) = Unit
        override suspend fun updateStatus(id: Long, status: String, phase: String, errorMessage: String?, updatedAt: Long) = Unit
        override suspend fun updateProgress(
            id: Long, phase: String, cursorPage: Int, topicsPage: Int, repliesPage: Int,
            topicsTotal: Int?, topicCount: Int, replyCount: Int, recordsJson: String,
            truncated: Boolean, updatedAt: Long,
        ) = Unit
        override suspend fun toggleFavorite(id: Long, favorite: Boolean, updatedAt: Long) = Unit
        override suspend fun pruneNonFavorite(keep: Int): Int = 0
        override suspend fun count(): Int = if (cleared) 0 else rows
        override suspend fun bytes(): Long = if (cleared) 0L else bytes
        override suspend fun clear() { cleared = true }
    }

    private class FakeDao : IpTraceDao {
        val rows = mutableListOf<IpTraceEntity>()

        override suspend fun findFresh(uid: Long, sinceMillis: Long): IpTraceEntity? =
            rows.filter { it.uid == uid && it.fetchedAt >= sinceMillis }
                .maxByOrNull { it.fetchedAt }

        override suspend fun insert(entity: IpTraceEntity) {
            rows.removeAll { it.uid == entity.uid && it.fetchedAt == entity.fetchedAt }
            rows.add(entity)
        }

        override suspend fun recordsOf(uid: Long, limit: Int): List<IpTraceEntity> =
            rows.filter { it.uid == uid }.sortedByDescending { it.fetchedAt }.take(limit)

        override suspend fun records(limit: Int): List<IpTraceEntity> =
            rows.sortedByDescending { it.fetchedAt }.take(limit)

        override suspend fun count(): Int = rows.size

        override suspend fun bytes(): Long = rows.sumOf { it.location.length.toLong() }

        override suspend fun trimTo(maxRows: Int) {
            val keep = rows.sortedByDescending { it.fetchedAt }.take(maxRows)
            rows.clear()
            rows.addAll(keep)
        }

        override suspend fun purgeBefore(before: Long): Int {
            val removed = rows.count { it.fetchedAt < before }
            rows.removeAll { it.fetchedAt < before }
            return removed
        }

        override suspend fun clear() {
            rows.clear()
        }
    }

    @Test
    fun `stats 汇总轨迹条数与文案占用`() = runTest {
        val dao = FakeDao()
        dao.insert(IpTraceEntity(uid = 1, location = "广西", fetchedAt = 1_000))
        dao.insert(IpTraceEntity(uid = 2, location = "北京", fetchedAt = 1_000))
        val manager = AnalyticsDataManager(dao)

        val stats = manager.stats()

        assertEquals(2, stats.ipTraceRows)
        assertEquals(2, stats.totalRows)
        // 字符数口径：广西 2 + 北京 2 = 4（非磁盘字节，见 AnalyticsDataStats 注释）
        assertEquals(4, stats.ipTraceBytes)
        assertEquals(4, stats.totalBytes)
        assertFalse(stats.isEmpty)
    }

    @Test
    fun `空表 stats 为零且 isEmpty`() = runTest {
        val manager = AnalyticsDataManager(FakeDao())

        val stats = manager.stats()

        assertEquals(0, stats.ipTraceRows)
        assertEquals(0, stats.totalRows)
        assertEquals(0L, stats.ipTraceBytes)
        assertEquals(0L, stats.totalBytes)
        assertTrue(stats.isEmpty)
    }

    @Test
    fun `clearAll 清空轨迹表 统计归零`() = runTest {
        val dao = FakeDao()
        dao.insert(IpTraceEntity(uid = 1, location = "广西", fetchedAt = 1_000))
        val manager = AnalyticsDataManager(dao)

        manager.clearAll()

        assertEquals(0, dao.count())
        assertTrue(manager.stats().isEmpty)
    }

    @Test
    fun `stats 汇总三类分析数据表条数与占用`() = runTest {
        val ipDao = FakeDao()
        ipDao.insert(IpTraceEntity(uid = 1, location = "广西", fetchedAt = 1_000))
        val manager = AnalyticsDataManager(
            ipTraceDao = ipDao,
            revealResultDao = FakeRevealDao(rows = 2, bytes = 30L),
            profileReportDao = FakeProfileDao(rows = 1, bytes = 100L),
        )

        val stats = manager.stats()

        assertEquals(1, stats.ipTraceRows)
        assertEquals(2L, stats.ipTraceBytes)
        assertEquals(4, stats.totalRows)
        assertEquals(132L, stats.totalBytes)
        assertFalse(stats.isEmpty)
    }

    @Test
    fun `clearAll 同时清空三张分析数据表`() = runTest {
        val ipDao = FakeDao()
        ipDao.insert(IpTraceEntity(uid = 1, location = "广西", fetchedAt = 1_000))
        val revealDao = FakeRevealDao(rows = 2, bytes = 30L)
        val profileDao = FakeProfileDao(rows = 1, bytes = 100L)
        val manager = AnalyticsDataManager(ipDao, revealDao, profileDao)

        manager.clearAll()

        assertEquals(0, ipDao.count())
        assertTrue(revealDao.cleared)
        assertTrue(profileDao.cleared)
        assertTrue(manager.stats().isEmpty)
    }

    @Test
    fun `formatBytes 边界与单位进位`() {
        assertEquals("0 B", AnalyticsDataManager.formatBytes(0))
        assertEquals("0 B", AnalyticsDataManager.formatBytes(-1))
        assertEquals("5 B", AnalyticsDataManager.formatBytes(5))
        assertEquals("1.0 KB", AnalyticsDataManager.formatBytes(1024))
        assertEquals("1.5 KB", AnalyticsDataManager.formatBytes(1536))
        assertEquals("1.0 MB", AnalyticsDataManager.formatBytes(1024 * 1024))
        assertEquals("2.0 MB", AnalyticsDataManager.formatBytes(2L * 1024 * 1024))
    }

    @Test
    fun `开关关闭 lookup 不请求不落库`() = runTest {
        val dao = FakeDao()
        var calls = 0
        val repo = IpTraceRepository(
            dao = dao,
            provider = { calls++; "北京" },
            tracingEnabled = { false },
        )

        assertNull(repo.lookup(7))
        assertEquals("开关关闭不应回源", 0, calls)
        assertEquals("开关关闭不应落库", 0, dao.count())
    }

    @Test
    fun `开关开启 lookup 正常落库`() = runTest {
        val dao = FakeDao()
        var calls = 0
        val repo = IpTraceRepository(
            dao = dao,
            provider = { calls++; "广西" },
            tracingEnabled = { true },
        )

        assertEquals("广西", repo.lookup(7))
        assertEquals(1, calls)
        assertEquals(1, dao.count())
    }
}
