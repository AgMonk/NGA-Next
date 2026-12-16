package com.nga.next.data.remote

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * [WebAssetRepository] 的远端优先 → 缓存 → 内置 → MISSING 降级链。
 *
 * 网络由 [FakeFetcher] 替身；内置资产由 Map 读取器替身，不碰 Android Context。
 */
class WebAssetRepositoryTest {

    private class FakeFetcher(
        private val outcomes: Map<String, FetchOutcome>,
    ) : RemoteAssetFetcher {
        val calls = mutableListOf<Pair<String, String?>>()
        override suspend fun fetch(url: String, ifNoneMatch: String?): FetchOutcome {
            calls += url to ifNoneMatch
            return outcomes[url] ?: FetchOutcome.Failed(IllegalStateException("no stub: $url"))
        }
    }

    private fun cache() = RemoteJsonCache(InMemoryRemoteCacheStore(), ttlMillis = 100_000)

    @Test
    fun `remote ok resolves REMOTE and writes cache`() = runTest {
        val url = RemoteAssetConfig.BBSCODE_CORE_URL
        val fetcher = FakeFetcher(mapOf(url to FetchOutcome.Ok("core-body", etag = "c1", lastModified = null)))
        val repo = WebAssetRepository(fetcher, cache(), MapBundledAssetReader(emptyMap()))

        val first = repo.resolve(WebAssetSpecs.BBSCODE_CORE.key)
        assertEquals(WebAssetSource.REMOTE, first.source)
        assertEquals("core-body", first.content)
        assertEquals(url, first.remoteUrl)

        // 第二次走未过期缓存，不再回源
        val second = repo.resolve(WebAssetSpecs.BBSCODE_CORE.key)
        assertEquals(WebAssetSource.CACHE, second.source)
        assertEquals(1, fetcher.calls.size)
    }

    @Test
    fun `fresh cache hit resolves CACHE without fetch`() = runTest {
        val cache = cache()
        cache.put(WebAssetSpecs.COMMON_UI.key.let { "web_asset_$it" }, "ui-body", etag = "u1")
        val fetcher = FakeFetcher(emptyMap())
        val repo = WebAssetRepository(fetcher, cache, MapBundledAssetReader(emptyMap()))

        val snapshot = repo.resolve(WebAssetSpecs.COMMON_UI.key)
        assertEquals(WebAssetSource.CACHE, snapshot.source)
        assertEquals("ui-body", snapshot.content)
        assertEquals(emptyList<Pair<String, String?>>(), fetcher.calls)
    }

    @Test
    fun `remote fail falls back to expired cache`() = runTest {
        val url = RemoteAssetConfig.BBSCODE_CORE_URL
        var now = 0L
        val cache = RemoteJsonCache(InMemoryRemoteCacheStore(), ttlMillis = 1_000, clock = { now })
        cache.put("web_asset_${WebAssetSpecs.BBSCODE_CORE.key}", "stale-body", etag = "c1")
        now = 2_000
        val fetcher = FakeFetcher(mapOf(url to FetchOutcome.Failed(java.io.IOException("offline"))))
        val repo = WebAssetRepository(fetcher, cache, MapBundledAssetReader(emptyMap()))

        val snapshot = repo.resolve(WebAssetSpecs.BBSCODE_CORE.key)
        assertEquals(WebAssetSource.CACHE, snapshot.source)
        assertEquals("stale-body", snapshot.content)
    }

    @Test
    fun `remote fail no cache falls back to bundled asset`() = runTest {
        val spec = WebAssetSpec("shell.css", "https://img4.nga.cn/shell.css", "builtin/shell.css")
        val fetcher = FakeFetcher(mapOf(spec.remoteUrl!! to FetchOutcome.Failed(java.io.IOException("404"))))
        val repo = WebAssetRepository(
            fetcher,
            cache(),
            MapBundledAssetReader(mapOf("builtin/shell.css" to "css-body")),
            listOf(spec),
        )

        val snapshot = repo.resolve(spec.key)
        assertEquals(WebAssetSource.BUILTIN, snapshot.source)
        assertEquals("css-body", snapshot.content)
    }

    @Test
    fun `remote fail no bundled returns MISSING empty content`() = runTest {
        val url = RemoteAssetConfig.COMMON_UI_URL
        val fetcher = FakeFetcher(mapOf(url to FetchOutcome.Failed(java.io.IOException("offline"))))
        val repo = WebAssetRepository(fetcher, cache(), MapBundledAssetReader(emptyMap()))

        val snapshot = repo.resolve(WebAssetSpecs.COMMON_UI.key)
        assertEquals(WebAssetSource.MISSING, snapshot.source)
        assertEquals("", snapshot.content)
        assertEquals(url, snapshot.remoteUrl)
    }

    @Test
    fun `unknown key returns MISSING`() = runTest {
        val repo = WebAssetRepository(FakeFetcher(emptyMap()), cache(), MapBundledAssetReader(emptyMap()))
        val snapshot = repo.resolve("does-not-exist")
        assertEquals(WebAssetSource.MISSING, snapshot.source)
        assertEquals("", snapshot.content)
        assertNull(snapshot.remoteUrl)
    }

    @Test
    fun `304 NotModified falls back to stale cache`() = runTest {
        val url = RemoteAssetConfig.BBSCODE_CORE_URL
        var now = 0L
        val cache = RemoteJsonCache(InMemoryRemoteCacheStore(), ttlMillis = 1_000, clock = { now })
        cache.put("web_asset_${WebAssetSpecs.BBSCODE_CORE.key}", "stale-body", etag = "c1")
        now = 2_000
        val fetcher = FakeFetcher(mapOf(url to FetchOutcome.NotModified))
        val repo = WebAssetRepository(fetcher, cache, MapBundledAssetReader(emptyMap()))

        val snapshot = repo.resolve(WebAssetSpecs.BBSCODE_CORE.key)
        assertEquals(WebAssetSource.CACHE, snapshot.source)
        assertEquals("stale-body", snapshot.content)
    }

    @Test
    fun `etag from stale cache is passed to fetcher`() = runTest {
        val url = RemoteAssetConfig.BBSCODE_CORE_URL
        var now = 0L
        val cache = RemoteJsonCache(InMemoryRemoteCacheStore(), ttlMillis = 1_000, clock = { now })
        cache.put("web_asset_${WebAssetSpecs.BBSCODE_CORE.key}", "stale-body", etag = "c1")
        now = 2_000
        val fetcher = FakeFetcher(mapOf(url to FetchOutcome.Ok("fresh-body", etag = "c2", lastModified = null)))
        val repo = WebAssetRepository(fetcher, cache, MapBundledAssetReader(emptyMap()))

        repo.resolve(WebAssetSpecs.BBSCODE_CORE.key)
        assertEquals("c1", fetcher.calls.first().second)
    }
}
