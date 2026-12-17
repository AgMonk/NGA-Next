package com.nga.next.data

import com.nga.next.database.IpTraceDao
import com.nga.next.database.IpTraceEntity
import com.nga.webapi.core.NgaApiException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * IP 属地轨迹仓库（B5.4 持久化改造）：内存假 DAO 覆盖 TTL 命中 / 过期重查 / 落库 /
 * 503 与异常不落库 / 非法 uid / 并发二次判重 / records 转秒与倒序 / 容量裁剪。
 * 不引 Robolectric、不建 inMemory Room。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class IpTraceRepositoryTest {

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
    fun `三小时内命中本地轨迹 不发请求`() = runTest {
        val dao = FakeDao()
        val now = System.currentTimeMillis()
        dao.insert(IpTraceEntity(uid = 7, location = "广西", fetchedAt = now - 60_000))
        var calls = 0
        val repo = IpTraceRepository(dao) { calls++; "北京" }

        assertEquals("广西", repo.lookup(7))
        assertEquals("新鲜轨迹直接命中，provider 调用次数为 0", 0, calls)
    }

    @Test
    fun `超过三小时 重新请求`() = runTest {
        val dao = FakeDao()
        val now = System.currentTimeMillis()
        dao.insert(
            IpTraceEntity(uid = 7, location = "广西", fetchedAt = now - IpTraceRepository.TTL_MILLIS - 1_000),
        )
        var calls = 0
        val repo = IpTraceRepository(dao) { calls++; "新属地" }

        assertEquals("新属地", repo.lookup(7))
        assertEquals(1, calls)
    }

    @Test
    fun `查到属地 落库一行 records 可读到`() = runTest {
        val dao = FakeDao()
        val repo = IpTraceRepository(dao) { "广西" }

        assertEquals("广西", repo.lookup(42))
        assertEquals(1, dao.count())

        val records = repo.records(42)
        assertEquals(1, records.size)
        assertEquals("广西", records[0].location)
    }

    @Test
    fun `503 不落库 下次仍会请求`() = runTest {
        val dao = FakeDao()
        var calls = 0
        val repo = IpTraceRepository(dao) {
            calls++
            if (calls == 1) throw NgaApiException.RateLimited() else "北京"
        }

        assertNull(repo.lookup(3))
        assertEquals("限流不落库", 0, dao.count())

        assertEquals("北京", repo.lookup(3))
        assertEquals(2, calls)
        assertEquals(1, dao.count())
    }

    @Test
    fun `空串属地不落库`() = runTest {
        val dao = FakeDao()
        var calls = 0
        val repo = IpTraceRepository(dao) { calls++; "   " }

        assertNull(repo.lookup(5))
        assertEquals(0, dao.count())
    }

    @Test
    fun `无属地 null 不落库`() = runTest {
        val dao = FakeDao()
        var calls = 0
        val repo = IpTraceRepository(dao) { calls++; null }

        assertNull(repo.lookup(6))
        assertEquals(0, dao.count())
    }

    @Test
    fun `非法 uid 不发请求`() = runTest {
        val dao = FakeDao()
        var calls = 0
        val repo = IpTraceRepository(dao) { calls++; "北京" }

        assertNull(repo.lookup(0))
        assertNull(repo.lookup(-1))
        assertEquals(0, calls)
        assertEquals(0, dao.count())
    }

    @Test
    fun `连续两次查询 第二次命中新鲜轨迹 provider 不重复请求`() = runTest {
        val dao = FakeDao()
        var calls = 0
        // provider 模拟生产 wiring：背后是共享 UserRepository 的缓存化 IP 查询；
        // 这里只断言轨迹表这一层在 TTL 内不重复回源。
        val repo = IpTraceRepository(dao) { calls++; "广西" }

        assertEquals("广西", repo.lookup(42))
        assertEquals("广西", repo.lookup(42))

        assertEquals(1, calls)
        assertEquals(1, dao.count())
    }

    @Test
    fun `并发同一 uid 只发一次请求 闸内二次判重`() = runTest {
        val dao = FakeDao()
        var calls = 0
        val repo = IpTraceRepository(dao) {
            calls++
            delay(20)
            "x"
        }

        val results = (1..2).map { async { repo.lookup(99) } }.awaitAll()

        assertEquals(listOf("x", "x"), results)
        assertEquals(1, calls)
        assertEquals(1, dao.count())
    }

    @Test
    fun `普通异常不落库`() = runTest {
        val dao = FakeDao()
        var calls = 0
        val repo = IpTraceRepository(dao) { calls++; error("boom") }

        assertNull(repo.lookup(8))
        assertEquals(0, dao.count())
    }

    @Test
    fun `records 时间戳转秒 且按倒序`() = runTest {
        val dao = FakeDao()
        val now = System.currentTimeMillis()
        dao.insert(IpTraceEntity(uid = 55, location = "旧属地", fetchedAt = now - 60_000))
        dao.insert(IpTraceEntity(uid = 55, location = "新属地", fetchedAt = now - 1_000))
        val repo = IpTraceRepository(dao) { "不该被调用" }

        val records = repo.records(55)
        assertEquals(listOf("新属地", "旧属地"), records.map { it.location })
        val newest = dao.rows.maxByOrNull { it.fetchedAt }!!
        assertEquals(newest.fetchedAt / 1000L, records[0].fetchedAt)
        assertTrue("fetchedAt 单位为秒", records[0].fetchedAt < now / 1000L + 1)
    }

    @Test
    fun `record 不受三小时新鲜度限制 每次调用都追加一行`() = runTest {
        val dao = FakeDao()
        val now = System.currentTimeMillis()
        dao.insert(IpTraceEntity(uid = 7, location = "广西", fetchedAt = now - 120_000))
        val repo = IpTraceRepository(dao) { error("record 不该回源") }

        repo.record(7, "广西", fetchedAt = now - 1_000)
        repo.record(7, "北京", fetchedAt = now)

        assertEquals(3, dao.rows.size)
        assertEquals(listOf("北京", "广西", "广西"), repo.records(7).map { it.location })
    }

    @Test
    fun `records 合并同一分钟同一属地的重复行`() = runTest {
        val dao = FakeDao()
        val minuteBase = 1_700_000_040_000L
        dao.insert(IpTraceEntity(uid = 7, location = "北京", fetchedAt = minuteBase + 1_000))
        dao.insert(IpTraceEntity(uid = 7, location = "北京", fetchedAt = minuteBase + 2_100))
        val repo = IpTraceRepository(dao) { error("不该回源") }

        val records = repo.records(7)

        assertEquals(listOf("北京"), records.map { it.location })
        assertEquals((minuteBase + 2_100) / 1000L, records[0].fetchedAt)
    }

    @Test
    fun `record 开关关闭或属地空白不落库`() = runTest {
        val dao = FakeDao()
        val disabled = IpTraceRepository(dao, tracingEnabled = { false }) { "广西" }
        disabled.record(7, "广西")
        assertEquals(0, dao.count())

        val enabled = IpTraceRepository(dao) { "广西" }
        enabled.record(7, "   ")
        enabled.record(0, "广西")
        assertEquals(0, dao.count())
    }

    @Test
    fun `写入后裁剪到容量上限`() = runTest {
        val dao = FakeDao()
        val now = System.currentTimeMillis()
        repeat(IpTraceRepository.MAX_ROWS) { i ->
            dao.insert(IpTraceEntity(uid = i.toLong(), location = "属地$i", fetchedAt = now - i * 1_000))
        }
        val repo = IpTraceRepository(dao) { "新作者属地" }

        repo.lookup(9999)

        assertEquals(IpTraceRepository.MAX_ROWS, dao.count())
        assertTrue("新写入的轨迹保留", dao.rows.any { it.uid == 9999L })
    }
}
