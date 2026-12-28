package com.nga.next.data

import com.nga.next.database.CacheEntry
import com.nga.next.database.CacheEntryDao
import com.nga.webapi.api.TopicListApi
import com.nga.webapi.api.TopicOrder
import com.nga.webapi.core.NgaClient
import com.nga.webapi.model.SubForum
import com.nga.webapi.model.TopicListPage
import com.nga.webapi.model.TopicSummary
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 主题列表缓存（`cache_entry` scope=`topic_list`，TTL 2 分钟）：
 * - 首次请求打接口并落库，2 分钟内同参数再取直接命中缓存；
 * - `force = true`（手动刷新）跳过缓存并回写最新结果；
 * - 账号 / 版面 fid / 合集 stid / 页码 / 排序 / 精华任一维不同都不能串；
 * - 过期、坏数据按未命中处理（坏行顺手删掉）。
 */
class TopicListCacheTest {

    private class FakeCacheDao : CacheEntryDao {
        val rows = LinkedHashMap<String, CacheEntry>()

        private fun k(key: String, uid: Long) = "$key#$uid"

        override suspend fun find(key: String, uid: Long): CacheEntry? = rows[k(key, uid)]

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
            rows[k(entry.key, entry.uid)] = entry
        }

        override suspend fun invalidate(key: String, uid: Long) {
            rows.remove(k(key, uid))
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

    /** 覆写 [DefaultTopicListRepository.fetchList] 绕过网络，记录每次真正回源的参数。 */
    private class TestRepo(
        cache: CacheRepository?,
        private val clock: () -> Long = { 0L },
        private val currentUid: () -> Long = { 0L },
        var respond: (Long, Long?, Int) -> TopicListPage = { fid, _, page -> listPage(fid, page) },
    ) : DefaultTopicListRepository(
        api = TopicListApi(NgaClient()),
        cache = cache,
        currentUid = currentUid,
        now = clock,
    ) {
        val fetchCalls = mutableListOf<String>()

        override suspend fun fetchList(
            fid: Long,
            stid: Long?,
            page: Int,
            orderBy: TopicOrder?,
            digestOnly: Boolean,
        ): TopicListPage {
            fetchCalls += "fid=$fid/stid=$stid/page=$page/order=${orderBy?.value ?: "default"}/digest=$digestOnly"
            return respond(fid, stid, page)
        }
    }

    private val dao = FakeCacheDao()
    private val cache = CacheRepository(dao)
    private var now = 1_000_000L

    private fun repo(
        currentUid: () -> Long = { 0L },
        respond: (Long, Long?, Int) -> TopicListPage = { fid, _, page -> listPage(fid, page) },
    ) = TestRepo(cache, { now }, currentUid, respond)

    @Test
    fun `首次请求打接口并落库 2分钟内再取命中缓存`() = runTest {
        val repo = repo()

        val first = repo.list(fid = 7, stid = null, page = 1, orderBy = null, digestOnly = false)
        assertEquals(1, repo.fetchCalls.size)
        val row = dao.rows.values.single()
        assertEquals(DefaultTopicListRepository.SCOPE, row.scope)
        assertEquals(now + 2 * 60 * 1000L, row.expiresAt)
        assertEquals("topic_list:0:fid:7:order:default:digest:0:page:1", row.key)
        assertTrue(row.payload.contains("合集"))

        now += 60_000L
        val second = repo.list(fid = 7, stid = null, page = 1, orderBy = null, digestOnly = false)
        assertEquals("命中缓存不应再打接口", 1, repo.fetchCalls.size)
        assertEquals(first, second)
    }

    @Test
    fun `force 刷新跳过缓存并回写最新结果`() = runTest {
        var version = 1
        val repo = repo(respond = { fid, _, page -> listPage(fid, page, subject = "第${version}版") })

        val old = repo.list(fid = 7, stid = null, page = 1, orderBy = null, digestOnly = false)
        version = 2
        val fresh = repo.list(fid = 7, stid = null, page = 1, orderBy = null, digestOnly = false, force = true)
        assertEquals(2, repo.fetchCalls.size)
        assertNotEquals(old.items.single().subject, fresh.items.single().subject)

        // 刷新后回写的新结果要在 TTL 内继续被非 force 请求命中
        val cached = repo.list(fid = 7, stid = null, page = 1, orderBy = null, digestOnly = false)
        assertEquals(2, repo.fetchCalls.size)
        assertEquals(fresh, cached)
    }

    @Test
    fun `版面 页码 排序 精华 任一维不同不串缓存`() = runTest {
        val repo = repo()

        repo.list(fid = 7, stid = null, page = 1, orderBy = null, digestOnly = false)
        repo.list(fid = 7, stid = null, page = 2, orderBy = null, digestOnly = false)
        repo.list(fid = 7, stid = null, page = 1, orderBy = TopicOrder.LAST_POST_DESC, digestOnly = false)
        repo.list(fid = 7, stid = null, page = 1, orderBy = null, digestOnly = true)
        repo.list(fid = 8, stid = null, page = 1, orderBy = null, digestOnly = false)
        repo.list(fid = 510567, stid = 47206901, page = 1, orderBy = null, digestOnly = false)
        assertEquals(6, repo.fetchCalls.size)
        assertEquals(6, dao.rows.size)

        // 再次请求第一组分页应命中缓存
        repo.list(fid = 7, stid = null, page = 1, orderBy = null, digestOnly = false)
        assertEquals(6, repo.fetchCalls.size)
    }

    @Test
    fun `过期后重新请求 边界为 expiresAt 到达`() = runTest {
        val repo = repo()

        repo.list(fid = 7, stid = null, page = 1, orderBy = null, digestOnly = false)
        now += 2 * 60 * 1000L
        repo.list(fid = 7, stid = null, page = 1, orderBy = null, digestOnly = false)
        assertEquals(2, repo.fetchCalls.size)
    }

    @Test
    fun `不同账号缓存互相隔离`() = runTest {
        var uid = 100L
        val repo = TestRepo(cache, { now }, { uid }, { fid, _, page -> listPage(fid, page, subject = "uid=$uid") })

        val a = repo.list(fid = 7, stid = null, page = 1, orderBy = null, digestOnly = false)
        uid = 200L
        val b = repo.list(fid = 7, stid = null, page = 1, orderBy = null, digestOnly = false)
        assertEquals(2, repo.fetchCalls.size)
        assertEquals(2, dao.rows.size)
        assertNotEquals(a.items.single().subject, b.items.single().subject)

        uid = 100L
        val again = repo.list(fid = 7, stid = null, page = 1, orderBy = null, digestOnly = false)
        assertEquals(2, repo.fetchCalls.size)
        assertEquals(a.items.single().subject, again.items.single().subject)
    }

    @Test
    fun `坏数据当未命中并清掉坏行后重取`() = runTest {
        val repo = repo()

        repo.list(fid = 7, stid = null, page = 1, orderBy = null, digestOnly = false)
        val key = dao.rows.keys.single()
        dao.rows[key] = dao.rows.getValue(key).copy(payload = "{not-json")

        val again = repo.list(fid = 7, stid = null, page = 1, orderBy = null, digestOnly = false)
        assertEquals(2, repo.fetchCalls.size)
        assertTrue(again.items.isNotEmpty())
        assertFalse(dao.rows.getValue(key).payload.contains("not-json"))
    }

    @Test
    fun `payload 超上限不落缓存 缓存层异常不挡列表展示`() = runTest {
        val huge = listPage(7, 1, subject = "长".repeat(200_000))
        val repo = repo(respond = { _, _, page -> if (page == 1) huge else listPage(7, page) })

        val result = repo.list(fid = 7, stid = null, page = 1, orderBy = null, digestOnly = false)
        assertEquals(huge, result)
        assertTrue("超 512KB 不落缓存", dao.rows.isEmpty())

        // 下一次仍直连接口，不会因没缓存报错
        repo.list(fid = 7, stid = null, page = 1, orderBy = null, digestOnly = false)
        assertEquals(2, repo.fetchCalls.size)
    }

    @Test
    fun `未接缓存时直接转发接口`() = runTest {
        val repo = TestRepo(cache = null, clock = { now })

        repo.list(fid = 7, stid = null, page = 1, orderBy = null, digestOnly = false)
        repo.list(fid = 7, stid = null, page = 1, orderBy = null, digestOnly = false)
        assertEquals(2, repo.fetchCalls.size)
        assertTrue(dao.rows.isEmpty())
    }

    private companion object {
        fun listPage(fid: Long, page: Int, subject: String = "版面$fid 第${page}页"): TopicListPage =
            TopicListPage(
                items = listOf(TopicSummary(tid = 1000L + page, fid = fid, subject = subject, author = "甲")),
                totalRows = 100,
                rowsPage = 35,
                page = page,
                rawRowCount = 1,
                forumName = "版面$fid",
                forumFid = fid,
                subForums = listOf(SubForum(id = 510567, name = "合集", isSet = true)),
                forumHeaderTid = 99L,
            )
    }
}