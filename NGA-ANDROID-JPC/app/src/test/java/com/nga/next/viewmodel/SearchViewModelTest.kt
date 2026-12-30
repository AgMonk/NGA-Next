package com.nga.next.viewmodel

import com.nga.next.data.SearchHistoryKind
import com.nga.webapi.core.NgaApiException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * 搜索 VM（11.1–11.6）状态机。搜索接口按契约有三种「不是异常」的落点：
 * 410 → NoResult、403 → NotLoggedIn、正常 → Topics/Forums/Person，翻页只按显式按钮走。
 * 搜贴范围对齐 web-vite：至少选 1 个版面或合集；多版面 fids（最多 5 个）与合集 stid 互斥。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val repo = FakeSearchRepository()

    @Test
    fun `空关键词不请求且保持 Idle`() = runTest(main.dispatcher) {
        val vm = SearchViewModel(repo)

        vm.searchTopics("   ", SearchContent.TITLE, fids = listOf(7L))
        advanceUntilIdle()

        assertEquals(SearchUiState.Idle, vm.uiState.value)
        assertTrue(repo.topicsCalls.isEmpty())
    }

    @Test
    fun `未选范围不请求且提示选择版面或合集`() = runTest(main.dispatcher) {
        val vm = SearchViewModel(repo)

        vm.searchTopics("全站词", SearchContent.TITLE, fids = emptyList(), stid = null)
        advanceUntilIdle()

        assertEquals("请至少选择一个搜索版面或合集", (vm.uiState.value as SearchUiState.Error).message)
        assertTrue("不再允许全站搜索", repo.topicsCalls.isEmpty())
    }

    @Test
    fun `三档范围映射到官方 bits 4-5-8`() = runTest(main.dispatcher) {
        val vm = SearchViewModel(repo)

        SearchContent.entries.forEach { content ->
            vm.searchTopics("原神", content, fids = listOf(7L))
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

        vm.searchTopics("不存在的词", SearchContent.TITLE_AND_BODY, fids = listOf(7L))
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state is SearchUiState.NoResult)
        assertEquals("没有符合条件的结果", (state as SearchUiState.NoResult).text)
    }

    @Test
    fun `未登录引导登录而不是普通报错`() = runTest(main.dispatcher) {
        repo.onTopics = { _, _, _, _, _ -> throw NgaApiException.NotLoggedIn(null) }
        val vm = SearchViewModel(repo)

        vm.searchTopics("某人的主题", SearchContent.REPLY, fids = listOf(7L))
        advanceUntilIdle()

        val state = vm.uiState.value as SearchUiState.Error
        assertTrue(state.needLogin)
        assertEquals("未登录", state.message)
    }

    @Test
    fun `有下一页只看原始行数`() = runTest(main.dispatcher) {
        repo.onTopics = { _, _, _, _, _ -> topicPage(page = 1, raw = 35, tids = longArrayOf(1, 2)) }
        val vm = SearchViewModel(repo)

        vm.searchTopics("kw", SearchContent.TITLE, fids = listOf(7L))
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
    fun `翻页沿用上次关键词与多版面`() = runTest(main.dispatcher) {
        val vm = SearchViewModel(repo)

        vm.searchTopics(" 显卡 ", SearchContent.TITLE, fids = listOf(428L, 510567L))
        advanceUntilIdle()
        vm.nextPage()
        advanceUntilIdle()
        vm.prevPage()
        advanceUntilIdle()

        assertEquals(listOf(1, 2, 1), repo.topicsCalls.map { it.page })
        assertEquals(setOf("显卡"), repo.topicsCalls.map { it.keyword }.toSet())
        assertEquals(setOf(listOf(428L, 510567L)), repo.topicsCalls.map { it.fids }.toSet())
        assertTrue(repo.topicsCalls.all { it.stid == null })
    }

    @Test
    fun `合集范围独占 忽略 fids 且翻页沿用`() = runTest(main.dispatcher) {
        val vm = SearchViewModel(repo)

        vm.searchTopics("合集词", SearchContent.TITLE, fids = listOf(428L), stid = 90210L)
        advanceUntilIdle()
        vm.nextPage()
        advanceUntilIdle()

        assertTrue(repo.topicsCalls.all { it.fids.isEmpty() })
        assertEquals(setOf<Long?>(90210L), repo.topicsCalls.map { it.stid }.toSet())
        assertEquals(listOf(1, 2), repo.topicsCalls.map { it.page })
    }

    @Test
    fun `多版面去重且最多保留5个`() = runTest(main.dispatcher) {
        val vm = SearchViewModel(repo)

        vm.searchTopics("显卡", SearchContent.TITLE, fids = listOf(1L, 2L, 3L, 2L, 4L, 5L, 6L))
        advanceUntilIdle()

        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), repo.topicsCalls.single().fids)
    }

    @Test
    fun `第一页再点上一页不发请求`() = runTest(main.dispatcher) {
        val vm = SearchViewModel(repo)

        vm.searchTopics("kw", SearchContent.TITLE, fids = listOf(7L))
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
    fun `三类搜索实际发起时写入对应历史`() = runTest(main.dispatcher) {
        val history = FakeSearchHistoryRepository()
        val vm = SearchViewModel(repo, history)
        repo.onUid = { 10000003L }

        vm.searchTopics(" 显卡 ", SearchContent.TITLE, fids = listOf(7L))
        advanceUntilIdle()
        vm.searchForums(" 硬件区 ")
        advanceUntilIdle()
        vm.nextForumsPage()
        advanceUntilIdle()
        vm.findPeople(PeopleMode.UID, " 10000001 ")
        advanceUntilIdle()
        vm.findPeople(PeopleMode.USERNAME, "测试用户乙")
        advanceUntilIdle()

        assertEquals(
            listOf(
                SearchHistoryKind.TOPIC to "显卡",
                SearchHistoryKind.FORUM to "硬件区",
                SearchHistoryKind.USER to "10000001",
                SearchHistoryKind.USER to "测试用户乙",
            ),
            history.recorded,
        )
    }

    @Test
    fun `未选范围 空关键词 非法UID都不记历史`() = runTest(main.dispatcher) {
        val history = FakeSearchHistoryRepository()
        val vm = SearchViewModel(repo, history)

        vm.searchTopics("显卡", SearchContent.TITLE, fids = emptyList())
        vm.searchTopics("   ", SearchContent.TITLE, fids = listOf(7L))
        vm.findPeople(PeopleMode.UID, "不是数字")
        advanceUntilIdle()

        assertTrue(history.recorded.isEmpty())
    }

    @Test
    fun `UID 非纯数字直接报错且不发请求`() = runTest(main.dispatcher) {
        val vm = SearchViewModel(repo)

        vm.findPeople(PeopleMode.UID, "测试用户乙123")
        advanceUntilIdle()

        val state = vm.uiState.value as SearchUiState.Error
        assertEquals("UID 只能是纯数字", state.message)
        assertTrue(repo.uidCalls.isEmpty())
    }

    @Test
    fun `UID 纯数字不反查`() = runTest(main.dispatcher) {
        val vm = SearchViewModel(repo)

        vm.findPeople(PeopleMode.UID, " 10000001 ")
        advanceUntilIdle()

        assertEquals(SearchUiState.Person(10000001L), vm.uiState.value)
        assertTrue("UID 档不该打 ucp get", repo.uidCalls.isEmpty())
    }

    @Test
    fun `用户名走反查`() = runTest(main.dispatcher) {
        repo.onUid = { 10000003L }
        val vm = SearchViewModel(repo)

        vm.findPeople(PeopleMode.USERNAME, "测试用户乙")
        advanceUntilIdle()

        assertEquals(SearchUiState.Person(10000003L), vm.uiState.value)
        assertEquals(listOf("测试用户乙"), repo.uidCalls)
    }

    @Test
    fun `搜人命中消费后回到 Idle`() = runTest(main.dispatcher) {
        val vm = SearchViewModel(repo)

        vm.findPeople(PeopleMode.UID, " 10000001 ")
        advanceUntilIdle()
        assertEquals(SearchUiState.Person(10000001L), vm.uiState.value)

        vm.consumePersonResult()

        assertEquals(SearchUiState.Idle, vm.uiState.value)
    }

    @Test
    fun `反查失败按未登录提示`() = runTest(main.dispatcher) {
        repo.onUid = { throw NgaApiException.NotLoggedIn("需要登录才能按用户名搜索") }
        val vm = SearchViewModel(repo)

        vm.findPeople(PeopleMode.USERNAME, "测试用户乙")
        advanceUntilIdle()

        val state = vm.uiState.value as SearchUiState.Error
        assertTrue(state.needLogin)
        assertEquals("需要登录才能按用户名搜索", state.message)
    }

    @Test
    fun `搜贴表单在 VM 里保留用户选择，返回重挂再播种不覆盖`() = runTest(main.dispatcher) {
        val vm = SearchViewModel(repo)
        val forumOpt = SearchScopeOption(7L, "原神", SearchScopeKind.FORUM)
        val setOpt = SearchScopeOption(5L, "手游合集", SearchScopeKind.SET)

        vm.seedTopicForm(TopicSearchScope(), emptyList())
        vm.setTopicKeyword("原神 版本")
        vm.setTopicContent(SearchContent.TITLE_AND_BODY)
        vm.addTopicScopeOptions(listOf(forumOpt))
        vm.setTopicScope(TopicSearchScope(fids = listOf(7L)))
        vm.addTopicScopeOptions(listOf(setOpt))

        // 模拟：从搜索结果返回后 SearchScreen 重挂 —— 再次播种入口默认值
        vm.seedTopicForm(TopicSearchScope(), emptyList())

        val form = vm.topicForm.value
        assertEquals("原神 版本", form.keyword)
        assertEquals(SearchContent.TITLE_AND_BODY, form.content)
        assertEquals(listOf(7L), form.scope.fids)
        assertEquals(listOf(forumOpt, setOpt), form.options)
    }

    @Test
    fun `入口范围与候选只播种一次且候选按类型和 id 去重`() = runTest(main.dispatcher) {
        val vm = SearchViewModel(repo)
        val optA = SearchScopeOption(7L, "原神", SearchScopeKind.FORUM)
        val optSameIdSet = SearchScopeOption(7L, "合集7", SearchScopeKind.SET)

        vm.seedTopicForm(TopicSearchScope.forum(7L), listOf(optA))
        vm.addTopicScopeOptions(listOf(optA, optSameIdSet))
        // 返回重挂再播种：不能把用户的改动冲掉
        vm.seedTopicForm(TopicSearchScope.forum(999L), listOf(optA))

        val form = vm.topicForm.value
        assertEquals(TopicSearchScope.forum(7L), form.scope)
        assertEquals(listOf(optA, optSameIdSet), form.options)
    }

    @Test
    fun `新入口新 VM 重新播种，不带上一入口的旧参数`() = runTest(main.dispatcher) {
        val first = SearchViewModel(repo)
        first.seedTopicForm(TopicSearchScope(), emptyList())
        first.setTopicKeyword("旧词")
        first.setTopicScope(TopicSearchScope(fids = listOf(7L)))

        val second = SearchViewModel(repo)
        second.seedTopicForm(TopicSearchScope.forum(12L), emptyList())

        val form = second.topicForm.value
        assertEquals("", form.keyword)
        assertEquals(SearchContent.TITLE, form.content)
        assertEquals(TopicSearchScope.forum(12L), form.scope)
    }
}