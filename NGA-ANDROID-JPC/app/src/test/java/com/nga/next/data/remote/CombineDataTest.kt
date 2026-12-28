package com.nga.next.data.remote

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [CombineData] 解析 / [resolveBaseUrl] 归一 / [CombineDataRepository] 缓存链路。
 *
 * 网络由 [FakeFetcher] 替身：不碰 OkHttp / Android，断网与 404 都用 Failed 分支钉住；
 * 缓存走内存 [InMemoryRemoteCacheStore]，TTL 由注入时钟控制。
 */
class CombineDataTest {

    private val combineUrl = RemoteAssetConfig.COMBINE_DATA_URL

    /** 官方 combine.js 头部样例（摘自 `NGA-OFFICIAL-JS/data/combine.js:3-10`）。 */
    private val sampleScript = """
        ;var __LOAD_BBS_DS_12 = 1;
        ;var __UICON_BASE = '/proxy/cache_attach/ficon';
        ;var __UFICON=[ -2342912,"?500",639,"?487" ];
        ;var __USICON=[ 11291877,"?665" ];
        ;var __UFIMG_BASE = '/proxy/cache_attach/ftitle';
        ;var __UFIMG=function(k,a){var b=[1,'',0,190,'',0,''];return b;};
        ;var __USIMG=__UFIMG;
        ;var __UFIMGS=[ "fs540",1,"fs540.YYglLA.200925.jpg" ];
    """.trimIndent()

    private class FakeFetcher(
        private val outcomes: Map<String, FetchOutcome>,
    ) : RemoteAssetFetcher {
        val calls = mutableListOf<String>()
        override suspend fun fetch(url: String, ifNoneMatch: String?): FetchOutcome {
            calls += url
            return outcomes[url] ?: FetchOutcome.Failed(IllegalStateException("no stub: $url"))
        }
    }

    private fun repo(
        fetcher: RemoteAssetFetcher,
        cache: RemoteJsonCache = RemoteJsonCache(InMemoryRemoteCacheStore(), ttlMillis = 100_000),
    ) = CombineDataRepository(fetcher, cache)

    // ---- 脚本解析 ----

    @Test
    fun `parse sample extracts base constants and ignores arrays functions identifiers`() {
        val data = CombineData.parse(sampleScript)!!

        assertEquals("/proxy/cache_attach/ficon", data.uiConBase)
        assertEquals("/proxy/cache_attach/ftitle", data.ufImgBase)
        assertEquals("/proxy/cache_attach/ficon", data.rawConstants["__UICON_BASE"])
        assertEquals("/proxy/cache_attach/ftitle", data.rawConstants["__UFIMG_BASE"])
        // 数字字面量 / 标识符引用 / 数组 / 函数体不进 rawConstants
        assertNull(data.rawConstants["__LOAD_BBS_DS_12"])
        assertNull(data.rawConstants["__USIMG"])
        assertNull(data.rawConstants["__UFICON"])
        assertNull(data.rawConstants["__UFIMGS"])
    }

    @Test
    fun `parse accepts double quotes and extra whitespace`() {
        val script = """
            var   __UICON_BASE   =   "/proxy/cache_attach/ficon"   ;
            var __UFIMG_BASE='/proxy/cache_attach/ftitle';
        """.trimIndent()
        val data = CombineData.parse(script)!!

        assertEquals("/proxy/cache_attach/ficon", data.uiConBase)
        assertEquals("/proxy/cache_attach/ftitle", data.ufImgBase)
        assertEquals(2, data.rawConstants.size)
    }

    @Test
    fun `parse missing constants returns empty data without throwing`() {
        val script = ";var __UFICON=[ -2342912,\"?500\" ];var __USIMG=__UFIMG;"
        val data = CombineData.parse(script)!!

        assertEquals("", data.uiConBase)
        assertEquals("", data.ufImgBase)
        assertTrue(data.rawConstants.isEmpty())
    }

    @Test
    fun `parse blank and null return null`() {
        assertNull(CombineData.parse(""))
        assertNull(CombineData.parse("   "))
        assertNull(CombineData.parse(null))
    }

    @Test
    fun `parse bad script falls back to empty data without throwing`() {
        val data = CombineData.parse("{oops not a script;")!!

        assertEquals("", data.uiConBase)
        assertEquals("", data.ufImgBase)
        assertTrue(data.rawConstants.isEmpty())
    }

    // ---- 基础路径归一 ----

    @Test
    fun `resolveBaseUrl resolves relative absolute and protocol relative`() {
        assertEquals(
            "https://img4.nga.cn/proxy/cache_attach/ficon",
            resolveBaseUrl("/proxy/cache_attach/ficon"),
        )
        assertEquals(
            "https://img4.nga.cn/common_res/x.js",
            resolveBaseUrl("https://img4.nga.cn/common_res/x.js"),
        )
        assertEquals(
            "http://img4.nga.cn/x",
            resolveBaseUrl("http://img4.nga.cn/x"),
        )
        assertEquals(
            "https://img4.nga.cn/proxy/y",
            resolveBaseUrl("//img4.nga.cn/proxy/y"),
        )
        assertEquals(
            "https://img4.nga.cn/proxy/z",
            resolveBaseUrl("proxy/z"),
        )
        assertEquals("", resolveBaseUrl(""))
        assertEquals("", resolveBaseUrl("   "))
    }

    // ---- 仓库链路 ----

    @Test
    fun `remote success parses body and writes cache`() = runTest {
        val fetcher = FakeFetcher(mapOf(combineUrl to FetchOutcome.Ok(sampleScript, etag = "e1", null)))
        val cache = RemoteJsonCache(InMemoryRemoteCacheStore(), ttlMillis = 100_000)
        val result = repo(fetcher, cache).load()

        assertEquals("/proxy/cache_attach/ficon", result!!.uiConBase)
        assertEquals("/proxy/cache_attach/ftitle", result.ufImgBase)
        assertEquals(listOf(combineUrl), fetcher.calls)
        // 脚本正文原样落缓存
        assertEquals(sampleScript, cache.readExpired(CombineDataRepository.KEY)?.serialized)
    }

    @Test
    fun `fresh cache hit does not refetch`() = runTest {
        val cache = RemoteJsonCache(InMemoryRemoteCacheStore(), ttlMillis = 100_000)
        cache.put(CombineDataRepository.KEY, sampleScript)

        val fetcher = FakeFetcher(emptyMap())
        val result = repo(fetcher, cache).load()

        assertEquals("/proxy/cache_attach/ficon", result!!.uiConBase)
        assertEquals(emptyList<String>(), fetcher.calls)
    }

    @Test
    fun `fetch failure falls back to expired cached snapshot`() = runTest {
        var now = 0L
        val cache = RemoteJsonCache(InMemoryRemoteCacheStore(), ttlMillis = 1_000, clock = { now })
        cache.put(CombineDataRepository.KEY, sampleScript)
        now = 2_000 // 越过 TTL：hit 不命中，readExpired 仍能兜底

        val fetcher = FakeFetcher(mapOf(combineUrl to FetchOutcome.Failed(java.io.IOException("offline"))))
        val result = repo(fetcher, cache).load()

        assertEquals("/proxy/cache_attach/ficon", result!!.uiConBase)
        assertEquals("/proxy/cache_attach/ftitle", result.ufImgBase)
    }

    @Test
    fun `cold start fetch failure returns null without cached snapshot`() = runTest {
        val fetcher = FakeFetcher(mapOf(combineUrl to FetchOutcome.Failed(java.io.IOException("offline"))))
        val cache = RemoteJsonCache(InMemoryRemoteCacheStore(), ttlMillis = 100_000)
        val result = repo(fetcher, cache).load()

        assertNull(result)
        assertNull(cache.readExpired(CombineDataRepository.KEY))
    }

    @Test
    fun `force bypasses cache and refetches`() = runTest {
        val freshScript = ";var __UICON_BASE = '/proxy/cache_attach/fresh';var __UFIMG_BASE = '/proxy/cache_attach/ft';"
        val cache = RemoteJsonCache(InMemoryRemoteCacheStore(), ttlMillis = 100_000)
        cache.put(CombineDataRepository.KEY, sampleScript)

        val fetcher = FakeFetcher(mapOf(combineUrl to FetchOutcome.Ok(freshScript, null, null)))
        val result = repo(fetcher, cache).load(force = true)

        assertEquals("/proxy/cache_attach/fresh", result!!.uiConBase)
        assertEquals("/proxy/cache_attach/ft", result.ufImgBase)
        assertEquals(listOf(combineUrl), fetcher.calls)
        assertEquals(freshScript, cache.readExpired(CombineDataRepository.KEY)?.serialized)
    }

    @Test
    fun `remote bad script returns null and does not cache`() = runTest {
        val fetcher = FakeFetcher(mapOf(combineUrl to FetchOutcome.Ok("", null, null)))
        val cache = RemoteJsonCache(InMemoryRemoteCacheStore(), ttlMillis = 100_000)
        val result = repo(fetcher, cache).load()

        assertNull(result)
        assertNull(cache.readExpired(CombineDataRepository.KEY))
    }
}
