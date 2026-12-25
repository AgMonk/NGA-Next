package com.nga.next.ui.settings

import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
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
import java.time.ZoneId

/**
 * 版本比较 / Release JSON 解析 / 新旧判定 / 开发版启动提醒拦截（B1.9 / B7.4）。
 *
 * 纯 JVM 单测，不依赖 Robolectric / Android 框架；网络层用本地 OkHttp 拦截器桩验证。 */
class AppReleaseTest {

    // ---------- compareVersions：6 例 ----------

    @Test
    fun `tenDotTenIsGreaterThanNine`() {
        assertTrue(compareVersions("1.2.10", "1.2.9") > 0)
    }

    @Test
    fun `vPrefixIgnoredEqualVersions`() {
        assertEquals(0, compareVersions("v1.2.0", "1.2.0"))
        assertEquals(0, compareVersions("V1.2.0", "v1.2.0"))
    }

    @Test
    fun `betaSuffixIsPrereleaseLowerThanRelease`() {
        assertTrue(compareVersions("1.2.10-beta", "1.2.10") < 0)
        assertTrue(compareVersions("1.2.10-debug", "1.2.10") < 0)
    }

    @Test
    fun `releaseIsHigherThanPrerelease`() {
        assertTrue(compareVersions("1.2.10", "1.2.10-debug") > 0)
    }

    @Test
    fun `missingSegmentsPaddedWithZero`() {
        assertEquals(0, compareVersions("1.2", "1.2.0"))
        assertTrue(compareVersions("1.2.1", "1.2") > 0)
    }

    @Test
    fun `illegalVersionStringsDoNotCrashOrFalselyBump`() {
        // 非版本串数字段按 0 参与比较：latest < 0.1.0
        assertTrue(compareVersions("latest", "0.1.0") < 0)
        // 两个非法串相等，不抛异常
        assertEquals(0, compareVersions("latest", "latest"))
        assertEquals(0, compareVersions("", ""))
    }

    // ---------- parseRelease：4 例 ----------

    @Test
    fun `parsesNormalReleaseJsonWithApkAsset`() {
        val json = """
            {
              "tag_name": "v0.2.0",
              "name": "NGA-Next 0.2.0",
              "body": "更新说明正文",
              "html_url": "https://github.com/AgMonk/NGA-Next/releases/tag/v0.2.0",
              "assets": [
                {"name": "NGA-Next.apk", "browser_download_url": "https://github.com/AgMonk/NGA-Next/releases/download/v0.2.0/NGA-Next.apk"},
                {"name": "source.zip", "browser_download_url": "https://github.com/AgMonk/NGA-Next/releases/download/v0.2.0/source.zip"}
              ],
              "published_at": "2026-12-15T10:00:00Z"
            }
        """.trimIndent()

        val release = parseRelease(json)
        requireNotNull(release)
        assertEquals("v0.2.0", release.tagName)
        assertEquals("NGA-Next 0.2.0", release.name)
        assertEquals("更新说明正文", release.body)
        assertEquals("https://github.com/AgMonk/NGA-Next/releases/tag/v0.2.0", release.htmlUrl)
        assertEquals("2026-12-15T10:00:00Z", release.publishedAt)
        assertEquals(
            "https://github.com/AgMonk/NGA-Next/releases/download/v0.2.0/NGA-Next.apk",
            release.apkAssetUrl,
        )
    }

    @Test
    fun `missingAssetsReturnsNullApkUrl`() {
        val json = """
            {
              "tag_name": "0.1.0",
              "name": "首个版本",
              "body": "说明",
              "html_url": "https://github.com/AgMonk/NGA-Next/releases/tag/0.1.0"
            }
        """.trimIndent()

        val release = parseRelease(json)
        requireNotNull(release)
        assertEquals("0.1.0", release.tagName)
        assertNull(release.apkAssetUrl)
    }

    @Test
    fun `emptyOrMissingTagReturnsNull`() {
        assertNull(parseRelease(""))
        assertNull(parseRelease("{}"))
        assertNull(parseRelease("""{"tag_name": "  "}"""))
    }

    @Test
    fun `nonJsonTextReturnsNull`() {
        assertNull(parseRelease("not a json"))
        assertNull(parseRelease("[1, 2, 3]"))
        assertNull(parseRelease("null"))
    }

    // ---------- 资产下载次数与发布时间时区换算 ----------

    @Test
    fun `parsesApkAssetDownloadCount`() {
        val json = """
            {
              "tag_name": "v0.2.0",
              "name": "NGA-Next 0.2.0",
              "assets": [
                {"name": "source.zip", "browser_download_url": "https://github.com/a/source.zip", "download_count": 999},
                {"name": "NGA-Next.apk", "browser_download_url": "https://github.com/a/NGA-Next.apk", "download_count": 42}
              ]
            }
        """.trimIndent()

        val release = parseRelease(json)
        requireNotNull(release)
        // 下载次数取 APK 资产自己的计数，不取其它资产
        assertEquals(42, release.apkDownloadCount)
        assertEquals("https://github.com/a/NGA-Next.apk", release.apkAssetUrl)
    }

    @Test
    fun `missingDownloadCountOrApkAssetReturnsNullCount`() {
        val noCount = parseRelease(
            """{"tag_name":"v0.2.0","assets":[{"name":"NGA-Next.apk","browser_download_url":"https://github.com/a/NGA-Next.apk"}]}""",
        )
        requireNotNull(noCount)
        assertNull(noCount.apkDownloadCount)

        val noApk = parseRelease(
            """{"tag_name":"v0.2.0","assets":[{"name":"source.zip","browser_download_url":"https://github.com/a/source.zip","download_count":7}]}""",
        )
        requireNotNull(noApk)
        assertNull(noApk.apkDownloadCount)
    }

    @Test
    fun `formatReleaseTimeConvertsUtcToSystemZone`() {
        // GitHub 返回 UTC（Z 结尾）：东八区应显示 +8 小时
        assertEquals(
            "2026-12-15 18:00",
            formatReleaseTime("2026-12-15T10:00:00Z", ZoneId.of("Asia/Shanghai")),
        )
        // 同一时刻在 UTC 下保持原值
        assertEquals(
            "2026-12-15 10:00",
            formatReleaseTime("2026-12-15T10:00:00Z", ZoneId.of("UTC")),
        )
        // 已带其他偏移的串同样换算到目标时区（不是简单截断）
        assertEquals(
            "2026-12-15 18:00",
            formatReleaseTime("2026-12-15T04:00:00-06:00", ZoneId.of("Asia/Shanghai")),
        )
    }

    @Test
    fun `formatReleaseTimeHandlesBlankAndInvalidSafely`() {
        assertNull(formatReleaseTime(null))
        assertNull(formatReleaseTime(""))
        assertNull(formatReleaseTime("   "))
        // 非 ISO 串不崩、原样返回，不丢信息
        assertEquals("刚刚发布", formatReleaseTime("刚刚发布", ZoneId.of("Asia/Shanghai")))
    }

    // ---------- isNewer：4 例 ----------

    @Test
    fun `newerRemoteVersionReturnsTrue`() {
        assertTrue(isNewer("0.2.0", "0.1.0"))
        assertTrue(isNewer("v0.2.1", "0.2.0"))
    }

    @Test
    fun `sameVersionIsNotNewer`() {
        assertFalse(isNewer("0.1.0", "0.1.0"))
        assertFalse(isNewer("v0.1.0", "0.1.0"))
    }

    @Test
    fun `olderRemoteVersionReturnsFalse`() {
        assertFalse(isNewer("0.1.0", "0.2.0"))
    }

    @Test
    fun `illegalOrEmptyTagNotNewer`() {
        assertFalse(isNewer("latest", "0.1.0"))
        assertFalse(isNewer("", "0.1.0"))
        assertFalse(isNewer("0.1.0", "latest"))
    }

    @Test
    fun `prefixedAndroidStableTagIsComparedByVersionCore`() {
        // 实际发布的正式版 tag 带产品前缀和连字符：android-jpc-v0.1.0
        assertTrue(isNewer("android-jpc-v0.1.0", "0.1.0-debug"))
        assertFalse(isNewer("android-jpc-v0.1.0", "0.1.0"))
        assertEquals(0, compareVersions("android-jpc-v0.1.0", "0.1.0"))
        assertTrue(compareVersions("android-jpc-v0.2.0", "android-jpc-v0.1.10") > 0)
        assertTrue(isNewer("android-jpc-v0.2.0", "0.1.0-debug"))
        assertFalse(isNewer("android-jpc-v0.1.0", "0.1.1-debug"))
    }

    @Test
    fun `parseLatestStableReleaseSkipsDraftPrereleaseAndOtherProducts`() {
        val json = """
            [
              {"tag_name": "web-0.9.0", "name": "Web 0.9.0", "draft": false, "prerelease": false},
              {"tag_name": "android-jpc-dev", "name": "开发版", "draft": false, "prerelease": true},
              {"tag_name": "android-jpc-v0.2.0", "name": "草稿", "draft": true, "prerelease": false},
              {
                "tag_name": "android-jpc-v0.1.0",
                "name": "NGA-Next Android 0.1.0",
                "draft": false,
                "prerelease": false,
                "assets": [{"name": "NGA-Next-0.1.0.apk", "browser_download_url": "https://github.com/AgMonk/NGA-Next/releases/download/android-jpc-v0.1.0/NGA-Next-0.1.0.apk"}]
              },
              {"tag_name": "web-0.1.2", "name": "Web 0.1.2", "draft": false, "prerelease": false}
            ]
        """.trimIndent()

        val release = parseLatestStableRelease(json)
        requireNotNull(release)
        assertEquals("android-jpc-v0.1.0", release.tagName)
        assertEquals(
            "https://github.com/AgMonk/NGA-Next/releases/download/android-jpc-v0.1.0/NGA-Next-0.1.0.apk",
            release.apkAssetUrl,
        )
    }

    @Test
    fun `parseLatestStableReleaseReturnsNullWhenNoAndroidStableRelease`() {
        val onlyWebAndDev = """
            [
              {"tag_name": "web-0.1.2", "draft": false, "prerelease": false},
              {"tag_name": "android-jpc-dev", "draft": false, "prerelease": true}
            ]
        """.trimIndent()
        assertNull(parseLatestStableRelease(onlyWebAndDev))
        assertNull(parseLatestStableRelease("not a json"))
        assertNull(parseLatestStableRelease("[]"))
    }

    @Test
    fun `parseStableReleasesKeepsUpToFiveRecentAndroidStableReleases`() {
        val items = buildList {
            add("""{"tag_name":"web-9.9.9","draft":false,"prerelease":false}""")
            add("""{"tag_name":"android-jpc-dev","draft":false,"prerelease":true}""")
            add("""{"tag_name":"android-jpc-v9.9.9","draft":true,"prerelease":false}""")
            for (minor in 7 downTo 2) {
                add(
                    """{"tag_name":"android-jpc-v0.$minor.0","name":"0.$minor.0","draft":false,"prerelease":false}""",
                )
            }
        }
        val json = items.joinToString(",", "[", "]")

        val result = parseStableReleases(json)
        assertEquals(
            listOf(
                "android-jpc-v0.7.0",
                "android-jpc-v0.6.0",
                "android-jpc-v0.5.0",
                "android-jpc-v0.4.0",
                "android-jpc-v0.3.0",
            ),
            result.map { it.tagName },
        )
        assertEquals(2, parseStableReleases(json, limit = 2).size)
        assertEquals(emptyList<GithubRelease>(), parseStableReleases("not a json"))
    }

    @Test
    fun `isDevVersionDetectsDebugAndPrereleaseSuffixes`() {
        assertTrue(isDevVersion("0.1.0-debug"))
        assertTrue(isDevVersion("0.1.0-dev"))
        assertFalse(isDevVersion("0.1.0"))
        assertFalse(isDevVersion("v0.1.0"))
        assertFalse(isDevVersion("latest"))
    }

    @Test
    fun `devVersionNeverReportsStableUpdate`() {
        val newer = listOf(GithubRelease(tagName = "android-jpc-v9.9.9"))
        assertFalse(ReleaseCheck.Releases("0.1.0-debug", newer).hasUpdate)
        assertFalse(ReleaseCheck.Releases("0.1.0-dev", newer).hasUpdate)
        assertTrue(ReleaseCheck.Releases("0.1.0", newer).hasUpdate)
        assertFalse(ReleaseCheck.Releases("9.9.9", newer).hasUpdate)
    }

    @Test
    fun `checkOnStartupSkipsRequestAndReturnsNullForDevVersion`() = runBlocking {
        var requests = 0
        val client = stubClient(STABLE_LIST_JSON) { requests++ }
        assertNull(checkOnStartup(client, "0.1.0-debug"))
        assertEquals(0, requests)
    }

    @Test
    fun `checkOnStartupReturnsNewerStableReleaseForReleaseVersion`() = runBlocking {
        var requests = 0
        val client = stubClient(STABLE_LIST_JSON) { requests++ }
        val found = checkOnStartup(client, "0.1.0")
        assertEquals(1, requests)
        assertEquals("android-jpc-v0.2.0", found?.tagName)
    }

    @Test
    fun `checkOnStartupReturnsNullWhenReleaseVersionIsUpToDate`() = runBlocking {
        val client = stubClient(STABLE_LIST_JSON) {}
        assertNull(checkOnStartup(client, "0.2.0"))
        assertNull(checkOnStartup(client, "0.3.0"))
    }

    private fun stubClient(body: String, onRequest: () -> Unit): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(
                Interceptor { chain ->
                    onRequest()
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("stub")
                        .body(body.toResponseBody("application/json".toMediaType()))
                        .build()
                }
            )
            .build()

    // ---------- 开发版与代理（仓库内既有 v4.gh-proxy.org 前缀）----------

    @Test
    fun `devTagIsNotTreatedAsNewerStableVersion`() {
        // 开发版时间戳 tag 不参与正式版更新提示
        assertFalse(isNewer("${DEV_RELEASE_TAG_PREFIX}20261225-143005", "0.1.0"))
        assertFalse(isNewer("${DEV_RELEASE_TAG_PREFIX}20261225-143005", "0.1.0-debug"))
    }

    @Test
    fun `devReleasesUrlListsReleasesForFiltering`() {
        assertEquals("android-jpc-dev-", DEV_RELEASE_TAG_PREFIX)
        assertEquals("$GITHUB_API_REPO_URL/releases?per_page=30", DEV_RELEASES_URL)
    }

    @Test
    fun `parseDevReleasesKeepsUpToFiveRecentTimestampedPrereleases`() {
        val items = buildList {
            add("""{"tag_name":"web-9.9.9","draft":false,"prerelease":false}""")
            add("""{"tag_name":"android-jpc-v9.9.9","draft":false,"prerelease":false}""")
            add("""{"tag_name":"android-jpc-dev","draft":false,"prerelease":true}""")
            add("""{"tag_name":"android-jpc-dev-20261225-150000","draft":true,"prerelease":true}""")
            add("""{"tag_name":"android-jpc-dev-20261225-160000","draft":false,"prerelease":false}""")
            add("""{"tag_name":"android-jpc-dev-not-a-time","draft":false,"prerelease":true}""")
            for (minute in 20 downTo 10 step 2) {
                add(
                    """{"tag_name":"android-jpc-dev-20261225-15${minute}00","name":"dev $minute","draft":false,"prerelease":true}""",
                )
            }
        }
        val json = items.joinToString(",", "[", "]")

        val result = parseDevReleases(json)
        assertEquals(
            listOf(
                "android-jpc-dev-20261225-152000",
                "android-jpc-dev-20261225-151800",
                "android-jpc-dev-20261225-151600",
                "android-jpc-dev-20261225-151400",
                "android-jpc-dev-20261225-151200",
            ),
            result.map { it.tagName },
        )
        assertEquals(2, parseDevReleases(json, limit = 2).size)
        assertEquals(emptyList<GithubRelease>(), parseDevReleases("not a json"))
    }

    @Test
    fun `parsesDevPrereleaseJsonWithFixedAssetName`() {
        val tag = "android-jpc-dev-20261218-183500"
        val json = """
            {
              "tag_name": "$tag",
              "name": "Android 开发版 2026-12-18 18:35:00",
              "body": "## 开发版构建（GitHub Actions）",
              "html_url": "https://github.com/AgMonk/NGA-Next/releases/tag/$tag",
              "prerelease": true,
              "draft": false,
              "assets": [
                {"name": "NGA-Next-dev.apk", "browser_download_url": "https://github.com/AgMonk/NGA-Next/releases/download/$tag/NGA-Next-dev.apk"}
              ],
              "published_at": "2026-12-18T10:35:00Z"
            }
        """.trimIndent()

        val release = parseRelease(json)
        requireNotNull(release)
        assertEquals(tag, release.tagName)
        assertEquals("Android 开发版 2026-12-18 18:35:00", release.name)
        assertEquals(
            "https://github.com/AgMonk/NGA-Next/releases/download/$tag/NGA-Next-dev.apk",
            release.apkAssetUrl,
        )
    }

    @Test
    fun `toGitHubProxyUrlUsesExistingRepoProxyPrefix`() {
        val direct = "https://github.com/AgMonk/NGA-Next/releases/download/android-jpc-dev-20261225-143005/NGA-Next-dev.apk"
        assertEquals(
            "https://v4.gh-proxy.org/https://github.com/AgMonk/NGA-Next/releases/download/android-jpc-dev-20261225-143005/NGA-Next-dev.apk",
            toGitHubProxyUrl(direct),
        )
        // 已带前缀不重复拼接；空串/空白原样返回
        assertEquals(toGitHubProxyUrl(direct), toGitHubProxyUrl(toGitHubProxyUrl(direct)))
        assertEquals("", toGitHubProxyUrl(""))
        assertEquals("", toGitHubProxyUrl("   "))
    }

    @Test
    fun `requestUrlsPreferProxyThenFallbackToDirect`() {
        val api = "$GITHUB_API_REPO_URL/releases/tags/android-jpc-dev-20261225-143005"
        assertEquals(
            listOf("https://v4.gh-proxy.org/$api", api),
            gitHubRequestUrls(api),
        )
        // 稳定版 / 开发版 Release 列表同样代理优先
        assertEquals(
            listOf("https://v4.gh-proxy.org/$STABLE_RELEASES_URL", STABLE_RELEASES_URL),
            gitHubRequestUrls(STABLE_RELEASES_URL),
        )
        assertEquals(
            listOf("https://v4.gh-proxy.org/$DEV_RELEASES_URL", DEV_RELEASES_URL),
            gitHubRequestUrls(DEV_RELEASES_URL),
        )
        // 已是代理地址只保留自身；空串无候选
        val proxied = toGitHubProxyUrl(api)
        assertEquals(listOf(proxied), gitHubRequestUrls(proxied))
        assertEquals(emptyList<String>(), gitHubRequestUrls("  "))
    }

    private companion object {
        const val STABLE_LIST_JSON = """[{"tag_name":"web-9.9.9","draft":false,"prerelease":false},""" +
            """{"tag_name":"android-jpc-v0.2.0","name":"Android 0.2.0","body":"更新说明",""" +
            """"html_url":"https://github.com/AgMonk/NGA-Next/releases/tag/android-jpc-v0.2.0",""" +
            """"published_at":"2026-12-20T00:00:00Z","draft":false,"prerelease":false}]"""
    }
}
