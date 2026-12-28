package com.nga.next.data

import com.nga.next.ui.forum.forumHeaderInitialExpanded
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 6.18 版头缓存与初始展开态。
 *
 * 口径：版头是版面级配置，翻页复用缓存；TTL 到期才重取；切版面清空。
 */
class ForumHeaderCacheTest {

    private fun info(tid: Long, subject: String = "版头 $tid") =
        ForumHeaderInfo(tid = tid, subject = subject, content = "[b]hi[/b]")

    @Test
    fun `put then get hits`() {
        val cache = ForumHeaderCache(ttlMillis = 1000)
        cache.put(info(1), now = 100)
        assertEquals("版头 1", cache.get(1, now = 900)?.subject)
    }

    @Test
    fun `expired entry misses and is dropped`() {
        val cache = ForumHeaderCache(ttlMillis = 1000)
        cache.put(info(1), now = 100)
        assertNull(cache.get(1, now = 1100))
        assertEquals(0, cache.size())
    }

    @Test
    fun `just before ttl still hits`() {
        val cache = ForumHeaderCache(ttlMillis = 1000)
        cache.put(info(1), now = 0)
        assertEquals("版头 1", cache.get(1, now = 999)?.subject)
    }

    @Test
    fun `overwrite refreshes timestamp`() {
        val cache = ForumHeaderCache(ttlMillis = 1000)
        cache.put(info(1, "旧"), now = 0)
        cache.put(info(1, "新"), now = 900)
        assertEquals("新", cache.get(1, now = 1800)?.subject)
    }

    @Test
    fun `clear removes everything`() {
        val cache = ForumHeaderCache()
        cache.put(info(1), now = 0)
        cache.put(info(2), now = 0)
        cache.clear()
        assertEquals(0, cache.size())
        assertNull(cache.get(1, now = 0))
    }

    @Test
    fun `default ttl is six hours`() {
        assertEquals(6L * 60 * 60 * 1000, ForumHeaderCache.DEFAULT_TTL_MILLIS)
    }

    @Test
    fun `initial expanded is inverted from collapsed setting`() {
        // 设置语义是「折叠」，默认 true → 初始收起
        assertFalse(forumHeaderInitialExpanded(collapsedByDefault = true))
        assertTrue(forumHeaderInitialExpanded(collapsedByDefault = false))
    }
}