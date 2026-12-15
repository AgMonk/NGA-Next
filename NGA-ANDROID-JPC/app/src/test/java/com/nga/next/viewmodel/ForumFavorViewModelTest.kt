package com.nga.next.viewmodel

import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.FavorForum
import com.nga.webapi.model.FavorGroup
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * 社区页「收藏版面」tab（15.1）：分组铺平顺序、空收藏、未登录、失败文案。
 * 服务端的 `data` 是「数组的数组」，组内顺序是用户自己排的，只有组间按 index 排序。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ForumFavorViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private fun favor(fid: Long, name: String) = FavorForum(id = fid, fid = fid, name = name)

    @Test
    fun `按分组 index 排序后铺平`() = runTest(main.dispatcher) {
        val vm = ForumFavorViewModel {
            listOf(
                FavorGroup(2, listOf(favor(7, "网事杂谈"), favor(-1, "某合集"))),
                FavorGroup(0, listOf(favor(414, "魔兽世界"))),
            )
        }
        advanceUntilIdle()

        val state = vm.uiState.value as ForumFavorUiState.Ready
        assertEquals(listOf(414L, 7L, -1L), state.forums.map { it.fid })
        assertEquals(listOf("魔兽世界", "网事杂谈", "某合集"), state.forums.map { it.name })
    }

    @Test
    fun `一个版面都没收藏时给空列表`() = runTest(main.dispatcher) {
        val vm = ForumFavorViewModel { emptyList() }
        advanceUntilIdle()

        val state = vm.uiState.value as ForumFavorUiState.Ready
        assertTrue(state.forums.isEmpty())
    }

    @Test
    fun `未登录提示登录`() = runTest(main.dispatcher) {
        val vm = ForumFavorViewModel { throw NgaApiException.NotLoggedIn(null) }
        advanceUntilIdle()

        val state = vm.uiState.value as ForumFavorUiState.Error
        assertTrue(state.needLogin)
        assertEquals("收藏版面需要登录后查看", state.message)
    }

    @Test
    fun `普通失败带可读文案`() = runTest(main.dispatcher) {
        val vm = ForumFavorViewModel { throw IllegalStateException("网络超时") }
        advanceUntilIdle()

        val state = vm.uiState.value as ForumFavorUiState.Error
        assertFalse(state.needLogin)
        assertEquals("网络超时", state.message)
    }

    @Test
    fun `重试会重新拉一次`() = runTest(main.dispatcher) {
        var calls = 0
        val vm = ForumFavorViewModel {
            calls += 1
            if (calls == 1) throw IllegalStateException("网络超时") else listOf(FavorGroup(0, listOf(favor(7, "网事杂谈"))))
        }
        advanceUntilIdle()
        assertTrue(vm.uiState.value is ForumFavorUiState.Error)

        vm.load()
        advanceUntilIdle()

        val state = vm.uiState.value as ForumFavorUiState.Ready
        assertEquals(1, state.forums.size)
        assertEquals(2, calls)
    }
}