package com.nga.next.viewmodel

import com.nga.next.data.FollowRepository
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.FollowDynamic
import com.nga.webapi.model.FollowDynamicPage
import com.nga.webapi.model.FollowListPage
import com.nga.webapi.model.FollowUser
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private fun fakeFollowRepo() = object : FollowRepository {
    var listPage = FollowListPage(
        items = listOf(FollowUser(uid = 11, username = "甲"), FollowUser(uid = 12, username = "乙")),
        page = 1,
        hasMore = true,
    )
    var dynamicsPage = FollowDynamicPage(
        items = listOf(
            FollowDynamic(dynamicId = 1, type = 2, uid = 11, tid = 77, pid = 0, targetUid = 0, time = 1_700_000_000, summary = "", username = "甲", subject = "某主题"),
        ),
        totalPages = 3,
        page = 1,
    )
    var toggleResult: String = "已取消关注"
    var toggleError: Throwable? = null

    val listCalls = mutableListOf<Int>()
    val pushCalls = mutableListOf<Int>()
    val toggleCalls = mutableListOf<Pair<Long, Boolean>>()

    override suspend fun pushList(page: Int): FollowDynamicPage {
        pushCalls += page
        return dynamicsPage
    }

    override suspend fun followList(page: Int): FollowListPage {
        listCalls += page
        return listPage
    }

    override suspend fun toggleFollow(targetUid: Long, follow: Boolean): String {
        toggleCalls += targetUid to follow
        toggleError?.let { throw it }
        return toggleResult
    }
}

/** /follows VM（10.8）：两 tab 显式翻页、取关后重取当前页（§9.41 ②）。 */
@OptIn(ExperimentalCoroutinesApi::class)
class FollowViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    @Test
    fun `init 进列表第 1 页且 hasPrev 为假`() = runTest(main.dispatcher) {
        val repo = fakeFollowRepo()
        val vm = FollowViewModel(repo)
        advanceUntilIdle()

        val s = vm.uiState.value as FollowUiState.FollowList
        assertEquals(1, s.page)
        assertTrue(s.hasMore)
        assertFalse(s.hasPrev)
        assertEquals(2, s.items.size)
    }

    @Test
    fun `动态页透传总页数与续页标记`() = runTest(main.dispatcher) {
        val repo = fakeFollowRepo()
        val vm = FollowViewModel(repo)
        advanceUntilIdle()

        vm.switchTab(FollowTab.DYNAMICS)
        advanceUntilIdle()

        val s = vm.uiState.value as FollowUiState.FollowDynamics
        assertEquals(3, s.totalPages)
        assertTrue(s.hasNext)
        assertFalse(s.hasPrev)
        assertEquals(1, s.items.size)
    }

    @Test
    fun `已在目标 tab 时不重复请求`() = runTest(main.dispatcher) {
        val repo = fakeFollowRepo()
        val vm = FollowViewModel(repo)
        advanceUntilIdle()

        vm.switchTab(FollowTab.LIST) // 已在 LIST
        advanceUntilIdle()

        assertEquals("同 tab 重复 switch 不发请求", listOf(1), repo.listCalls)
        assertEquals("没切过动态页", 0, repo.pushCalls.size)
    }

    @Test
    fun `切 tab 重拉第 1 页`() = runTest(main.dispatcher) {
        val repo = fakeFollowRepo()
        val vm = FollowViewModel(repo)
        advanceUntilIdle()
        vm.switchTab(FollowTab.DYNAMICS)
        advanceUntilIdle()

        vm.switchTab(FollowTab.LIST)
        advanceUntilIdle()

        assertEquals("切回 LIST 重新加载（显式翻页模式无缓存回放）", listOf(1, 1), repo.listCalls)
        assertTrue(vm.uiState.value is FollowUiState.FollowList)
    }

    @Test
    fun `翻到空列表页即到底`() = runTest(main.dispatcher) {
        val repo = fakeFollowRepo()
        repo.listPage = FollowListPage(items = emptyList(), page = 3, hasMore = false)
        val vm = FollowViewModel(repo)
        advanceUntilIdle()

        vm.gotoPage(FollowTab.LIST, 3)
        advanceUntilIdle()

        val s = vm.uiState.value as FollowUiState.FollowList
        assertEquals(3, s.page)
        assertFalse(s.hasMore)
        assertTrue(s.hasPrev)
    }

    @Test
    fun `页码小于 1 不发请求`() = runTest(main.dispatcher) {
        val repo = fakeFollowRepo()
        val vm = FollowViewModel(repo)
        advanceUntilIdle()

        vm.gotoPage(FollowTab.LIST, 0)
        advanceUntilIdle()

        assertEquals(listOf(1), repo.listCalls)
    }

    @Test
    fun `取关成功重取当前页`() = runTest(main.dispatcher) {
        val repo = fakeFollowRepo()
        val vm = FollowViewModel(repo)
        advanceUntilIdle()

        vm.unfollow(uid = 12, page = 1)
        advanceUntilIdle()

        assertEquals(listOf(12L to false), repo.toggleCalls)
        assertEquals("init + 重取", listOf(1, 1), repo.listCalls)
        assertEquals("已取消关注", vm.message.value)
    }

    @Test
    fun `取关失败不重载且报错文案`() = runTest(main.dispatcher) {
        val repo = fakeFollowRepo()
        repo.toggleError = IllegalStateException("网络超时")
        val vm = FollowViewModel(repo)
        advanceUntilIdle()

        vm.unfollow(uid = 12, page = 1)
        advanceUntilIdle()

        assertEquals("只有 init 一次加载", listOf(1), repo.listCalls)
        assertTrue(vm.message.value?.contains("网络超时") == true)
    }

    @Test
    fun `未登录走 needLogin 错误态`() = runTest(main.dispatcher) {
        val vm = FollowViewModel(fakeThrowRepo())
        advanceUntilIdle()

        assertTrue(vm.uiState.value is FollowUiState.Error)
        assertTrue((vm.uiState.value as FollowUiState.Error).needLogin)
    }

    private fun fakeThrowRepo() = object : FollowRepository {
        override suspend fun pushList(page: Int): FollowDynamicPage = throw NgaApiException.NotLoggedIn("未登录")
        override suspend fun followList(page: Int): FollowListPage = throw NgaApiException.NotLoggedIn("未登录")
        override suspend fun toggleFollow(targetUid: Long, follow: Boolean): String = "ok"
    }
}
