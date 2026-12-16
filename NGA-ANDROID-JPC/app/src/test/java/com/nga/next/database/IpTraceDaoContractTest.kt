package com.nga.next.database

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `IpTraceDao` 契约占位测试：用实现同一 interface 的内存 Fake 验证
 * 过滤 / 倒序 / limit 截断 / 容量裁剪 / 按时间清理 / 统计与清空的语义。
 * 纯 JVM 运行，不建 inMemory Room（真实 SQL 由 Room 编译期与集成环境兜底）。
 */
class IpTraceDaoContractTest {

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
    fun `recordsOf 按 uid 过滤 时间倒序 并截断 limit`() = runTest {
        val dao = FakeDao()
        val now = System.currentTimeMillis()
        dao.insert(IpTraceEntity(1, "甲旧", now - 3_000))
        dao.insert(IpTraceEntity(1, "甲新", now - 1_000))
        dao.insert(IpTraceEntity(2, "乙", now - 2_000))

        val list = dao.recordsOf(uid = 1, limit = 1)
        assertEquals(listOf("甲新"), list.map { it.location })
        assertEquals(1, list.size)
    }

    @Test
    fun `records 全表时间倒序`() = runTest {
        val dao = FakeDao()
        val now = System.currentTimeMillis()
        dao.insert(IpTraceEntity(1, "一", now - 3_000))
        dao.insert(IpTraceEntity(2, "二", now - 1_000))
        dao.insert(IpTraceEntity(3, "三", now - 2_000))

        assertEquals(listOf("二", "三", "一"), dao.records(limit = 10).map { it.location })
    }

    @Test
    fun `trimTo 只留最新 N 条`() = runTest {
        val dao = FakeDao()
        val now = System.currentTimeMillis()
        repeat(6) { i ->
            dao.insert(IpTraceEntity(uid = i.toLong(), location = "属地$i", fetchedAt = now - i * 1_000))
        }

        dao.trimTo(maxRows = 3)

        assertEquals(3, dao.count())
        assertEquals(listOf("属地0", "属地1", "属地2"), dao.records(limit = 10).map { it.location })
    }

    @Test
    fun `purgeBefore 删除早于阈值的行并返回条数`() = runTest {
        val dao = FakeDao()
        val now = System.currentTimeMillis()
        dao.insert(IpTraceEntity(1, "旧", now - 2 * 24 * 3_600_000))
        dao.insert(IpTraceEntity(2, "新", now - 1_000))

        val removed = dao.purgeBefore(before = now - 24 * 3_600_000)

        assertEquals(1, removed)
        assertEquals(listOf("新"), dao.records(limit = 10).map { it.location })
    }

    @Test
    fun `count bytes 与 clear 统计清空`() = runTest {
        val dao = FakeDao()
        dao.insert(IpTraceEntity(1, "广西", 1_000))
        dao.insert(IpTraceEntity(1, "北京", 2_000))

        assertEquals(2, dao.count())
        assertEquals("广西北京".length.toLong(), dao.bytes())

        dao.clear()
        assertEquals(0, dao.count())
        assertEquals(0L, dao.bytes())
        assertTrue(dao.records(limit = 10).isEmpty())
    }
}
