package com.nga.next.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * [RemoteJsonCache] 的 TTL 命中 / 过期兜底 / 失效口径。
 *
 * 时钟注入：单测不依赖系统时间，过期判定按构造的 `now` 推。
 */
class RemoteJsonCacheTest {

    private fun cache(ttl: Long, clock: () -> Long) =
        RemoteJsonCache(InMemoryRemoteCacheStore(), ttlMillis = ttl, clock = clock)

    @Test
    fun `fresh entry hits within ttl`() {
        var now = 100L
        val cache = cache(ttl = 1000) { now }
        cache.put("k", "payload", etag = "v1")
        now = 900
        assertEquals("payload", cache.hit("k")?.serialized)
        assertEquals("v1", cache.hit("k")?.etag)
    }

    @Test
    fun `expired entry misses hit but readable as stale fallback`() {
        var now = 0L
        val cache = cache(ttl = 1000) { now }
        cache.put("k", "payload")
        now = 1100
        assertNull(cache.hit("k"))
        assertEquals("payload", cache.readExpired("k")?.serialized)
    }

    @Test
    fun `just before ttl still hits`() {
        var now = 0L
        val cache = cache(ttl = 1000) { now }
        cache.put("k", "payload")
        now = 999
        assertEquals("payload", cache.hit("k")?.serialized)
    }

    @Test
    fun `overwrite refreshes fetched timestamp`() {
        var now = 0L
        val cache = cache(ttl = 1000) { now }
        cache.put("k", "old")
        now = 900
        cache.put("k", "new")
        now = 1800
        assertEquals("new", cache.hit("k")?.serialized)
    }

    @Test
    fun `invalidate removes single entry`() {
        val cache = cache(ttl = 1000) { 0L }
        cache.put("a", "1")
        cache.put("b", "2")
        cache.invalidate("a")
        assertNull(cache.hit("a"))
        assertEquals("2", cache.hit("b")?.serialized)
    }

    @Test
    fun `clear removes everything`() {
        val cache = cache(ttl = 1000) { 0L }
        cache.put("a", "1")
        cache.put("b", "2")
        cache.clear()
        assertNull(cache.hit("a"))
        assertNull(cache.hit("b"))
    }

    @Test
    fun `unknown key returns null`() {
        val cache = cache(ttl = 1000) { 0L }
        assertNull(cache.hit("missing"))
        assertNull(cache.readExpired("missing"))
    }
}
