package com.nga.next.data

import com.nga.webapi.model.BlockConfig
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 官方屏蔽名单数据源单测：同一账号只拉一次、结果按账号缓存、invalidate 触发重拉、
 * 切号先发布缓存再刷新、拉取失败静默保留缓存、开关持久化。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class OfficialBlockRepositoryTest {

    private class FakeCache : OfficialBlockCache {
        val saved = mutableMapOf<Long, BlockConfig>()
        var enabledFlag = true
        override fun load(uid: Long): BlockConfig? = saved[uid]
        override fun save(uid: Long, config: BlockConfig) { saved[uid] = config }
        override fun enabled(): Boolean = enabledFlag
        override fun setEnabled(enabled: Boolean) { enabledFlag = enabled }
    }

    @Test
    fun `ensure 同账号只拉一次 结果落入缓存与状态`() = runTest {
        val cache = FakeCache()
        var calls = 0
        val store = OfficialBlockRepository(
            fetch = { calls++; BlockConfig(keywords = "菠菜", users = "123") },
            cache = cache,
            scope = this,
        )
        store.ensure(42L)
        store.ensure(42L)

        assertEquals(1, calls)
        assertEquals(setOf(123L), store.rules.value.userUids)
        assertEquals(listOf("菠菜"), store.rules.value.keywords)
        assertEquals("菠菜", cache.saved[42L]?.keywords)
    }

    @Test
    fun `invalidate 后立即重拉并更新状态`() = runTest {
        val cache = FakeCache()
        var version = 0
        val store = OfficialBlockRepository(
            fetch = { version++; BlockConfig(keywords = "词$version", users = "") },
            cache = cache,
            scope = this,
        )
        store.ensure(42L)
        assertEquals(listOf("词1"), store.rules.value.keywords)

        store.invalidate()
        advanceUntilIdle()
        assertEquals(listOf("词2"), store.rules.value.keywords)
    }

    @Test
    fun `切号先发布目标账号缓存 再拉取覆盖`() = runTest {
        val cache = FakeCache()
        cache.save(1L, BlockConfig(keywords = "旧号词", users = ""))
        val store = OfficialBlockRepository(
            fetch = { uid ->
                if (uid == 1L) throw IllegalStateException("offline")
                BlockConfig(keywords = "新词${uid ?: 0}", users = "")
            },
            cache = cache,
            scope = this,
        )

        store.ensure(1L)
        assertEquals(listOf("旧号词"), store.rules.value.keywords)

        store.ensure(2L)
        assertEquals(listOf("新词2"), store.rules.value.keywords)
        assertTrue(cache.saved.containsKey(2L))
    }

    @Test
    fun `拉取失败静默 保留缓存规则`() = runTest {
        val cache = FakeCache()
        cache.save(7L, BlockConfig(keywords = "缓存词", users = "123"))
        val store = OfficialBlockRepository(
            fetch = { throw IllegalStateException("network") },
            cache = cache,
            scope = this,
        )
        store.ensure(7L)
        assertEquals(listOf("缓存词"), store.rules.value.keywords)
        assertEquals(setOf(123L), store.rules.value.userUids)
    }

    @Test
    fun `未登录或空 uid 清空规则`() = runTest {
        val cache = FakeCache()
        val store = OfficialBlockRepository(
            fetch = { BlockConfig(keywords = "菠菜", users = "") },
            cache = cache,
            scope = this,
        )
        store.ensure(42L)
        store.ensure(null)
        assertTrue(store.rules.value.isEmpty)
    }

    @Test
    fun `开关写入状态与存储`() = runTest {
        val cache = FakeCache()
        val store = OfficialBlockRepository(fetch = { BlockConfig() }, cache = cache, scope = this)
        assertTrue(store.enabled.value)
        store.setEnabled(false)
        assertEquals(false, store.enabled.value)
        assertEquals(false, cache.enabledFlag)

        val restored = OfficialBlockRepository(fetch = { BlockConfig() }, cache = cache, scope = this)
        assertEquals(false, restored.enabled.value)
        cache.save(1L, BlockConfig())
        assertNull(cache.load(9L))
    }
}