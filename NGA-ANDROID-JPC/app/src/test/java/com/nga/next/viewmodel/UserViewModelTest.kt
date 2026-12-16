package com.nga.next.viewmodel

import com.nga.next.data.IpLocationLookup
import com.nga.next.data.UserSnapshot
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
 * 用户中心 VM（8.1–8.8）。两条容易回退的口径：
 * ① 曾用名只在 `usernameChanged != 0` 时请求（`ucp` 限流窗口很窄）；
 * ② 曾用名失败静默，不污染概要。
 *
 * 8.9 / 8.17 / 8.11 的列表状态机已搬出本 VM（独立列表页 `UserPostListViewModelTest` 覆盖），
 * 所以这里也不该再出现任何列表请求。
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
        // 2026-12-15：列表搬去独立页面后，进用户中心只打概要，不再顺手拉主题列表
        assertTrue("用户中心不该再查 TA 的主题", repo.topicsCalls.isEmpty())
        assertTrue("用户中心不该再查 TA 的回复", repo.repliesCalls.isEmpty())
        assertTrue("用户中心不该再查最近主题", repo.recentTopicsCalls.isEmpty())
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

    @Test
    fun `HTML 回退成功时 Ready 记录 htmlFallback`() = runTest(main.dispatcher) {
        repo.onInfoSnapshot = { uid, _ ->
            UserSnapshot(user(uid), version = 1, fromCache = false, fromHtml = true)
        }
        val vm = UserViewModel(repo)

        vm.load(25020670L)
        advanceUntilIdle()

        val state = vm.uiState.value as UserUiState.Ready
        assertTrue(state.htmlFallback)
        assertEquals("银之石", state.user.username)
    }

    @Test
    fun `JSON 与 HTML 都失败时走错误态且保留原错误`() = runTest(main.dispatcher) {
        repo.onInfoSnapshot = { _, _ -> throw NgaApiException.ParseError("ucp get 解析失败") }
        val vm = UserViewModel(repo)

        vm.load(25020670L)
        advanceUntilIdle()

        val state = vm.uiState.value as UserUiState.Error
        assertFalse(state.needLogin)
        assertTrue(state.message.contains("解析失败"))
    }

    @Test
    fun `签名走 repo 缓存化读取 结果进状态`() = runTest(main.dispatcher) {
        repo.onInfo = { user(it, changed = 0) }
        repo.onSignature = { uid, _ -> "[b]我的签名 $uid" }
        val vm = UserViewModel(repo)

        vm.load(25020670L)
        advanceUntilIdle()

        val state = vm.uiState.value as UserUiState.Ready
        assertEquals("[b]我的签名 25020670", state.signature)
        assertEquals(listOf(25020670L to false), repo.signatureCalls)
    }

    @Test
    fun `强刷时签名随 force 重新读取`() = runTest(main.dispatcher) {
        repo.onInfo = { user(it, changed = 0) }
        repo.onSignature = { _, force -> if (force) "新签名" else "旧签名" }
        val vm = UserViewModel(repo)

        vm.load(25020670L)
        advanceUntilIdle()
        assertEquals("旧签名", (vm.uiState.value as UserUiState.Ready).signature)

        vm.load(25020670L, force = true)
        advanceUntilIdle()

        assertEquals("新签名", (vm.uiState.value as UserUiState.Ready).signature)
        assertEquals(listOf(25020670L to false, 25020670L to true), repo.signatureCalls)
    }

    @Test
    fun `IP 查询走注入的 lookup 并展示历史记录`() = runTest(main.dispatcher) {
        repo.onInfo = { user(it, changed = 0) }
        var lookupCalls = 0
        val lookup = IpLocationLookup { uid -> lookupCalls++; "广西" }
        val vm = UserViewModel(
            repo = repo,
            ipLocation = lookup,
            ipHistory = { listOf(IpLocationRecord("广西", 1_700_000_000L)) },
        )

        vm.load(25020670L)
        advanceUntilIdle()

        val state = vm.uiState.value as UserUiState.Ready
        assertEquals(1, lookupCalls)
        assertEquals(listOf("广西"), state.ipRecords.map { it.location })
    }
}
