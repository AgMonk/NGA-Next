package com.nga.next.viewmodel

import com.nga.webapi.core.NgaApiException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * 收藏同步（3.5）VM 接缝：成功 / 失败 / 重入保护 / 一次性消息消费。
 * 不碰网络，`favorSync` 全部用假 lambda。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FavoriteSyncTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val repo = FakeFavoriteRepository()

    @Test
    fun `同步成功调用一次并提示文案，随后重载夹列表`() = runTest(main.dispatcher) {
        var calls = 0
        val vm = FavoriteViewModel(repo) {
            calls++
            "操作成功"
        }
        advanceUntilIdle()
        calls = 0

        vm.syncFavorites()
        advanceUntilIdle()

        assertEquals(1, calls)
        assertEquals("操作成功", vm.syncMessage.value)
        assertEquals("成功后重载夹列表", 2, repo.folderCalls.size)
        assertFalse("同步结束后解除禁用", vm.syncing.value)
    }

    @Test
    fun `同步失败回落错误文案且不重载`() = runTest(main.dispatcher) {
        val vm = FavoriteViewModel(repo) { throw NgaApiException.ApiError(500, null, "boom") }
        advanceUntilIdle()

        vm.syncFavorites()
        advanceUntilIdle()

        val msg = vm.syncMessage.value
        assertNotNull(msg)
        assertTrue("应回落兜底错误文案：$msg", msg != "操作成功" && msg != "收藏已同步")
        assertEquals("失败不重载", 1, repo.folderCalls.size)
        assertFalse(vm.syncing.value)
    }

    @Test
    fun `进行中重复点击不重复发请求`() = runTest(main.dispatcher) {
        var calls = 0
        val vm = FavoriteViewModel(repo) {
            calls++
            "操作成功"
        }
        advanceUntilIdle()

        // 不等本轮空闲就再点一次：第二次应被 syncing 拦截
        vm.syncFavorites()
        vm.syncFavorites()
        advanceUntilIdle()

        assertEquals(1, calls)
    }

    @Test
    fun `消费同步消息后清空`() = runTest(main.dispatcher) {
        val vm = FavoriteViewModel(repo) { "操作成功" }
        advanceUntilIdle()

        vm.syncFavorites()
        advanceUntilIdle()
        assertNotNull(vm.syncMessage.value)

        vm.consumeSyncMessage()
        assertNull(vm.syncMessage.value)
    }

    @Test
    fun `服务端空文案回落到默认提示`() = runTest(main.dispatcher) {
        val vm = FavoriteViewModel(repo) { "" }
        advanceUntilIdle()

        vm.syncFavorites()
        advanceUntilIdle()

        assertEquals("收藏已同步", vm.syncMessage.value)
    }
}
