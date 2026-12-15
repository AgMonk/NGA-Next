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
 * 搜索 VM（11.1–11.6）状态机。搜索接口按契约有三种「不是异常」的落点：
 * 410 → NoResult、403 → NotLoggedIn、正常 → Topics/Forums/Person，翻页只按显式按钮走。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val repo = FakeSearchRepository()

    @Test
    fun `空关键词不请求且保持 Idle`() = runTest(main.dispatcher) {
        val vm = SearchViewModel(repo)

        vm.searchTopics("   ", SearchContent.TITLE, null)
        advanceUntilIdle()

        assertEquals(SearchUiState.Idle, vm.uiState.value)
        assertTrue(repo.topicsCalls.isEmpty())
    }

    @Test
    fun `三档范围映射到官方 bits 4-5-8`() = runTest(main.dispatcher) {
        val vm = SearchViewModel(repo)

        SearchContent.entries.forEach { content ->
            vm.searchTopics("原神", content, null)
            advanceUntilIdle()
        }

        assertEquals(listOf(4, 5, 8), repo.topicsCalls.map { it.content })
    }

    @Test
    fun `410 无结果走 NoResult 而不是报错`() = runTest(main.dispatcher) {
        repo.onTopics = { _, _, _, _, _ ->
            throw NgaApiException.NoResult("没有符合条件的结果")
        }
        val vm = SearchViewModel(repo)

        vm.searchTopics("不存在的词", SearchContent.TITLE_AND_BODY, null)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state is SearchUiState.NoResult)
        assertEquals("没有符合条件的结果", (state as SearchUiState.NoResult).text)
    }

    @Test
    fun `未登录引导登录而不是普通报错`() = runTest(main.dispatcher) {
        repo.onTopics = { _, _, _, _, _ -> throw NgaApiException.NotLoggedIn(null) }
        val vm = SearchViewModel(repo)

        vm.searchTopics("某人的主题", SearchContent.REPLY, 7L)
        advanceUntilIdle()

        val state = vm.uiState.value as SearchUiState.Error
        assertTrue(state.needLogin)
        assertEquals("未登录", state.message)
    }

    @Test
    fun `有下一页只看原始行数`() = runTest(main.dispatcher) {
        repo.onTopics = { _, _, _, _, _ -> topicPage(page = 1, raw = 35, tids = longArrayOf(1, 2)) }
        val vm = SearchViewModel(repo)

        vm.searchTopics("kw", SearchContent.TITLE, null)
        advanceUntilIdle()

        val first = vm.uiState.value as SearchUiState.Topics
        assertTrue("__T 有行就还有下一页，与模型条数无关", first.hasNext)
        assertFalse(first.hasPrev)

        repo.onTopics = { _, _, _, _, _ -> topicPage(page = 2, raw = 0) }
        vm.nextPage()
        advanceUntilIdle()

        val second = vm.uiState.value as SearchUiState.Topics
        assertFalse(second.hasNext)
        assertTrue(second.hasPrev)
    }

    @Test
    fun `翻页沿用上次关键词与版面`() = runTest(main.dispatcher) {
        val vm = SearchViewModel(repo)

        vm.searchTopics(" 显卡 ", SearchContent.TITLE, 428L)
        advanceUntilIdle()
        vm.nextPage()
        advanceUntilIdle()
        vm.prevPage()
        advanceUntilIdle()

        assertEquals(listOf(1, 2, 1), repo.topicsCalls.map { it.page })
        assertEquals(setOf("显卡"), repo.topicsCalls.map { it.keyword }.toSet())
        assertEquals(setOf<Long?>(428L), repo.topicsCalls.map { it.fid }.toSet())
    }

    @Test
    fun `合集范围只带 stid 且翻页沿用`() = runTest(main.dispatcher) {
        val vm = SearchViewModel(repo)

        vm.searchTopics("合集词", SearchContent.TITLE, fid = null, stid = 90210L)
        advanceUntilIdle()
        vm.nextPage()
        advanceUntilIdle()

        assertEquals(listOf<Long?>(null, null), repo.topicsCalls.map { it.fid })
        assertEquals(setOf<Long?>(90210L), repo.topicsCalls.map { it.stid }.toSet())
        assertEquals(listOf(1, 2), repo.topicsCalls.map { it.page })
    }

    @Test
    fun `全站范围 fid 与 stid 都为空`() = runTest(main.dispatcher) {
        val vm = SearchViewModel(repo)

        vm.searchTopics("全站词", SearchContent.TITLE, fid = null, stid = null)
        advanceUntilIdle()

        val call = repo.topicsCalls.single()
        assertNull(call.fid)
        assertNull(call.stid)
    }

    @Test
    fun `第一页再点上一页不发请求`() = runTest(main.dispatcher) {
        val vm = SearchViewModel(repo)

        vm.searchTopics("kw", SearchContent.TITLE, null)
        advanceUntilIdle()
        vm.prevPage()
        advanceUntilIdle()

        assertEquals(1, repo.topicsCalls.size)
    }

    @Test
    fun `搜版面空结果也是 NoResult`() = runTest(main.dispatcher) {
        repo.onForums = { _, _ -> emptyList() }
        val vm = SearchViewModel(repo)

        vm.searchForums("不存在的版")
        advanceUntilIdle()

        assertEquals("没有匹配的版面", (vm.uiState.value as SearchUiState.NoResult).text)
        assertEquals(listOf("不存在的版" to 1), repo.forumCalls)
    }

    @Test
    fun `UID 非纯数字直接报错且不发请求`() = runTest(main.dispatcher) {
        val vm = SearchViewModel(repo)

        vm.findPeople(PeopleMode.UID, "银之石123")
        advanceUntilIdle()

        val state = vm.uiState.value as SearchUiState.Error
        assertEquals("UID 只能是纯数字", state.message)
        assertTrue(repo.uidCalls.isEmpty())
    }

    @Test
    fun `UID 纯数字不反查`() = runTest(main.dispatcher) {
        val vm = SearchViewModel(repo)

        vm.findPeople(PeopleMode.UID, " 39841854 ")
        advanceUntilIdle()

        assertEquals(SearchUiState.Person(39841854L), vm.uiState.value)
        assertTrue("UID 档不该打 ucp get", repo.uidCalls.isEmpty())
    }

    @Test
    fun `用户名走反查`() = runTest(main.dispatcher) {
        repo.onUid = { 25020670L }
        val vm = SearchViewModel(repo)

        vm.findPeople(PeopleMode.USERNAME, "银之石")
        advanceUntilIdle()

        assertEquals(SearchUiState.Person(25020670L), vm.uiState.value)
        assertEquals(listOf("银之石"), repo.uidCalls)
    }

    @Test
    fun `反查失败按未登录提示`() = runTest(main.dispatcher) {
        repo.onUid = { throw NgaApiException.NotLoggedIn("需要登录才能按用户名搜索") }
        val vm = SearchViewModel(repo)

        vm.findPeople(PeopleMode.USERNAME, "银之石")
        advanceUntilIdle()

        val state = vm.uiState.value as SearchUiState.Error
        assertTrue(state.needLogin)
        assertEquals("需要登录才能按用户名搜索", state.message)
    }
}