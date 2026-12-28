/*
 * 发帖提示（12.7）纯 JVM 单测：
 * - parsePostHint：正常多规则 / null / 空白 / 过期 / 坏格式容错；
 * - buildRegex：非 ASCII 保留、ASCII 转义为 \xHH、/regex/ 形式、非法正则返回 null；
 * - normalizePostHintText：BBCode 标签内 URL 剥离；
 * - matchPostHint：标题优先、正文命中、不命中、多规则顺序；
 * - PostHintChecker：请求失败静默、缓存复用、过期重拉、命中返回。
 *
 * 不初始化 Android / MMKV；checker 经 checkWith 注入 fake fetcher，不走真实网络。
 */

package com.nga.next.data

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PostHintTest {

    private val nowMs = 1_700_000_000_000L
    private val futureExpirySec = 1_700_003_600L

    @Before
    fun setUp() = PostHintChecker.clearCache()

    // ---------- parsePostHint ----------

    @Test
    fun `parse multi rule hint keeps expiry and pairs`() {
        val raw = buildString {
            appendLine(futureExpirySec.toString())
            appendLine("敏感词A")
            appendLine("提示文案一")
            appendLine("/foo\\d+/")
            appendLine("提示文案二")
        }
        val hint = parsePostHint(raw, nowMs)

        requireNotNull(hint)
        assertEquals(futureExpirySec, hint.expiresAt)
        assertEquals(2, hint.rules.size)
        assertEquals("敏感词A", hint.rules[0].pattern)
        assertEquals("提示文案一", hint.rules[0].message)
        assertEquals("/foo\\d+/", hint.rules[1].pattern)
        assertEquals("提示文案二", hint.rules[1].message)
    }

    @Test
    fun `parse null or blank raw returns null`() {
        assertNull(parsePostHint(null, nowMs))
        assertNull(parsePostHint("   \n  ", nowMs))
    }

    @Test
    fun `parse expired hint returns null`() {
        val raw = "1699999000\n敏感词\n文案"
        assertNull(parsePostHint(raw, nowMs))
    }

    @Test
    fun `parse malformed lines tolerate odd trailing and blank pattern`() {
        val raw = buildString {
            appendLine(futureExpirySec.toString())
            appendLine("") // 空模式行跳过
            appendLine("不该出现的文案")
            appendLine("模式二")
            appendLine("文案二")
            appendLine("落单尾行") // 无配对文案，丢弃
        }
        val hint = parsePostHint(raw, nowMs)

        requireNotNull(hint)
        assertEquals(1, hint.rules.size)
        assertEquals("模式二", hint.rules[0].pattern)
        assertEquals("文案二", hint.rules[0].message)
    }

    // ---------- buildRegex ----------

    @Test
    fun `literal pattern keeps non ascii and matches verbatim`() {
        val regex = buildRegex("敏感abc")
        requireNotNull(regex)
        assertTrue(regex.containsMatchIn("这里有敏感abc内容"))
        assertFalse(regex.containsMatchIn("敏感xabc"))
    }

    @Test
    fun `literal pattern escapes ascii metacharacters as literal`() {
        val regex = buildRegex("a.b")
        requireNotNull(regex)
        assertTrue(regex.containsMatchIn("x a.b y"))
        // 未转义的正则语义下 `.` 会匹配任意字符；字面量口径下只匹配字面点号
        assertFalse(regex.containsMatchIn("axb"))
    }

    @Test
    fun `slash pattern compiles regex body`() {
        val regex = buildRegex("/foo\\d+/")
        requireNotNull(regex)
        assertTrue(regex.containsMatchIn("foo123"))
        assertFalse(regex.containsMatchIn("foobar"))
    }

    @Test
    fun `invalid regex returns null without throwing`() {
        assertNull(buildRegex("/([a-z]/"))
    }

    // ---------- normalizePostHintText ----------

    @Test
    fun `normalize strips bbcode urls but keeps plain text`() {
        val text = "[url=https://nga.cn/x]链接[/url] [img]https://img.cn/a.jpg[/img] 普通文本 https://plain.cn"
        val out = normalizePostHintText(text)
        assertTrue(out.contains("[url]"))
        assertFalse(out.contains("https://nga.cn/x"))
        assertTrue(out.contains("[img]"))
        assertFalse(out.contains("https://img.cn/a.jpg"))
        // 裸 URL 不在官方替换口径内，保留
        assertTrue(out.contains("https://plain.cn"))
    }

    // ---------- matchPostHint ----------

    private fun hintOf(vararg rules: Pair<String, String>): PostHint =
        PostHint(futureExpirySec, rules.map { PostHintRule(it.first, it.second) })

    @Test
    fun `match hits subject before content`() {
        val hint = hintOf("敏感" to "标题提示")
        val match = matchPostHint(hint, subject = "敏感标题", content = "普通正文")
        requireNotNull(match)
        assertEquals(0, match.index)
        assertEquals("标题提示", match.message)
        assertEquals("敏感", match.matchedText)
    }

    @Test
    fun `match hits content when subject clean`() {
        val hint = hintOf("敏感" to "正文提示")
        val match = matchPostHint(hint, subject = "正常标题", content = "正文含敏感词")
        requireNotNull(match)
        assertEquals("正文提示", match.message)
    }

    @Test
    fun `match returns null when nothing hits`() {
        val hint = hintOf("敏感" to "提示")
        assertNull(matchPostHint(hint, "标题", "正文"))
        assertNull(matchPostHint(null, "标题", "正文"))
    }

    @Test
    fun `match returns first matching rule in order`() {
        val hint = hintOf("zzz" to "文案一", "敏感" to "文案二")
        val match = matchPostHint(hint, subject = "标题", content = "敏感 zzz")
        requireNotNull(match)
        assertEquals(1, match.index)
        assertEquals("文案二", match.message)
    }

    // ---------- PostHintChecker ----------

    @Test
    fun `check silent null when fetch fails`() = runTest {
        val match = PostHintChecker.checkWith(
            fid = 650,
            fetch = { throw RuntimeException("network") },
            subject = "标题",
            content = "正文",
            nowMs = nowMs,
        )
        assertNull(match)
    }

    @Test
    fun `check reuses cache within expiry and fetches once`() = runTest {
        var fetchCount = 0
        val raw = buildString {
            appendLine(futureExpirySec.toString())
            appendLine("敏感")
            appendLine("提示文案")
        }
        suspend fun fetch(): String {
            fetchCount++
            return raw
        }

        val first = PostHintChecker.checkWith(650, ::fetch, "标题", "正文", nowMs)
        val second = PostHintChecker.checkWith(650, ::fetch, "标题", "正文", nowMs)

        assertNull(first)
        assertNull(second)
        assertEquals(1, fetchCount) // 第二次走缓存，不重拉
    }

    @Test
    fun `check refetches after expiry`() = runTest {
        var fetchCount = 0
        val raw = buildString {
            appendLine(futureExpirySec.toString())
            appendLine("敏感")
            appendLine("提示文案")
        }
        suspend fun fetch(): String {
            fetchCount++
            return raw
        }

        PostHintChecker.checkWith(650, ::fetch, "标题", "正文", nowMs)
        // 越过缓存过期时间后再查 → 重拉
        val laterMs = (futureExpirySec + 60) * 1000
        PostHintChecker.checkWith(650, ::fetch, "标题", "正文", laterMs)

        assertEquals(2, fetchCount)
    }

    @Test
    fun `check returns match when rule hits`() = runTest {
        val raw = buildString {
            appendLine(futureExpirySec.toString())
            appendLine("敏感")
            appendLine("该内容可能违规")
        }
        val match = PostHintChecker.checkWith(
            fid = 650,
            fetch = { raw },
            subject = "敏感标题",
            content = "正文",
            nowMs = nowMs,
        )
        requireNotNull(match)
        assertEquals(0, match.index)
        assertEquals("该内容可能违规", match.message)
    }

    @Test
    fun `check failure is not cached and later success passes through`() = runTest {
        var fail = true
        suspend fun fetch(): String = if (fail) throw RuntimeException("network") else "1700003600\n敏感\n文案"

        assertNull(PostHintChecker.checkWith(650, ::fetch, "标题", "正文", nowMs))
        fail = false
        val match = PostHintChecker.checkWith(650, ::fetch, "敏感标题", "正文", nowMs)
        requireNotNull(match)
        assertEquals("文案", match.message)
    }
}
