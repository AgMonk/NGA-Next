package com.nga.next.ui.settings

import com.nga.next.database.GithubProxyEntity
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/** 更新页代理地址配置纯逻辑：规范化 / 拼接 / 排序 / 选择与候选顺序 / 自动测速间隔 / 测速判定。 */
class GithubProxyTest {

    private fun entity(
        id: Long,
        label: String,
        prefix: String,
        latencyMs: Long? = null,
        testedAt: Long? = null,
    ) = GithubProxyEntity(
        id = id,
        label = label,
        prefix = prefix,
        latencyMs = latencyMs,
        testedAt = testedAt,
        createdAt = 0L,
    )

    @Test
    fun `normalizesPrefixWithSchemeAndTrailingSlash`() {
        assertEquals("https://v4.gh-proxy.org/", normalizeGithubProxyPrefix("v4.gh-proxy.org"))
        assertEquals("https://gh-proxy.org/", normalizeGithubProxyPrefix(" https://gh-proxy.org "))
        assertEquals("https://example.com/gh/", normalizeGithubProxyPrefix("https://example.com/gh"))
        assertEquals("http://example.com/", normalizeGithubProxyPrefix("http://example.com"))
    }

    @Test
    fun `rejectsInvalidPrefix`() {
        assertNull(normalizeGithubProxyPrefix(""))
        assertNull(normalizeGithubProxyPrefix("   "))
        assertNull(normalizeGithubProxyPrefix("ftp://example.com/"))
        assertNull(normalizeGithubProxyPrefix("not a url"))
    }

    @Test
    fun `buildsProxyUrlWithoutDoublingPrefix`() {
        val apk = "https://github.com/AgMonk/NGA-Next/releases/download/v1/a.apk"
        assertEquals("https://v4.gh-proxy.org/$apk", buildGithubProxyUrl("https://v4.gh-proxy.org/", apk))
        assertEquals("https://v4.gh-proxy.org/$apk", buildGithubProxyUrl("https://v4.gh-proxy.org", apk))
        assertEquals(
            "https://v4.gh-proxy.org/$apk",
            buildGithubProxyUrl("https://v4.gh-proxy.org/", "https://v4.gh-proxy.org/$apk"),
        )
    }

    @Test
    fun `sortsReachableAscendingThenUnreachable`() {
        val list = listOf(
            entity(1, "unreachable", "https://a/", latencyMs = null, testedAt = 100L),
            entity(2, "slow", "https://b/", latencyMs = 300L, testedAt = 100L),
            entity(3, "untested", "https://c/", latencyMs = null, testedAt = null),
            entity(4, "fast", "https://d/", latencyMs = 80L, testedAt = 100L),
        )
        val sorted = sortGithubProxiesForDisplay(list)
        assertEquals(listOf("fast", "slow", "unreachable", "untested"), sorted.map { it.label })
    }

    @Test
    fun `selectedPrefixResolutionPrefersStoredThenFastestReachableThenFirst`() {
        val list = listOf(
            entity(1, "unreachable", "https://a/", latencyMs = null, testedAt = 100L),
            entity(2, "slow", "https://b/", latencyMs = 300L, testedAt = 100L),
            entity(3, "fast", "https://d/", latencyMs = 80L, testedAt = 100L),
        )
        assertEquals("https://a/", resolveSelectedProxyPrefix(list, "https://a/"))
        assertEquals("https://d/", resolveSelectedProxyPrefix(list, "deleted"))
        assertEquals("https://d/", resolveSelectedProxyPrefix(list, null))
        val allUnreachable = list.map { it.copy(latencyMs = null) }
        assertEquals("https://a/", resolveSelectedProxyPrefix(allUnreachable, null))
        assertNull(resolveSelectedProxyPrefix(emptyList(), null))
    }

    @Test
    fun `autoTestNeedsPerAddressOneHourInterval`() {
        val hour = PROXY_AUTO_TEST_INTERVAL_MS
        val now = 10L * hour
        assertTrue(entity(1, "a", "https://a/", testedAt = null).needsAutoTest(now))
        assertFalse(entity(1, "a", "https://a/", testedAt = now - hour + 1).needsAutoTest(now))
        assertTrue(entity(1, "a", "https://a/", testedAt = now - hour).needsAutoTest(now))
        assertTrue(entity(1, "a", "https://a/", latencyMs = null, testedAt = now - hour).needsAutoTest(now))
    }

    @Test
    fun `releaseRequestUrlsSelectedThenOtherReachableAscendingThenDirect`() {
        val list = listOf(
            entity(1, "selected", "https://sel/", latencyMs = 500L, testedAt = 1L),
            entity(2, "slow", "https://slow/", latencyMs = 300L, testedAt = 1L),
            entity(3, "fast", "https://fast/", latencyMs = 80L, testedAt = 1L),
            entity(4, "dead", "https://dead/", latencyMs = null, testedAt = 1L),
            entity(5, "untested", "https://untested/", latencyMs = null, testedAt = null),
        )
        val api = "https://api.github.com/repos/AgMonk/NGA-Next/releases?per_page=30"
        val urls = releaseRequestUrls(api, list, "https://sel/")
        assertEquals(
            listOf(
                "https://sel/$api",
                "https://fast/$api",
                "https://slow/$api",
                api,
            ),
            urls,
        )
    }

    private fun stubClient(handler: (Int) -> Int): OkHttpClient {
        val counter = AtomicInteger(0)
        return OkHttpClient.Builder()
            .addInterceptor { chain ->
                val index = counter.getAndIncrement()
                val code = handler(index)
                if (code < 0) throw IOException("boom")
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("stub")
                    .body("{}".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
    }

    @Test
    fun `latencyRequiresAtLeastThreeSuccessesOfFourAndAveragesSuccesses`() = runBlocking {
        var now = 0L
        val clock: () -> Long = {
            now += 9_000_000L
            now
        }
        val allOk = measureGithubProxyLatency(
            client = stubClient { 200 },
            prefix = "https://ok/",
            nowNanos = clock,
        )
        assertEquals(9L, allOk)

        val threeOfFour = measureGithubProxyLatency(
            client = stubClient { index -> if (index == 1) 500 else 200 },
            prefix = "https://partial/",
        )
        assertTrue(threeOfFour != null)

        val twoOfFour = measureGithubProxyLatency(
            client = stubClient { index -> if (index < 2) 500 else 200 },
            prefix = "https://few/",
        )
        assertNull(twoOfFour)
    }

    @Test
    fun `latencyTreatsExceptionAsFailure`() = runBlocking {
        val result = measureGithubProxyLatency(
            client = stubClient { -1 },
            prefix = "https://broken/",
        )
        assertNull(result)
    }
}