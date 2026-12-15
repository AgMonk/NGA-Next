package com.nga.next.viewmodel

import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.OldName
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * 用户中心 VM（8.1–8.9/8.17）。三条容易回退的口径：
 * ① 曾用名只在 `usernameChanged != 0` 时请求（`ucp` 限流窗口很窄）；
 * ② 曾用名失败静默，不污染概要；
 * ③ 内嵌列表失败只写 `list.error`，概要仍然可用。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class UserViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val repo = FakeUserRepository()

    @Test
    fun `usernameChanged 为 0 不请求曾用名`() = runTest(main.dispatcher) {
        repo.onInfo = { user(it, changed = 0) }
        val vm = UserViewModel(repo)

        vm.load(25020670L)
        advanceUntilIdle()

        val state = vm.uiState.value as UserUiState.Ready
        assertEquals("银之石", state.user.username)
        assertTrue(state.oldNames.isEmpty())
        assertTrue("没改过名就别浪费 ucp 限流窗口", repo.oldNameCalls.isEmpty())
        assertEquals(listOf<Pair<Long, Int>>(25020670L to 1), repo.topicsCalls)
    }

    @Test
    fun `改过名时拉曾用名`() = runTest(main.dispatcher) {
        repo.onInfo = { user(it, changed = 2) }
        repo.onOldNames = { listOf(OldName(1_600_000_000, "旧名A"), OldName(1_700_000_000, "旧名B")) }
        val vm = UserViewModel(repo)

        vm.load(25020670L)
        advanceUntilIdle()

        val state = vm.uiState.value as UserUiState.Ready
        assertEquals(listOf("旧名A", "旧名B"), state.oldNames.map { it.username })
        assertFalse(state.oldNamesFailed)
        assertEquals(listOf(25020670L), repo.oldNameCalls)
    }

    @Test
    fun `曾用名失败静默只置标记`() = runTest(main.dispatcher) {
        repo.onInfo = { user(it, changed = 1) }
        repo.onOldNames = { throw IllegalStateException("ucp 503") }
        val vm = UserViewModel(repo)

        vm.load(25020670L)
        advanceUntilIdle()

        val state = vm.uiState.value as UserUiState.Ready
        assertTrue(state.oldNamesFailed)
        assertTrue(state.oldNames.isEmpty())
        assertEquals("银之石", state.user.username)
    }

    @Test
    fun `概要失败走错误态并提示未登录`() = runTest(main.dispatcher) {
        repo.onInfo = { throw NgaApiException.NotLoggedIn("账号状态异常") }
        val vm = UserViewModel(repo)

        vm.load(25020670L)
        advanceUntilIdle()

        val state = vm.uiState.value as UserUiState.Error
        assertTrue(state.needLogin)
        assertEquals("账号状态异常", state.message)
    }

    @Test
    fun `切 tab 换数据源`() = runTest(main.dispatcher) {
        repo.onInfo = { user(it, changed = 0) }
        val vm = UserViewModel(repo)
        vm.load(25020670L)
        advanceUntilIdle()

        vm.switchTab(UserListTab.REPLIES)
        advanceUntilIdle()

        val state = vm.uiState.value as UserUiState.Ready
        assertEquals(UserListTab.REPLIES, state.list.tab)
        assertEquals(1, repo.repliesCalls.size)
        assertEquals(3002L, state.list.items.single().tid)
    }

    @Test
    fun `最近主题 tab 整份加载且没有翻页`() = runTest(main.dispatcher) {
        repo.onInfo = { user(it, changed = 0) }
        val vm = UserViewModel(repo)
        vm.load(25020670L)
        advanceUntilIdle()

        vm.switchTab(UserListTab.RECENT)
        advanceUntilIdle()

        val state = vm.uiState.value as UserUiState.Ready
        assertEquals(UserListTab.RECENT, state.list.tab)
        assertEquals(1, repo.recentTopicsCalls.size)
        assertEquals(3003L, state.list.items.single().tid)
        assertEquals(1, state.list.page)
        // 整份返回：即便 rawRowCount > 0 也不能给出「下一页」
        assertFalse(state.list.hasNext)

        vm.gotoPage(2)
        advanceUntilIdle()
        assertEquals(1, repo.recentTopicsCalls.size)
    }

    @Test
    fun `同 tab 已有数据不重复请求`() = runTest(main.dispatcher) {
        repo.onInfo = { user(it, changed = 0) }
        val vm = UserViewModel(repo)
        vm.load(25020670L)
        advanceUntilIdle()

        vm.switchTab(UserListTab.TOPICS)
        advanceUntilIdle()

        assertEquals(1, repo.topicsCalls.size)
    }

    @Test
    fun `翻页沿用当前 tab`() = runTest(main.dispatcher) {
        repo.onInfo = { user(it, changed = 0) }
        val vm = UserViewModel(repo)
        vm.load(25020670L)
        advanceUntilIdle()
        vm.switchTab(UserListTab.REPLIES)
        advanceUntilIdle()

        vm.gotoPage(2)
        advanceUntilIdle()

        val state = vm.uiState.value as UserUiState.Ready
        assertEquals(2, state.list.page)
        assertTrue(state.list.hasPrev)
        assertEquals(listOf<Pair<Long, Int>>(25020670L to 1, 25020670L to 2), repo.repliesCalls)
        assertTrue("翻回复不该回头打主题列表", repo.topicsCalls.size == 1)
    }

    @Test
    fun `列表失败不清概要`() = runTest(main.dispatcher) {
        repo.onInfo = { user(it, changed = 0) }
        repo.onTopics = { _, _ -> throw NgaApiException.ApiError(200, null, "该用户设置了隐私") }
        val vm = UserViewModel(repo)

        vm.load(25020670L)
        advanceUntilIdle()

        val state = vm.uiState.value as UserUiState.Ready
        assertEquals("银之石", state.user.username)
        assertFalse(state.list.loading)
        assertEquals("该用户设置了隐私", state.list.error)
    }

    @Test
    fun `同 uid 不重复加载 force 才刷新`() = runTest(main.dispatcher) {
        repo.onInfo = { user(it, changed = 0) }
        val vm = UserViewModel(repo)

        vm.load(25020670L)
        advanceUntilIdle()
        vm.load(25020670L)
        advanceUntilIdle()
        assertEquals(1, repo.infoCalls.size)

        vm.load(25020670L, force = true)
        advanceUntilIdle()
        assertEquals(2, repo.infoCalls.size)
    }
}