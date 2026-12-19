package com.nga.next.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 版本比较 / Release JSON 解析 / 新旧判定（B1.9 / B7.4）。
 *
 * 纯 JVM 单测，不依赖 Robolectric / Android 框架；网络层 [checkOnStartup] / [checkRelease]
 * 不在此处覆盖（失败静默降级由调用方与真机验收）。
 */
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

    // ---------- 开发版与代理（仓库内既有 v4.gh-proxy.org 前缀）----------

    @Test
    fun `devTagIsNotTreatedAsNewerStableVersion`() {
        // android-jpc-dev 没有数字版本段，不能触发正式版更新提示
        assertFalse(isNewer(DEV_RELEASE_TAG, "0.1.0"))
        assertFalse(isNewer(DEV_RELEASE_TAG, "0.1.0-debug"))
    }

    @Test
    fun `devReleaseUrlPointsToRollingPrereleaseTag`() {
        assertEquals("android-jpc-dev", DEV_RELEASE_TAG)
        assertEquals(
            "https://api.github.com/repos/AgMonk/NGA-Next/releases/tags/android-jpc-dev",
            DEV_RELEASE_URL,
        )
    }

    @Test
    fun `parsesDevPrereleaseJsonWithFixedAssetName`() {
        val json = """
            {
              "tag_name": "android-jpc-dev",
              "name": "Android 开发版 2026-12-18 18:35",
              "body": "## 本地开发版构建",
              "html_url": "https://github.com/AgMonk/NGA-Next/releases/tag/android-jpc-dev",
              "prerelease": true,
              "draft": false,
              "assets": [
                {"name": "NGA-Next-dev.apk", "browser_download_url": "https://github.com/AgMonk/NGA-Next/releases/download/android-jpc-dev/NGA-Next-dev.apk"}
              ],
              "published_at": "2026-12-18T10:35:00Z"
            }
        """.trimIndent()

        val release = parseRelease(json)
        requireNotNull(release)
        assertEquals("android-jpc-dev", release.tagName)
        assertEquals("Android 开发版 2026-12-18 18:35", release.name)
        assertEquals(
            "https://github.com/AgMonk/NGA-Next/releases/download/android-jpc-dev/NGA-Next-dev.apk",
            release.apkAssetUrl,
        )
    }

    @Test
    fun `toGitHubProxyUrlUsesExistingRepoProxyPrefix`() {
        val direct = "https://github.com/AgMonk/NGA-Next/releases/download/android-jpc-dev/NGA-Next-dev.apk"
        assertEquals(
            "https://v4.gh-proxy.org/https://github.com/AgMonk/NGA-Next/releases/download/android-jpc-dev/NGA-Next-dev.apk",
            toGitHubProxyUrl(direct),
        )
        // 已带前缀不重复拼接；空串/空白原样返回
        assertEquals(toGitHubProxyUrl(direct), toGitHubProxyUrl(toGitHubProxyUrl(direct)))
        assertEquals("", toGitHubProxyUrl(""))
        assertEquals("", toGitHubProxyUrl("   "))
    }

    @Test
    fun `requestUrlsPreferProxyThenFallbackToDirect`() {
        val api = "https://api.github.com/repos/AgMonk/NGA-Next/releases/tags/android-jpc-dev"
        assertEquals(
            listOf("https://v4.gh-proxy.org/$api", api),
            gitHubRequestUrls(api),
        )
        // 稳定版 Release 列表同样代理优先
        assertEquals(
            listOf("https://v4.gh-proxy.org/$STABLE_RELEASES_URL", STABLE_RELEASES_URL),
            gitHubRequestUrls(STABLE_RELEASES_URL),
        )
        // 已是代理地址只保留自身；空串无候选
        val proxied = toGitHubProxyUrl(api)
        assertEquals(listOf(proxied), gitHubRequestUrls(proxied))
        assertEquals(emptyList<String>(), gitHubRequestUrls("  "))
    }
}
