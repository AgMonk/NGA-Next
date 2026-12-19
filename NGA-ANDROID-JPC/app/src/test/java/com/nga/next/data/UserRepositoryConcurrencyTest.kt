package com.nga.next.data

import com.nga.next.database.CacheEntry
import com.nga.next.database.CacheEntryDao
import com.nga.webapi.api.UserApi
import com.nga.webapi.core.NgaClient
import com.nga.webapi.model.UserDetail
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 同一 uid 的同类用户信息请求并发进入时，只实际发一次；排队方在锁内复查缓存直接复用结果。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class UserRepositoryConcurrencyTest {

    private val uid = 39841854L

    private class FakeCacheDao : CacheEntryDao {
        private val rows = LinkedHashMap<String, CacheEntry>()
        private fun mapKey(key: String, uid: Long) = "$key#$uid"
        override suspend fun find(key: String, uid: Long): CacheEntry? = rows[mapKey(key, uid)]
        override fun observeCount(): Flow<Int> = flowOf(rows.size)
        override suspend fun count(): Int = rows.size
        override suspend fun payloadBytes(): Long = rows.values.sumOf { it.payload.length.toLong() }
        override suspend fun countByScope(scope: String): Int = rows.values.count { it.scope == scope }
        override suspend fun payloadBytesByScope(scope: String): Long =
            rows.values.filter { it.scope == scope }.sumOf { it.payload.length.toLong() }
        override suspend fun clearScope(scope: String) {
            rows.values.removeIf { it.scope == scope }
        }
        override suspend fun clearExceptScope(scope: String) {
            rows.values.removeIf { it.scope != scope }
        }
        override suspend fun put(entry: CacheEntry) {
            rows[mapKey(entry.key, entry.uid)] = entry
        }
        override suspend fun invalidate(key: String, uid: Long) {
            rows.remove(mapKey(key, uid))
        }
        override suspend fun purgeExpired(now: Long): Int {
            val n = rows.values.count { it.expiresAt <= now }
            rows.values.removeIf { it.expiresAt <= now }
            return n
        }
        override suspend fun clearAll() {
            rows.clear()
        }
    }

    private class GateRepo(cache: CacheRepository) : DefaultUserRepository(
        api = UserApi(NgaClient()),
        cache = cache,
        now = { 1_700_000_000_000L },
    ) {
        var infoCalls = 0
        var ipCalls = 0
        val infoGate = CompletableDeferred<Unit>()
        val ipGate = CompletableDeferred<Unit>()

        override suspend fun loadInfo(uid: Long): UserDetail {
            infoCalls++
            infoGate.await()
            return UserDetail(uid = uid, username = "甲", ipLoc = "广西")
        }

        override suspend fun loadIpDetail(uid: Long): UserDetail {
            ipCalls++
            ipGate.await()
            return UserDetail(uid = uid, username = "甲", ipLoc = "广西")
        }
    }

    @Test
    fun `并发查询同一用户资料只实际请求一次`() = runTest {
        val repo = GateRepo(CacheRepository(FakeCacheDao()))
        val first = async { repo.infoSnapshot(uid) }
        val second = async { repo.infoSnapshot(uid) }
        runCurrent()
        repo.infoGate.complete(Unit)

        val results = awaitAll(first, second)
        assertEquals(1, repo.infoCalls)
        assertEquals("甲", results[0].detail.username)
        assertEquals("甲", results[1].detail.username)
    }

    @Test
    fun `并发查询同一用户 IP 属地只实际请求一次`() = runTest {
        val repo = GateRepo(CacheRepository(FakeCacheDao()))
        val first = async { repo.ipLocationCached(uid) }
        val second = async { repo.ipLocationCached(uid) }
        runCurrent()
        repo.ipGate.complete(Unit)

        val results = awaitAll(first, second)
        assertEquals(1, repo.ipCalls)
        assertEquals(listOf("广西", "广西"), results)
    }
}