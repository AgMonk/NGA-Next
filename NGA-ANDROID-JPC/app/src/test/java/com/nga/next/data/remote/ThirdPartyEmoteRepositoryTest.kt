package com.nga.next.data.remote

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * [ThirdPartyEmoteRepository] 的清单解析 / 缓存命中 / 失败降级 / URL 归一。
 *
 * 网络由 [FakeFetcher] 替身：不碰 OkHttp / Android，断网与 404 都用 Failed 分支钉住。
 */
class ThirdPartyEmoteRepositoryTest {

    private val indexUrl = RemoteAssetConfig.EMOTE_INDEX_URL

    private val categoryBody = """
        {
          "name": "测试分组",
          "groups": [
            {
              "author": "a",
              "name": "g1",
              "data": [
                {"img": "./mon_202612/10/x.png", "name": "笑"}
              ]
            }
          ],
          "unknownKey": "ignore-me"
        }
    """.trimIndent()

    private val indexBody = """
        ["https://gitee.com/AgMonk/nga-common-asset/raw/master/emotes/a.json"]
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
    ) = ThirdPartyEmoteRepository(fetcher, cache)

    private fun serialize(categories: List<ThirdPartyEmoteCategory>): String =
        remoteAssetJson.encodeToString(ListSerializer(ThirdPartyEmoteCategory.serializer()), categories)

    // ---- 仓库链路 ----

    @Test
    fun `index and category resolve through repository`() = runTest {
        val categoryUrl = "https://raw.giteeusercontent.com/AgMonk/nga-common-asset/raw/master/emotes/a.json"
        val fetcher = FakeFetcher(
            mapOf(
                indexUrl to FetchOutcome.Ok(indexBody, etag = "e1", lastModified = null),
                categoryUrl to FetchOutcome.Ok(categoryBody, etag = "e2", lastModified = "Wed, 21 Oct 2015 07:28:00 GMT"),
            ),
        )
        val result = repo(fetcher).load()

        assertEquals(1, result.size)
        val group = result.first().groups.first()
        assertEquals("g1", group.name)
        val item = group.data.first()
        assertEquals("./mon_202612/10/x.png", item.img)
        assertEquals("笑", item.name)
        assertEquals(listOf(indexUrl, categoryUrl), fetcher.calls)
    }

    @Test
    fun `malformed index json returns empty list without throwing`() = runTest {
        val fetcher = FakeFetcher(mapOf(indexUrl to FetchOutcome.Ok("{not json", null, null)))
        val result = repo(fetcher).load()
        assertEquals(emptyList<ThirdPartyEmoteCategory>(), result)
        assertEquals(1, fetcher.calls.size)
    }

    @Test
    fun `cold start fetch failure returns empty list`() = runTest {
        val fetcher = FakeFetcher(mapOf(indexUrl to FetchOutcome.Failed(java.io.IOException("offline"))))
        val cache = RemoteJsonCache(InMemoryRemoteCacheStore(), ttlMillis = 100_000)
        val result = repo(fetcher, cache).load()
        assertEquals(emptyList<ThirdPartyEmoteCategory>(), result)
        assertNull(cache.readExpired(ThirdPartyEmoteRepository.KEY_INDEX))
    }

    @Test
    fun `fetch failure falls back to expired cached snapshot`() = runTest {
        val seeded = listOf(parseEmoteCategory(categoryBody)!!)
        var now = 0L
        val cache = RemoteJsonCache(InMemoryRemoteCacheStore(), ttlMillis = 1_000, clock = { now })
        cache.put(ThirdPartyEmoteRepository.KEY_INDEX, serialize(seeded))
        now = 2_000 // 越过 TTL：hit 不命中，readExpired 仍能兜底

        val fetcher = FakeFetcher(mapOf(indexUrl to FetchOutcome.Failed(java.io.IOException("offline"))))
        val result = repo(fetcher, cache).load()

        assertEquals(seeded.size, result.size)
        assertEquals("g1", result.first().groups.first().name)
    }

    @Test
    fun `fresh cache hit does not refetch`() = runTest {
        val seeded = listOf(parseEmoteCategory(categoryBody)!!)
        val cache = RemoteJsonCache(InMemoryRemoteCacheStore(), ttlMillis = 100_000)
        cache.put(ThirdPartyEmoteRepository.KEY_INDEX, serialize(seeded))

        val fetcher = FakeFetcher(emptyMap())
        val result = repo(fetcher, cache).load()

        assertEquals(seeded.size, result.size)
        assertEquals(emptyList<String>(), fetcher.calls)
    }

    @Test
    fun `one category fetch fails others are kept`() = runTest {
        val first = "https://raw.giteeusercontent.com/AgMonk/nga-common-asset/raw/master/emotes/a.json"
        val second = "https://raw.giteeusercontent.com/AgMonk/nga-common-asset/raw/master/emotes/b.json"
        val fetcher = FakeFetcher(
            mapOf(
                indexUrl to FetchOutcome.Ok(
                    """["$first", "$second"]""",
                    null,
                    null,
                ),
                first to FetchOutcome.Failed(java.io.IOException("404")),
                second to FetchOutcome.Ok(categoryBody, null, null),
            ),
        )
        val result = repo(fetcher).load()
        assertEquals(1, result.size)
        assertEquals("g1", result.first().groups.first().name)
    }

    // ---- 索引解析 ----

    @Test
    fun `parse index filters non-string elements and blanks`() {
        val json = """["https://gitee.com/a/b/raw/master/em/x.json", 123, "", "   "]"""
        assertEquals(
            listOf("https://gitee.com/a/b/raw/master/em/x.json"),
            parseEmoteIndex(json),
        )
    }

    @Test
    fun `parse index malformed returns empty`() {
        assertEquals(emptyList<String>(), parseEmoteIndex("not-an-array"))
        assertEquals(emptyList<String>(), parseEmoteIndex(""))
    }

    // ---- 分类解析 ----

    @Test
    fun `parse category ignores unknown keys and fills defaults`() {
        val category = parseEmoteCategory(categoryBody)!!
        assertEquals("测试分组", category.name)
        assertEquals(1, category.groups.size)
        assertEquals("a", category.groups.first().author)
    }

    @Test
    fun `parse category blank name and empty groups returns null`() {
        assertNull(parseEmoteCategory("""{"name": "  ", "groups": []}"""))
        assertNull(parseEmoteCategory("{broken"))
    }

    @Test
    fun `decode categories bad serialized returns empty`() {
        assertEquals(emptyList<ThirdPartyEmoteCategory>(), decodeCategories("{{{"))
    }

    // ---- URL 归一 ----

    @Test
    fun `normalize gitee raw url rewritten to raw host`() {
        assertEquals(
            "https://raw.giteeusercontent.com/AgMonk/nga-common-asset/raw/master/emotes/a.json",
            normalizeEmoteUrl("https://gitee.com/AgMonk/nga-common-asset/raw/master/emotes/a.json"),
        )
    }

    @Test
    fun `normalize preserves raw host upgrades http and protocol relative`() {
        assertEquals(
            "https://raw.giteeusercontent.com/x/y/raw/master/z.json",
            normalizeEmoteUrl("http://raw.giteeusercontent.com/x/y/raw/master/z.json"),
        )
        assertEquals(
            "https://raw.giteeusercontent.com/x/y/raw/master/z.json",
            normalizeEmoteUrl("//raw.giteeusercontent.com/x/y/raw/master/z.json"),
        )
    }

    @Test
    fun `normalize rejects blank non http and missing segments`() {
        assertNull(normalizeEmoteUrl(""))
        assertNull(normalizeEmoteUrl("   "))
        assertNull(normalizeEmoteUrl("ftp://gitee.com/a/b/raw/master/x.json"))
        assertNull(normalizeEmoteUrl("https://gitee.com/owner"))
        assertNull(normalizeEmoteUrl("https://gitee.com/owner/repo/raw"))
    }
}
