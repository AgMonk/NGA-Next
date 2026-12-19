package com.nga.next.data

import com.nga.next.database.CacheEntry
import com.nga.next.database.CacheEntryDao
import com.nga.webapi.api.UserApi
import com.nga.webapi.core.NgaClient
import com.nga.webapi.model.UserDetail
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 用户信息查询请求与 IP 轨迹表联动：
 * 每次**实际执行**资料请求（JSON 主路径 / HTML 回退）成功且响应带 ipLoc 时写一条轨迹；
 * 缓存命中不写；强刷（真正重发请求）再写一条。
 */
class UserRepositoryIpTraceTest {

    private val uid = 39841854L
    private val clock = 1_700_000_000_000L

    private class FakeCacheDao : CacheEntryDao {
        val rows = LinkedHashMap<String, CacheEntry>()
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

    private class TestRepo(
        cache: CacheRepository?,
        private val traces: MutableList<Pair<Long, String>>,
        private val jsonInfo: suspend (Long) -> UserDetail,
        private val htmlInfo: suspend (Long) -> UserDetail = { error("html 不应被调用") },
    ) : DefaultUserRepository(
        api = UserApi(NgaClient()),
        cache = cache,
        now = { 1_700_000_000_000L },
        recordIpTrace = { u, location -> traces += u to location },
    ) {
        var jsonCalls = 0
        var htmlCalls = 0

        override suspend fun loadJsonInfo(uid: Long): UserDetail {
            jsonCalls++
            return jsonInfo(uid)
        }

        override suspend fun loadHtmlInfo(uid: Long): UserDetail {
            htmlCalls++
            return htmlInfo(uid)
        }
    }

    @Test
    fun `实际执行资料请求成功写入一条 IP 轨迹`() = runTest {
        val traces = mutableListOf<Pair<Long, String>>()
        val repo = TestRepo(null, traces, { UserDetail(uid = it, username = "甲", ipLoc = "广西") })

        repo.infoSnapshot(uid)

        assertEquals(listOf(uid to "广西"), traces)
        assertEquals(1, repo.jsonCalls)
    }

    @Test
    fun `命中缓存不发请求也不重复写轨迹`() = runTest {
        val traces = mutableListOf<Pair<Long, String>>()
        val dao = FakeCacheDao()
        val repo = TestRepo(CacheRepository(dao), traces, { UserDetail(uid = it, username = "甲", ipLoc = "广西") })

        repo.infoSnapshot(uid)
        val second = repo.infoSnapshot(uid)

        assertTrue(second.fromCache)
        assertEquals(1, repo.jsonCalls)
        assertEquals("缓存命中不该再落一条轨迹", listOf(uid to "广西"), traces)
    }

    @Test
    fun `强刷实际重发请求再写一条轨迹`() = runTest {
        val traces = mutableListOf<Pair<Long, String>>()
        val dao = FakeCacheDao()
        val repo = TestRepo(CacheRepository(dao), traces, { UserDetail(uid = it, username = "甲", ipLoc = "广西") })

        repo.infoSnapshot(uid)
        repo.infoSnapshot(uid, force = true)

        assertEquals(2, repo.jsonCalls)
        assertEquals(listOf(uid to "广西", uid to "广西"), traces)
    }

    @Test
    fun `HTML 回退实际请求成功也写轨迹`() = runTest {
        val traces = mutableListOf<Pair<Long, String>>()
        val repo = TestRepo(
            cache = null,
            traces = traces,
            jsonInfo = { throw IllegalStateException("503") },
            htmlInfo = { UserDetail(uid = it, username = "甲", ipLoc = "北京") },
        )

        val snap = repo.infoSnapshot(uid)

        assertTrue(snap.fromHtml)
        assertEquals(1, repo.jsonCalls)
        assertEquals(1, repo.htmlCalls)
        assertEquals(listOf(uid to "北京"), traces)
    }

    @Test
    fun `响应无 ipLoc 不写轨迹`() = runTest {
        val traces = mutableListOf<Pair<Long, String>>()
        val repo = TestRepo(null, traces, { UserDetail(uid = it, username = "甲", ipLoc = "") })

        repo.infoSnapshot(uid)

        assertTrue(traces.isEmpty())
    }

    @Test
    fun `请求全部失败不写轨迹`() = runTest {
        val traces = mutableListOf<Pair<Long, String>>()
        val repo = TestRepo(
            cache = null,
            traces = traces,
            jsonInfo = { throw IllegalStateException("json 失败") },
            htmlInfo = { throw IllegalStateException("html 失败") },
        )

        val result = runCatching { repo.infoSnapshot(uid) }

        assertTrue(result.isFailure)
        assertTrue(traces.isEmpty())
    }
}