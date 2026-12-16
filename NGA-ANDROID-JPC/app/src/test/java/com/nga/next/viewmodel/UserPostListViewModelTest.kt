package com.nga.next.viewmodel

import com.nga.webapi.core.NgaApiException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * 独立列表页 VM（8.9 / 8.17 / 8.11）。三条容易回退的口径：
 * ① 换 tab 换数据源，同一 tab 不重复请求；
 * ② 最近主题整份返回，即便服务端给了行数也不给「下一页」；
 * ③ 失败只落 `error` / `needLogin`，不把已加载行换成整页异常（重试由 `retry()` 走当前页）；
 * ④ 同 uid 同 tab 同页已有数据时，回退进入不重拉（保住页码，不闪一屏 spinner）。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class UserPostListViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val repo = FakeUserRepository()
    private val uid = 25020670L

    private fun createVm(
        tab: UserPostTab = UserPostTab.TOPICS,
        forumId: Long? = null,
    ) = UserPostListViewModel(repo, uid, tab, forumId)

    @Test
    fun `首屏按原始行数判断有没有下一页`() = runTest(main.dispatcher) {
        val vm = createVm()

        vm.load(uid, UserPostTab.TOPICS)
        advanceUntilIdle()

        val s = vm.uiState.value
        assertEquals(UserPostTab.TOPICS, s.tab)
        assertEquals(1, s.page)
        assertEquals(3001L, s.items.single().tid)
        assertTrue("rawRowCount > 0 就是还有下一页", s.hasNext)
        assertFalse("第 1 页没有上一页", s.hasPrev)
        assertFalse(s.loading)
        assertNull(s.error)
        assertEquals(listOf<Pair<Long, Int>>(uid to 1), repo.topicsCalls)
    }

    @Test
    fun `切 tab 换数据源并回第 1 页`() = runTest(main.dispatcher) {
        val vm = createVm()
        vm.load(uid, UserPostTab.TOPICS)
        advanceUntilIdle()

        vm.switchTab(UserPostTab.REPLIES)
        advanceUntilIdle()

        val s = vm.uiState.value
        assertEquals(UserPostTab.REPLIES, s.tab)
        assertEquals(1, s.page)
        assertEquals("切换后不该留着主题 tab 的行", 3002L, s.items.single().tid)
        assertEquals(listOf<Pair<Long, Int>>(uid to 1), repo.repliesCalls)
    }

    @Test
    fun `同一 tab 不重复请求`() = runTest(main.dispatcher) {
        val vm = createVm()
        vm.load(uid, UserPostTab.TOPICS)
        advanceUntilIdle()

        vm.switchTab(UserPostTab.TOPICS)
        advanceUntilIdle()

        assertEquals(1, repo.topicsCalls.size)
    }

    @Test
    fun `同页重复进入复用列表不重拉`() = runTest(main.dispatcher) {
        val vm = createVm()
        vm.load(uid, UserPostTab.TOPICS)
        advanceUntilIdle()

        // 从主题正文页回退到本页：VM 还在，已有行就不该再打一次列表接口
        vm.load(uid, UserPostTab.TOPICS)
        advanceUntilIdle()

        assertEquals(1, repo.topicsCalls.size)
        assertEquals(3001L, vm.uiState.value.items.single().tid)
    }

    @Test
    fun `翻到第 2 页后回退进入 保留页码不重拉`() = runTest(main.dispatcher) {
        val vm = createVm()
        vm.enter(uid, UserPostTab.TOPICS)
        advanceUntilIdle()
        vm.load(uid, UserPostTab.TOPICS, page = 2)
        advanceUntilIdle()

        // 回退进入再触发一次 enter：已有第 2 页数据就保持页码与列表，不重拉第 1 页。
        vm.enter(uid, UserPostTab.TOPICS)
        advanceUntilIdle()

        assertEquals(2, vm.uiState.value.page)
        assertEquals(3001L, vm.uiState.value.items.single().tid)
        assertEquals(listOf<Pair<Long, Int>>(uid to 1, uid to 2), repo.topicsCalls)
    }

    @Test
    fun `最近主题整份返回且不给翻页`() = runTest(main.dispatcher) {
        val vm = createVm(UserPostTab.RECENT)

        vm.load(uid, UserPostTab.RECENT)
        advanceUntilIdle()

        val s = vm.uiState.value
        assertEquals(UserPostTab.RECENT, s.tab)
        assertEquals(1, s.page)
        assertEquals(3003L, s.items.single().tid)
        assertFalse("整份返回没有下一页", s.hasNext)
        assertFalse(s.hasPrev)
        assertEquals(listOf(uid), repo.recentTopicsCalls)
        assertTrue("最近主题不该打分页接口", repo.topicsCalls.isEmpty())
    }

    @Test
    fun `翻页沿用当前 tab`() = runTest(main.dispatcher) {
        val vm = createVm()
        vm.load(uid, UserPostTab.REPLIES)
        advanceUntilIdle()

        vm.load(uid, UserPostTab.REPLIES, page = 2)
        advanceUntilIdle()

        val s = vm.uiState.value
        assertEquals(2, s.page)
        assertTrue(s.hasPrev)
        assertEquals(listOf<Pair<Long, Int>>(uid to 1, uid to 2), repo.repliesCalls)
        assertTrue("翻回复不该回头打主题列表", repo.topicsCalls.isEmpty())
    }

    @Test
    fun `列表失败只落错误与重试不回退成整页异常`() = runTest(main.dispatcher) {
        repo.onTopics = { _, _, _ -> throw NgaApiException.ApiError(200, null, "该用户设置了隐私") }
        val vm = createVm()

        vm.load(uid, UserPostTab.TOPICS)
        advanceUntilIdle()

        val s = vm.uiState.value
        assertEquals("该用户设置了隐私", s.error)
        assertFalse(s.needLogin)
        assertFalse(s.loading)
        assertTrue(s.items.isEmpty())
    }

    @Test
    fun `未登录错误透出 needLogin`() = runTest(main.dispatcher) {
        repo.onReplies = { _, _, _ -> throw NgaApiException.NotLoggedIn("账号状态异常") }
        val vm = createVm()

        vm.load(uid, UserPostTab.REPLIES)
        advanceUntilIdle()

        val s = vm.uiState.value
        assertTrue(s.needLogin)
        assertEquals("账号状态异常", s.error)
    }

    @Test
    fun `重试重取当前页`() = runTest(main.dispatcher) {
        repo.onTopics = { _, page, _ -> topicPage(page = page, raw = 20, tids = longArrayOf(3001L + page)) }
        val vm = createVm()
        vm.load(uid, UserPostTab.TOPICS, page = 2)
        advanceUntilIdle()
        assertEquals(3003L, vm.uiState.value.items.single().tid)

        vm.retry()
        advanceUntilIdle()

        assertEquals(listOf<Pair<Long, Int>>(uid to 2, uid to 2), repo.topicsCalls)
        assertEquals(3003L, vm.uiState.value.items.single().tid)
    }

    // ---------- 7.17 本版回复（fid 维度） ----------

    @Test
    fun `本版回复携带 fid 透传仓库`() = runTest(main.dispatcher) {
        val vm = createVm(UserPostTab.REPLIES, forumId = 7L)

        vm.load(uid, UserPostTab.REPLIES)
        advanceUntilIdle()

        val s = vm.uiState.value
        assertEquals(7L, s.forumId)
        assertEquals(listOf<Long?>(7L), repo.repliesForumCalls)
        assertEquals(listOf<Pair<Long, Int>>(uid to 1), repo.repliesCalls)
    }

    @Test
    fun `全站回复不带 fid`() = runTest(main.dispatcher) {
        val vm = createVm(UserPostTab.REPLIES)

        vm.load(uid, UserPostTab.REPLIES)
        advanceUntilIdle()

        assertNull("全站回复不应带版面号", vm.uiState.value.forumId)
        assertEquals(listOf<Long?>(null), repo.repliesForumCalls)
    }

    @Test
    fun `切 tab 保留本版范围`() = runTest(main.dispatcher) {
        val vm = createVm(UserPostTab.TOPICS, forumId = 7L)

        vm.load(uid, UserPostTab.TOPICS)
        advanceUntilIdle()
        vm.switchTab(UserPostTab.REPLIES)
        advanceUntilIdle()

        assertEquals(listOf<Long?>(7L), repo.topicsForumCalls)
        assertEquals(listOf<Long?>(7L), repo.repliesForumCalls)
        assertEquals(7L, vm.uiState.value.forumId)
    }

    @Test
    fun `换 fid 重新进入视为新范围并重拉`() = runTest(main.dispatcher) {
        val vm = createVm(UserPostTab.REPLIES, forumId = 7L)

        vm.enter(uid, UserPostTab.REPLIES, 7L)
        advanceUntilIdle()
        vm.enter(uid, UserPostTab.REPLIES, 9L)
        advanceUntilIdle()

        assertEquals(2, repo.repliesCalls.size)
        assertEquals(listOf<Long?>(7L, 9L), repo.repliesForumCalls)
        assertEquals(9L, vm.uiState.value.forumId)
    }
}