package com.nga.next.data

import com.nga.next.database.CacheEntry
import com.nga.next.database.CacheEntryDao
import com.nga.webapi.api.UserApi
import com.nga.webapi.core.NgaClient
import com.nga.webapi.model.BlockConfig
import com.nga.webapi.model.OldName
import com.nga.webapi.model.UserDetail
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 用户中心持久缓存（D23，scope=`user`）：资料 / 曾用名同批写、同 TTL 3h，
 * 按当前登录账号隔离；写操作（屏蔽 / 关注）成功后整组失效。
 *
 * 用内存 Fake [CacheEntryDao] 装配 [CacheRepository]，仓库数据源走 open 接缝计数，
 * 不引网络、不建 inMemory Room。
 */
class UserRepositoryCacheTest {

    private val uid = 39841854L
    private var clock = 1_700_000_000_000L
    private val now: () -> Long = { clock }

    private val oldNames = listOf(
        OldName(1_700_000_000L, "旧名A"),
        OldName(1_700_000_001L, "旧名B"),
    )

    private fun detail(uid: Long, name: String = "测试用户") =
        UserDetail(uid = uid, username = name)

    private class FakeCacheDao : CacheEntryDao {
        val rows = LinkedHashMap<String, CacheEntry>()
        val invalidations = mutableListOf<Pair<String, Long>>()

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
            invalidations += key to uid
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

    private class TestRepo(
        cache: CacheRepository?,
        clock: () -> Long,
        currentUid: () -> Long,
        private val infoResult: (uid: Long) -> UserDetail,
        private val oldNamesResult: (uid: Long) -> List<OldName>,
        private val signatureResult: (uid: Long) -> String? = { "[b]签名$it" },
        private val ipResult: (uid: Long) -> String? = { "广西" },
    ) : DefaultUserRepository(
        UserApi(NgaClient()),
        cache = cache,
        now = clock,
        currentUid = currentUid,
    ) {
        val infoCalls = mutableListOf<Long>()
        val oldNameCalls = mutableListOf<Long>()
        val signatureCalls = mutableListOf<Long>()
        val ipCalls = mutableListOf<Long>()
        val blockCalls = mutableListOf<Triple<Long, Long, Boolean>>()
        val followCalls = mutableListOf<Pair<Long, Boolean>>()

        override suspend fun loadInfo(uid: Long): UserDetail {
            infoCalls += uid
            return infoResult(uid)
        }

        override suspend fun loadOldNames(uid: Long): List<OldName> {
            oldNameCalls += uid
            return oldNamesResult(uid)
        }

        override suspend fun loadSignature(uid: Long): String? {
            signatureCalls += uid
            return signatureResult(uid)
        }

        override suspend fun loadIpDetail(uid: Long): UserDetail? {
            ipCalls += uid
            return UserDetail(uid = uid, username = "测试用户$uid", ipLoc = ipResult(uid).orEmpty())
        }

        override suspend fun callToggleBlock(
            selfUid: Long,
            targetUid: Long,
            block: Boolean,
        ): BlockConfig {
            blockCalls += Triple(selfUid, targetUid, block)
            return BlockConfig()
        }

        override suspend fun callToggleFollow(targetUid: Long, follow: Boolean): String {
            followCalls += targetUid to follow
            return "ok"
        }
    }

    private fun repo(
        dao: FakeCacheDao? = FakeCacheDao(),
        currentUid: () -> Long = { 0L },
    ): TestRepo {
        val cache = dao?.let { CacheRepository(it) }
        return TestRepo(cache, now, currentUid, { detail(it) }, { oldNames })
    }

    // ---------------------------------------------------------------- 资料缓存

    @Test
    fun `首次请求打 api 且落库 fromCache=false`() = runTest {
        val dao = FakeCacheDao()
        val repo = repo(dao)

        val snap = repo.infoSnapshot(uid)

        assertEquals(listOf(uid), repo.infoCalls)
        assertFalse(snap.fromCache)
        assertEquals("测试用户", snap.detail.username)
        assertEquals(1, dao.rows.size)
        assertEquals(DefaultUserRepository.SCOPE_USER, dao.rows.values.single().scope)
    }

    @Test
    fun `第二次命中缓存不再打 api 且 fromCache=true`() = runTest {
        val repo = repo()

        repo.infoSnapshot(uid)
        val second = repo.infoSnapshot(uid)

        assertEquals(1, repo.infoCalls.size)
        assertTrue(second.fromCache)
        assertEquals("测试用户", second.detail.username)
    }

    @Test
    fun `命中时 version 等于写入时间不随 now 推进`() = runTest {
        val repo = repo()

        val first = repo.infoSnapshot(uid)
        clock += 5_000
        val second = repo.infoSnapshot(uid)

        assertEquals(first.version, second.version)
        assertTrue(second.fromCache)
    }

    @Test
    fun `force=true 强制重取并覆盖旧行`() = runTest {
        val repo = repo()

        repo.infoSnapshot(uid)
        clock += 5_000
        val forced = repo.infoSnapshot(uid, force = true)

        assertEquals(2, repo.infoCalls.size)
        assertFalse(forced.fromCache)
        assertEquals(clock, forced.version)
    }

    @Test
    fun `过期 3h+1 后视为未命中并回源`() = runTest {
        val repo = repo()

        repo.infoSnapshot(uid)
        clock += DefaultUserRepository.TTL_MILLIS + 1
        val again = repo.infoSnapshot(uid)

        assertEquals(2, repo.infoCalls.size)
        assertFalse(again.fromCache)
    }

    @Test
    fun `不同登录账号互不命中`() = runTest {
        val dao = FakeCacheDao()
        val repoA = TestRepo(CacheRepository(dao), now, { 100L }, { detail(it) }, { oldNames })
        val repoB = TestRepo(CacheRepository(dao), now, { 200L }, { detail(it, "另一个号看到的") }, { oldNames })

        repoA.infoSnapshot(uid)
        repoB.infoSnapshot(uid)

        assertEquals(1, repoA.infoCalls.size)
        assertEquals(1, repoB.infoCalls.size)
        assertEquals(2, dao.rows.size)
    }

    @Test
    fun `未注入 cache 时透传不落库`() = runTest {
        val repo = repo(dao = null)

        val snap = repo.infoSnapshot(uid)

        assertEquals(1, repo.infoCalls.size)
        assertFalse(snap.fromCache)
    }

    // ---------------------------------------------------------------- 曾用名缓存

    @Test
    fun `oldNames 首次落库 第二次命中不再打 api`() = runTest {
        val repo = repo()

        repo.oldNames(uid)
        val second = repo.oldNames(uid)

        assertEquals(1, repo.oldNameCalls.size)
        assertEquals(2, second.size)
    }

    @Test
    fun `oldNames 缓存 key 为 name_uid`() = runTest {
        val dao = FakeCacheDao()
        val repo = repo(dao)

        repo.oldNames(uid)

        assertTrue(dao.rows.keys.any { it == "name:$uid#0" })
        assertEquals(DefaultUserRepository.SCOPE_USER, dao.rows.values.single().scope)
    }

    @Test
    fun `oldNames 过期后回源`() = runTest {
        val repo = repo()

        repo.oldNames(uid)
        clock += DefaultUserRepository.TTL_MILLIS + 1
        repo.oldNames(uid)

        assertEquals(2, repo.oldNameCalls.size)
    }

    @Test
    fun `oldNames 的 selfUid 决定账号隔离口径`() = runTest {
        val dao = FakeCacheDao()
        val repo = repo(dao, currentUid = { 0L })

        repo.oldNames(uid, selfUid = 777L)

        val row = dao.rows.values.single()
        assertEquals(777L, row.uid)
    }

    // ---------------------------------------------------------------- 写操作失效

    @Test
    fun `toggleBlock 成功后资料与曾用名两个 key 都失效`() = runTest {
        val dao = FakeCacheDao()
        val repo = repo(dao)

        repo.infoSnapshot(uid)
        repo.oldNames(uid)
        repo.toggleBlock(selfUid = 1L, targetUid = uid, block = true)

        assertTrue(dao.invalidations.any { it.first == uid.toString() })
        assertTrue(dao.invalidations.any { it.first == "name:$uid" })

        // 失效后再读都会回源
        repo.infoSnapshot(uid)
        repo.oldNames(uid)
        assertEquals(2, repo.infoCalls.size)
        assertEquals(2, repo.oldNameCalls.size)
    }

    @Test
    fun `toggleFollow 成功后同样整组失效`() = runTest {
        val dao = FakeCacheDao()
        val repo = repo(dao)

        repo.infoSnapshot(uid)
        repo.toggleFollow(targetUid = uid, follow = true)

        assertTrue(dao.invalidations.any { it.first == uid.toString() })
        assertTrue(dao.invalidations.any { it.first == "name:$uid" })

        repo.infoSnapshot(uid)
        assertEquals(2, repo.infoCalls.size)
    }

    // ---------------------------------------------------------------- 签名缓存

    @Test
    fun `签名首次落库 第二次命中不再打 api`() = runTest {
        val repo = repo()

        val first = repo.signature(uid)
        val second = repo.signature(uid)

        assertEquals(1, repo.signatureCalls.size)
        assertEquals("[b]签名$uid", first)
        assertEquals("[b]签名$uid", second)
    }

    @Test
    fun `签名缓存 key 为 sign_uid scope user`() = runTest {
        val dao = FakeCacheDao()
        val repo = repo(dao)

        repo.signature(uid)

        assertTrue(dao.rows.keys.any { it == "sign:$uid#0" })
        assertEquals(DefaultUserRepository.SCOPE_USER, dao.rows.values.single().scope)
    }

    @Test
    fun `签名 force=true 强制重取并覆盖旧行`() = runTest {
        val repo = repo()

        repo.signature(uid)
        clock += 5_000
        val forced = repo.signature(uid, force = true)

        assertEquals(2, repo.signatureCalls.size)
        assertEquals("[b]签名$uid", forced)
    }

    @Test
    fun `签名坏 payload 回源 不崩`() = runTest {
        val dao = FakeCacheDao()
        val repo = repo(dao)
        corrupt(dao, DefaultUserRepository.signKey(uid), 0L)

        val raw = repo.signature(uid)

        assertEquals(1, repo.signatureCalls.size)
        assertEquals("[b]签名$uid", raw)
    }

    @Test
    fun `签名读取失败不写坏缓存`() = runTest {
        val dao = FakeCacheDao()
        val repo = TestRepo(
            CacheRepository(dao), now, { 0L },
            { detail(it) }, { oldNames },
            signatureResult = { throw IllegalStateException("set_sign 503") },
        )

        val raw = repo.signature(uid)

        assertNull(raw)
        assertTrue("失败不落缓存行", dao.rows.isEmpty())
    }

    @Test
    fun `签名不同登录账号互不命中`() = runTest {
        val dao = FakeCacheDao()
        val repoA = TestRepo(CacheRepository(dao), now, { 100L }, { detail(it) }, { oldNames })
        val repoB = TestRepo(CacheRepository(dao), now, { 200L }, { detail(it) }, { oldNames })

        repoA.signature(uid)
        repoB.signature(uid)

        assertEquals(1, repoA.signatureCalls.size)
        assertEquals(1, repoB.signatureCalls.size)
        assertEquals(2, dao.rows.size)
    }

    // ---------------------------------------------------------------- IP 属地缓存

    @Test
    fun `IP 首次落库 第二次命中不再打 api`() = runTest {
        val repo = repo()

        val first = repo.ipLocationCached(uid)
        val second = repo.ipLocationCached(uid)

        assertEquals(1, repo.ipCalls.size)
        assertEquals("广西", first)
        assertEquals("广西", second)
    }

    @Test
    fun `IP 缓存 key 为 ip_uid scope user`() = runTest {
        val dao = FakeCacheDao()
        val repo = repo(dao)

        repo.ipLocationCached(uid)

        assertTrue(dao.rows.keys.any { it == "ip:$uid#0" })
        assertEquals(
            DefaultUserRepository.SCOPE_USER,
            dao.rows["ip:$uid#0"]!!.scope,
        )
    }

    @Test
    fun `IP force=true 强制重取并覆盖旧行`() = runTest {
        val repo = repo()

        repo.ipLocationCached(uid)
        clock += 5_000
        val forced = repo.ipLocationCached(uid, force = true)

        assertEquals(2, repo.ipCalls.size)
        assertEquals("广西", forced)
    }

    @Test
    fun `IP 坏 payload 回源 不崩`() = runTest {
        val dao = FakeCacheDao()
        val repo = repo(dao)
        corrupt(dao, DefaultUserRepository.ipKey(uid), 0L)

        val raw = repo.ipLocationCached(uid)

        assertEquals(1, repo.ipCalls.size)
        assertEquals("广西", raw)
    }

    @Test
    fun `IP 无属地 null 不落缓存`() = runTest {
        val dao = FakeCacheDao()
        val repo = TestRepo(
            CacheRepository(dao), now, { 0L },
            { detail(it) }, { oldNames },
            ipResult = { null },
        )

        val raw = repo.ipLocationCached(uid)

        assertNull(raw)
        assertTrue("无属地不落 ip 缓存行", dao.rows.keys.none { it.startsWith("ip:$uid#") })
    }

    @Test
    fun `IP 空串属地不落缓存`() = runTest {
        val dao = FakeCacheDao()
        val repo = TestRepo(
            CacheRepository(dao), now, { 0L },
            { detail(it) }, { oldNames },
            ipResult = { "   " },
        )

        assertNull(repo.ipLocationCached(uid))
        assertTrue("空串不落 ip 缓存行", dao.rows.keys.none { it.startsWith("ip:$uid#") })
    }

    @Test
    fun `IP 读取失败不写坏缓存`() = runTest {
        val dao = FakeCacheDao()
        val repo = TestRepo(
            CacheRepository(dao), now, { 0L },
            { detail(it) }, { oldNames },
            ipResult = { throw IllegalStateException("ucp 503") },
        )

        assertNull(repo.ipLocationCached(uid))
        assertTrue("失败不落缓存行", dao.rows.isEmpty())
    }

    @Test
    fun `IP 不同登录账号互不命中`() = runTest {
        val dao = FakeCacheDao()
        val repoA = TestRepo(CacheRepository(dao), now, { 100L }, { detail(it) }, { oldNames })
        val repoB = TestRepo(CacheRepository(dao), now, { 200L }, { detail(it) }, { oldNames })

        repoA.ipLocationCached(uid)
        repoB.ipLocationCached(uid)

        assertEquals(1, repoA.ipCalls.size)
        assertEquals(1, repoB.ipCalls.size)
        // 每个账号各写资料 + IP 两行（资料缓存由 IP 的 HTML 响应顺带预热）
        assertEquals(4, dao.rows.size)
    }

    @Test
    fun `IP 查询预热的资料缓存让随后用户中心命中不再请求`() = runTest {
        val dao = FakeCacheDao()
        val repo = repo(dao)

        repo.ipLocationCached(uid)
        val snap = repo.infoSnapshot(uid)

        assertTrue(snap.fromCache)
        assertEquals("广西", snap.detail.ipLoc)
        assertTrue("资料请求不应再发", repo.infoCalls.isEmpty())
    }

    @Test
    fun `资料缓存已有属地时 IP 查询直接复用`() = runTest {
        val dao = FakeCacheDao()
        val repo = TestRepo(
            CacheRepository(dao), now, { 0L },
            { UserDetail(uid = it, username = "测试用户", ipLoc = "北京") },
            { oldNames },
        )

        repo.infoSnapshot(uid)
        val ip = repo.ipLocationCached(uid)

        assertEquals("北京", ip)
        assertTrue("不应再发 IP 资料请求", repo.ipCalls.isEmpty())
    }

    // ---------------------------------------------------------------- 整组失效 / 清空分区

    @Test
    fun `invalidateUserCache 清掉资料 曾用名 签名 IP 四个 key`() = runTest {
        val dao = FakeCacheDao()
        val repo = repo(dao)

        repo.infoSnapshot(uid)
        repo.oldNames(uid)
        repo.signature(uid)
        repo.ipLocationCached(uid)

        repo.invalidateUserCache(uid)

        assertTrue(dao.invalidations.any { it.first == uid.toString() })
        assertTrue(dao.invalidations.any { it.first == "name:$uid" })
        assertTrue(dao.invalidations.any { it.first == "sign:$uid" })
        assertTrue(dao.invalidations.any { it.first == "ip:$uid" })

        // 失效后四类读都会回源
        repo.infoSnapshot(uid)
        repo.oldNames(uid)
        repo.signature(uid)
        repo.ipLocationCached(uid)
        assertEquals(2, repo.infoCalls.size)
        assertEquals(2, repo.oldNameCalls.size)
        assertEquals(2, repo.signatureCalls.size)
        assertEquals(2, repo.ipCalls.size)
    }

    @Test
    fun `清空 user scope 后资料 曾用名 签名 IP 全部回源`() = runTest {
        val dao = FakeCacheDao()
        val repo = repo(dao)

        repo.infoSnapshot(uid)
        repo.oldNames(uid)
        repo.signature(uid)
        repo.ipLocationCached(uid)
        assertEquals(4, dao.rows.size)

        dao.clearScope(DefaultUserRepository.SCOPE_USER)

        repo.infoSnapshot(uid)
        repo.oldNames(uid)
        repo.signature(uid)
        repo.ipLocationCached(uid)
        assertEquals(2, repo.infoCalls.size)
        assertEquals(2, repo.oldNameCalls.size)
        assertEquals(2, repo.signatureCalls.size)
        assertEquals(2, repo.ipCalls.size)
    }

    private fun corrupt(dao: FakeCacheDao, key: String, uid: Long, payload: String = "{not-json") {
        dao.rows["$key#$uid"] = CacheEntry(
            key = key,
            scope = DefaultUserRepository.SCOPE_USER,
            uid = uid,
            payload = payload,
            createdAt = clock,
            expiresAt = clock + DefaultUserRepository.TTL_MILLIS,
        )
    }
}
