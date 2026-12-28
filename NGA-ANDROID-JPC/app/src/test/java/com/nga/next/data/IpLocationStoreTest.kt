package com.nga.next.data

import com.nga.webapi.core.NgaApiException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 7.7 IP 属地查询：内存缓存 + 同一作者只查一次 + 串行。
 *
 * 数据源是 `func=ucp` 的 HTML 形态（不受 `ucp get` 限流），但一页 20 个作者仍要排队，
 * 所以这里既测「不重复查」，也测「并发进来时同时只有一个请求在飞」。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class IpLocationStoreTest {

    @Test
    fun `同一作者只查一次 之后命中缓存`() = runTest {
        val calls = mutableListOf<Long>()
        val store = IpLocationStore { uid ->
            calls += uid
            "广西"
        }

        assertEquals("广西", store.lookup(1))
        assertEquals("广西", store.lookup(1))
        assertEquals(listOf(1L), calls)
    }

    @Test
    fun `无属地数据只记一次 不反复请求`() = runTest {
        var calls = 0
        val store = IpLocationStore {
            calls++
            null
        }

        assertNull(store.lookup(2))
        assertNull(store.lookup(2))
        assertEquals(1, calls)
    }

    @Test
    fun `匿名与非法 uid 不发请求`() = runTest {
        var calls = 0
        val store = IpLocationStore {
            calls++
            "北京"
        }

        assertNull(store.lookup(0))
        assertNull(store.lookup(-1))
        assertEquals(0, calls)
    }

    @Test
    fun `限流不落缓存 下次仍会重试`() = runTest {
        var calls = 0
        val store = IpLocationStore {
            calls++
            if (calls == 1) throw NgaApiException.RateLimited()
            "北京"
        }

        assertNull(store.lookup(3))
        assertEquals("北京", store.lookup(3))
        assertEquals(2, calls)
    }

    @Test
    fun `普通异常按无数据落缓存`() = runTest {
        var calls = 0
        val store = IpLocationStore {
            calls++
            error("boom")
        }

        assertNull(store.lookup(4))
        assertNull(store.lookup(4))
        assertEquals(1, calls)
    }

    @Test
    fun `并发查询被串行化`() = runTest {
        var active = 0
        var maxActive = 0
        val store = IpLocationStore {
            active++
            maxActive = maxOf(maxActive, active)
            delay(10)
            active--
            "x"
        }

        (1L..5L).map { uid -> async { store.lookup(uid) } }.awaitAll()

        assertEquals(1, maxActive)
    }
}
