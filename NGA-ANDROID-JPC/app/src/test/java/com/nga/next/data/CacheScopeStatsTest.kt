package com.nga.next.data

import com.nga.next.database.AccountDao
import com.nga.next.database.AccountEntity
import com.nga.next.database.CacheEntry
import com.nga.next.database.CacheEntryDao
import com.nga.next.database.TopicReadCache
import com.nga.next.database.TopicReadCacheDao
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 按 scope 统计 / 清理（设置页缓存清单分区口径）：
 * - [CacheRepository.countByScope] / [CacheRepository.bytesByScope] / [CacheRepository.clearScope]
 *   只作用于指定 scope；
 * - [StorageRepository] 的「通用缓存」行数字 = 总数字 − user scope，user 分区单独成行，不算两遍。
 */
class CacheScopeStatsTest {

    private class FakeCacheDao : CacheEntryDao {
        val rows = LinkedHashMap<String, CacheEntry>()

        private fun key(key: String, uid: Long) = "$key#$uid"

        override suspend fun find(key: String, uid: Long): CacheEntry? = rows[key(key, uid)]

        override fun observeCount(): Flow<Int> = flowOf(rows.size)

        override suspend fun count(): Int = rows.size

        override suspend fun payloadBytes(): Long =
            rows.values.sumOf { it.payload.toByteArray(Charsets.UTF_8).size.toLong() }

        override suspend fun countByScope(scope: String): Int =
            rows.values.count { it.scope == scope }

        override suspend fun payloadBytesByScope(scope: String): Long =
            rows.values.filter { it.scope == scope }
                .sumOf { it.payload.toByteArray(Charsets.UTF_8).size.toLong() }

        override suspend fun clearScope(scope: String) {
            rows.values.removeIf { it.scope == scope }
        }

        override suspend fun clearExceptScope(scope: String) {
            rows.values.removeIf { it.scope != scope }
        }

        override suspend fun put(entry: CacheEntry) {
            rows[key(entry.key, entry.uid)] = entry
        }

        override suspend fun invalidate(key: String, uid: Long) {
            rows.remove(key(key, uid))
        }

        override suspend fun purgeExpired(now: Long): Int {
            val expired = rows.values.count { it.expiresAt <= now }
            rows.values.removeIf { it.expiresAt <= now }
            return expired
        }

        override suspend fun clearAll() {
            rows.clear()
        }
    }

    private class FakeTopicReadCacheDao : TopicReadCacheDao {
        override suspend fun find(
            tid: Long,
            page: Int,
            viewMode: String,
            anonKey: String,
            uid: Long,
        ): TopicReadCache? = null

        override suspend fun put(entry: TopicReadCache) = Unit

        override suspend fun delete(
            tid: Long,
            page: Int,
            viewMode: String,
            anonKey: String,
            uid: Long,
        ) = Unit

        override suspend fun deleteByTopic(tid: Long) = Unit

        override suspend fun count(): Int = 0

        override suspend fun payloadBytes(): Long = 0L

        override suspend fun purgeExpired(now: Long): Int = 0

        override suspend fun clearAll() = Unit
    }

    /** 记录所有写操作调用，用于钉住「clearAll 绝不触碰账号表」这条边界。 */
    private class FakeAccountDao(seedCount: Int) : AccountDao {
        var count: Int = seedCount
            private set
        /** 被调用过的写方法名（delete / upsert / activate / touch / updateUname）。 */
        val writeCalls = mutableListOf<String>()

        override fun observeAll(): Flow<List<AccountEntity>> = flowOf(emptyList())
        override fun observeActive(): Flow<AccountEntity?> = flowOf(null)
        override suspend fun active() = null
        override suspend fun find(uid: Long) = null
        override suspend fun allOnce(): List<AccountEntity> = emptyList()
        override suspend fun updateUname(uid: Long, uname: String) { writeCalls += "updateUname" }
        override suspend fun upsert(account: AccountEntity) { writeCalls += "upsert" }
        override suspend fun activate(uid: Long) { writeCalls += "activate" }
        override suspend fun count(): Int = count
        override suspend fun touch(uid: Long, at: Long) { writeCalls += "touch" }
        override suspend fun delete(uid: Long) {
            writeCalls += "delete"
            count--
        }
    }

    /** 绕过 Context / 图片目录 / 数据库文件探测，只验证缓存分区统计。 */
    private class TestStorage(
        cacheRepository: CacheRepository,
        accountDao: AccountDao = FakeAccountDao(0),
    ) : StorageRepository(
        null,
        cacheRepository,
        TopicReadCacheRepository(FakeTopicReadCacheDao()),
        accountDao,
        {},
    ) {
        override fun imageCacheBytes(): Long = 0L
        override fun databaseBytes(): Long = 0L
    }

    private suspend fun seed(cache: CacheRepository) {
        // 通用缓存两条：10 + 20 字节
        cache.put("forum_index", "forum", "x".repeat(10), 1_000)
        cache.put("mission", "forum", "y".repeat(20), 1_000)
        // user 分区两条：30 + 40 字节
        cache.put("123456", "user", "z".repeat(30), 1_000)
        cache.put("name:123456", "user", "w".repeat(40), 1_000)
    }

    @Test
    fun `countByScope 只统计指定 scope`() = runTest {
        val dao = FakeCacheDao()
        val cache = CacheRepository(dao)
        seed(cache)

        assertEquals(2, cache.countByScope("user"))
        assertEquals(2, cache.countByScope("forum"))
        assertEquals(4, cache.count())
    }

    @Test
    fun `bytesByScope 只汇总指定 scope 字节`() = runTest {
        val dao = FakeCacheDao()
        val cache = CacheRepository(dao)
        seed(cache)

        assertEquals(70L, cache.bytesByScope("user"))
        assertEquals(30L, cache.bytesByScope("forum"))
        assertEquals(100L, cache.usedBytes())
    }

    @Test
    fun `clearScope 只删指定 scope 其它分区保留`() = runTest {
        val dao = FakeCacheDao()
        val cache = CacheRepository(dao)
        seed(cache)

        cache.clearScope("user")

        assertEquals(0, cache.countByScope("user"))
        assertEquals(2, cache.countByScope("forum"))
        assertEquals(30L, cache.bytesByScope("forum"))
        assertTrue(dao.rows.keys.any { it.startsWith("forum") })
    }

    @Test
    fun `usage 通用缓存数字为总数减去 user scope`() = runTest {
        val dao = FakeCacheDao()
        val cache = CacheRepository(dao)
        seed(cache)
        val storage = TestStorage(cache)

        val usage = storage.usage()

        // 通用缓存：2 条 / 30 字节；user 分区单独 2 条 / 70 字节，不重复计入通用行
        assertEquals(2, usage.cacheCount)
        assertEquals(30L, usage.cacheBytes)
        assertEquals(2, usage.userCount)
        assertEquals(70L, usage.userBytes)
        // 可清理部分两块都算（clearAll 整表删，user 分区也被清掉）
        assertEquals(100L, usage.clearableBytes)
    }

    @Test
    fun `stores 清单含用户信息缓存行 且分区数字正确`() = runTest {
        val dao = FakeCacheDao()
        val cache = CacheRepository(dao)
        seed(cache)
        val storage = TestStorage(cache)

        val rows = storage.stores()

        val generic = rows.first { it.label == "通用缓存" }
        val userRow = rows.first { it.label == "用户信息缓存" }

        assertEquals(2, generic.rows)
        assertEquals(30L, generic.bytes)
        assertEquals("cache_entry#user", userRow.location)
        assertEquals(2, userRow.rows)
        assertEquals(70L, userRow.bytes)
        assertTrue(userRow.clearable)
    }

    @Test
    fun `clearStore 逐项清理通用缓存与用户信息缓存互不影响`() = runTest {
        val dao = FakeCacheDao()
        val cache = CacheRepository(dao)
        seed(cache)
        val storage = TestStorage(cache)

        val freedGeneric = storage.clearStore(StorageRepository.LOCATION_GENERIC_CACHE)
        assertEquals(30L, freedGeneric)
        assertEquals(0, cache.countByScope("forum"))
        assertEquals(2, cache.countByScope("user"))
        assertEquals(70L, cache.bytesByScope("user"))

        val freedUser = storage.clearStore(StorageRepository.LOCATION_USER_CACHE)
        assertEquals(70L, freedUser)
        assertEquals(0, cache.count())
    }

    @Test
    fun `clearAll 不触碰账号表：条数不变且没有写操作调用`() = runTest {
        val dao = FakeCacheDao()
        val cache = CacheRepository(dao)
        seed(cache)
        val accountDao = FakeAccountDao(seedCount = 1)
        val storage = TestStorage(cache, accountDao)

        storage.clearAll()

        // 账号表一条没少，delete / upsert / activate / touch / updateUname 一个都没被调用
        assertEquals(1, accountDao.count)
        assertTrue(accountDao.writeCalls.isEmpty())
        // 对照：缓存表确实被清掉了，证明 clearAll 走的是缓存清理入口而不是空转
        assertTrue(dao.rows.isEmpty())
    }

    @Test
    fun `stores 清单不含账号行 且通用缓存数为总数减 user`() = runTest {
        val dao = FakeCacheDao()
        val cache = CacheRepository(dao)
        seed(cache)
        // 账号里有一条账号数据；它既不进清单，也不能被算进任何缓存行的条数
        val accountDao = FakeAccountDao(seedCount = 1)
        val storage = TestStorage(cache, accountDao)

        val rows = storage.stores()

        assertFalse(rows.any { it.location == "account" })
        assertEquals(5, rows.size)
        val generic = rows.first { it.label == "通用缓存" }
        // 4 条 cache_entry − 2 条 user scope = 2 条通用；账号那条不计入
        assertEquals(2, generic.rows)
        assertEquals(30L, generic.bytes)
    }
}
