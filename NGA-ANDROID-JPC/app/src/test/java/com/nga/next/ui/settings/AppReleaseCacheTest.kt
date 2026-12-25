package com.nga.next.ui.settings

import com.nga.next.data.CacheRepository
import com.nga.next.data.DefaultUserRepository
import com.nga.next.database.CacheEntry
import com.nga.next.database.CacheEntryDao
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 更新检查的缓存口径（`cache_entry` scope=`release`，TTL 6 小时）：
 * - 首次检查回源并落库，6 小时内再次检查命中缓存（不再发请求）；
 * - `force = true`（手动刷新）跳过缓存，并把新结果回写；
 * - 失败 / 404 不写缓存；坏缓存按未命中处理并清掉后回源；
 * - 缓存落在「通用缓存」分区（不是 scope=`user`），按 uid=0 存，不受账号切换影响。
 */
class AppReleaseCacheTest {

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

    private val dao = FakeCacheDao()
    private val cache = CacheRepository(dao)
    private var now = 1_700_000_000_000L

    /** 真正发出的请求数（命中缓存时应为 0 增量）。 */
    private var requests = 0

    /** 依次返回的响应：`code` + `body`；列表用完后重复最后一条。 */
    private var responses = mutableListOf(200 to RELEASE_JSON)

    private fun client(): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(
            Interceptor { chain ->
                requests++
                val (code, body) = responses.first().let {
                    if (responses.size > 1) responses.removeAt(0) else it
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("stub")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
        )
        .build()

    private val currentVersion = "0.1.0-debug"

    private suspend fun stable(force: Boolean = false): ReleaseCheck =
        checkRelease(
            client = client(),
            currentVersion = currentVersion,
            cache = cache,
            force = force,
            now = { now },
        )

    private suspend fun dev(force: Boolean = false): DevReleaseCheck =
        checkDevRelease(
            client = client(),
            cache = cache,
            force = force,
            now = { now },
        )

    @Test
    fun `首次检查回源落库 6小时内再检查命中缓存`() = runTest {
        val first = stable()
        assertEquals(1, requests)
        assertTrue(first is ReleaseCheck.Releases)
        assertEquals("android-jpc-v9.9.9", (first as ReleaseCheck.Releases).releases.single().tagName)
        assertFalse("当前是开发版，不触发正式版更新提醒", first.hasUpdate)

        val row = dao.rows.values.single()
        assertEquals(RELEASE_CACHE_SCOPE, row.scope)
        assertEquals("release", row.scope)
        assertNotEquals(DefaultUserRepository.SCOPE_USER, row.scope)
        assertEquals(0L, row.uid)
        assertEquals(stableReleaseCacheKey(currentVersion), row.key)
        assertEquals(now + 6 * 60 * 60 * 1000L, row.expiresAt)
        assertTrue("落库的是筛选后的 Release 列表 JSON，命中时再解析", row.payload.contains("\"tag_name\":\"android-jpc-v9.9.9\""))

        now += 6 * 60 * 60 * 1000L - 1
        val second = stable()
        assertEquals("命中缓存不应再发请求", 1, requests)
        assertEquals(first, second)
    }

    @Test
    fun `缓存满 6小时后过期并回源`() = runTest {
        stable()
        now += 6 * 60 * 60 * 1000L
        responses = mutableListOf(200 to RELEASE_SAME_VERSION_JSON)

        val after = stable()
        assertEquals(2, requests)
        assertTrue(after is ReleaseCheck.Releases)
        after as ReleaseCheck.Releases
        assertEquals("android-jpc-v0.1.0-debug", after.releases.single().tagName)
        assertFalse("当前是开发版，不触发正式版更新提醒", after.hasUpdate)
        // 过期读取会顺手删旧行，回源后再写一行新的
        assertEquals(1, dao.rows.size)
        assertEquals(now + 6 * 60 * 60 * 1000L, dao.rows.values.single().expiresAt)
    }

    @Test
    fun `force 刷新跳过缓存并回写新结果`() = runTest {
        stable()
        responses = mutableListOf(200 to RELEASE_SAME_VERSION_JSON)

        val fresh = stable(force = true)
        assertEquals(2, requests)
        assertTrue(fresh is ReleaseCheck.Releases)
        assertFalse((fresh as ReleaseCheck.Releases).hasUpdate)
        assertTrue(dao.rows.values.single().payload.contains("\"tag_name\":\"android-jpc-v0.1.0-debug\""))

        // 刷新后的结果继续被非 force 检查命中
        stable()
        assertEquals(2, requests)
    }

    @Test
    fun `请求失败不写缓存 下次仍回源`() = runTest {
        responses = mutableListOf(500 to "{}")
        assertTrue(stable() is ReleaseCheck.Failed)
        assertTrue("失败不落缓存", dao.rows.isEmpty())
        val afterFirst = requests
        assertTrue("代理 + 直连都试过", afterFirst > 0)

        responses = mutableListOf(500 to "{}")
        assertTrue(stable() is ReleaseCheck.Failed)
        assertTrue("失败后没有缓存可命中，下次必须回源", requests > afterFirst)
    }

    @Test
    fun `坏缓存按未命中处理并清掉坏行`() = runTest {
        stable()
        val key = dao.rows.keys.single()
        dao.rows[key] = dao.rows.getValue(key).copy(payload = "{not-json")

        val again = stable()
        assertEquals(2, requests)
        assertTrue(again is ReleaseCheck.Releases)
        assertEquals("android-jpc-v9.9.9", (again as ReleaseCheck.Releases).releases.single().tagName)
        assertFalse(dao.rows.getValue(key).payload.contains("not-json"))
    }

    @Test
    fun `未接缓存时每次都回源`() = runTest {
        val client = client()
        checkRelease(client, currentVersion, cache = null)
        checkRelease(client, currentVersion, cache = null)
        assertEquals(2, requests)
        assertTrue(dao.rows.isEmpty())
    }

    @Test
    fun `正式版缓存保留列表且最多 5 条`() = runTest {
        val tags = listOf("1.0.0", "1.0.1", "1.0.2", "1.0.3", "1.0.4", "1.0.5", "1.0.6").reversed()
        val json = tags.joinToString(",", "[", "]") { tag ->
            """{"tag_name":"android-jpc-v$tag","name":"$tag","draft":false,"prerelease":false}"""
        }
        responses = mutableListOf(200 to json)

        val result = stable() as ReleaseCheck.Releases
        assertEquals(
            listOf(
                "android-jpc-v1.0.6",
                "android-jpc-v1.0.5",
                "android-jpc-v1.0.4",
                "android-jpc-v1.0.3",
                "android-jpc-v1.0.2",
            ),
            result.releases.map { it.tagName },
        )
        assertEquals(5, parseStableReleases(dao.rows.values.single().payload).size)
        stable()
        assertEquals(1, requests)
    }

    @Test
    fun `开发版列表同样进缓存 404 清掉旧缓存且不写`() = runTest {
        responses = mutableListOf(200 to DEV_RELEASE_JSON)
        val first = dev()
        assertEquals(1, requests)
        assertTrue(first is DevReleaseCheck.Releases)
        assertEquals(
            listOf("android-jpc-dev-20261225-141005"),
            (first as DevReleaseCheck.Releases).releases.map { it.tagName },
        )
        assertEquals(DEV_RELEASE_CACHE_KEY, dao.rows.values.single().key)
        assertEquals(RELEASE_CACHE_SCOPE, dao.rows.values.single().scope)

        dev()
        assertEquals(1, requests)

        responses = mutableListOf(404 to "{}")
        val missing = dev(force = true)
        assertTrue("代理 404 后还会回直连，所以增量是 2", requests > 2)
        assertEquals(DevReleaseCheck.NotFound, missing)
        assertTrue("404 时旧缓存要清掉，否则刚发的开发版会被挡 6 小时", dao.rows.isEmpty())
    }

    private companion object {
        // 正式版检查拉的是 /releases 列表，并筛选 android-jpc-v* 正式版；混入 web 正式版验证不会被误选
        const val RELEASE_JSON = """[{"tag_name":"web-9.9.9","name":"Web","draft":false,"prerelease":false},""" +
            """{"tag_name":"android-jpc-v9.9.9","name":"9.9.9","body":"更新说明",""" +
            """"html_url":"https://github.com/AgMonk/NGA-Next/releases/tag/android-jpc-v9.9.9",""" +
            """"published_at":"2026-12-18T00:00:00Z","draft":false,"prerelease":false,""" +
            """"assets":[{"name":"NGA-Next-9.9.9.apk",""" +
            """"browser_download_url":"https://github.com/a/b.apk"}]}]"""

        const val RELEASE_SAME_VERSION_JSON = """[{"tag_name":"android-jpc-v0.1.0-debug","name":"0.1.0-debug","body":"",""" +
            """"html_url":"https://github.com/AgMonk/NGA-Next/releases/tag/android-jpc-v0.1.0-debug",""" +
            """"draft":false,"prerelease":false}]"""

        const val DEV_RELEASE_JSON = """[{"tag_name":"android-jpc-dev-20261225-141005","name":"Android 开发版 2026-12-25 14:10:05",""" +
            """"body":"开发版构建","draft":false,"prerelease":true,""" +
            """"html_url":"https://github.com/AgMonk/NGA-Next/releases/tag/android-jpc-dev-20261225-141005",""" +
            """"published_at":"2026-12-25T06:10:05Z",""" +
            """"assets":[{"name":"NGA-Next-dev.apk","browser_download_url":"https://github.com/a/dev.apk"}]}]"""
    }
}
