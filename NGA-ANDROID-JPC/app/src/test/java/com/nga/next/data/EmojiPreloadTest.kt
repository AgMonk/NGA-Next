package com.nga.next.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.test.runTest

/**
 * A08 WiFi 表情预加载纯逻辑单测：不触 Android / MMKV / WorkManager。
 */
class EmojiPreloadTest {

    @Test
    fun `URL 列表非空且全部为 http 或 https`() {
        val urls = emojiPreloadUrls()
        assertTrue("表情 URL 列表不应为空", urls.isNotEmpty())
        assertTrue("官方表情应在 260 张左右", urls.size >= 260)
        urls.forEach { url ->
            assertTrue(
                "$url 应为 http(s) 地址",
                url.startsWith("http://", ignoreCase = true) ||
                    url.startsWith("https://", ignoreCase = true),
            )
        }
    }

    @Test
    fun `URL 去重保序`() {
        val urls = emojiPreloadUrls()
        assertEquals("URL 不应有重复", urls.size, urls.toSet().size)
    }

    @Test
    fun `应预加载仅当开关开启且网络不计费`() {
        assertFalse(shouldPreloadEmoji(enabled = false, networkUnmetered = false))
        assertFalse(shouldPreloadEmoji(enabled = false, networkUnmetered = true))
        assertFalse(shouldPreloadEmoji(enabled = true, networkUnmetered = false))
        assertTrue(shouldPreloadEmoji(enabled = true, networkUnmetered = true))
    }

    @Test
    fun `成功计数并跳过已存在`() = runTest {
        val urls = listOf(
            "https://x/a.png",
            "https://x/b.png",
            "https://x/c.png",
        )
        var fetched = 0
        val done = preloadEmojiImages(
            urls = urls,
            existing = { it == "https://x/a.png" },
            fetch = { url ->
                fetched++
                // b 失败，c 成功
                url == "https://x/c.png"
            },
        )
        // a 已存在跳过 + c 成功 = 2；b 走了一次 fetch 但失败
        assertEquals(2, done)
        assertEquals(2, fetched)
    }

    @Test
    fun `单张抛异常不中断其余`() = runTest {
        val urls = listOf(
            "https://x/1.png",
            "https://x/2.png",
            "https://x/3.png",
        )
        val done = preloadEmojiImages(
            urls = urls,
            existing = { false },
            fetch = { url ->
                if (url == "https://x/2.png") throw IllegalStateException("boom")
                true
            },
        )
        assertEquals(2, done)
    }

    @Test
    fun `空列表返回 0 且不调用 fetch`() = runTest {
        var fetched = 0
        val done = preloadEmojiImages(
            urls = emptyList(),
            existing = { false },
            fetch = { fetched++; true },
        )
        assertEquals(0, done)
        assertEquals(0, fetched)
    }
}
