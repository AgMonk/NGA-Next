package com.nga.next.viewmodel

import com.nga.next.data.TopicListRepository
import com.nga.webapi.api.TopicOrder
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.TopicListPage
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
 * 版面主题列表 VM（4.2–4.7）：排序循环、精华入口切换、列表内搜索状态机。
 *
 * 契约口径：
 * - 合集与版面是两套入口（`stid=` / `fid=`），精华也同样分两套参数，
 *   参数名由 [com.nga.webapi.api.TopicListApi] 的测试锁住，这里只验证「传给仓库的是哪一档」；
 * - 搜索 410 无结果是合法终态（`noResult`），不是错误；
 * - 退出搜索要原样回到列表（页码/排序/精华开关都不能丢）。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TopicListViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val repo = FakeTopicListRepository()

    @Test
    fun `打开版面 载入第一页且默认不带排序`() = runTest(main.dispatcher) {
        val vm = TopicListViewModel(repo)

        vm.open(fid = 7)
        advanceUntilIdle()

        val call = repo.listCalls.single()
        assertEquals(7L, call.fid)
        assertNull(call.stid)
        assertEquals(1, call.page)
        assertNull(call.order)
        assertFalse(call.digest)
        assertEquals(1, vm.uiState.value.page)
        assertTrue(vm.uiState.value.items.isNotEmpty())
    }

    @Test
    fun `打开合集 只带 stid`() = runTest(main.dispatcher) {
        val vm = TopicListViewModel(repo)

        vm.open(fid = 510567, stid = 47206901)
        advanceUntilIdle()

        assertEquals(47206901L, repo.listCalls.single().stid)
    }

    @Test
    fun `排序循环 默认-回复-发帖-默认`() = runTest(main.dispatcher) {
        val vm = TopicListViewModel(repo)
        vm.open(fid = 7)
        advanceUntilIdle()

        repeat(3) {
            vm.cycleOrder()
            advanceUntilIdle()
        }

        // 第一次 open 不带 order_by，之后三次依次是回复 / 发帖 / 默认
        assertEquals(
            listOf(null, TopicOrder.LAST_POST_DESC, TopicOrder.POST_DATE_DESC, null),
            repo.listCalls.map { it.order },
        )
    }

    @Test
    fun `精华开关 换入口并回第一页`() = runTest(main.dispatcher) {
        val vm = TopicListViewModel(repo)
        vm.open(fid = 7)
        advanceUntilIdle()
        vm.goto(3)
        advanceUntilIdle()
        assertEquals(3, repo.listCalls.last().page)

        vm.toggleDigest()
        advanceUntilIdle()

        assertTrue(vm.uiState.value.digestOnly)
        assertEquals(1, vm.uiState.value.page)
        val call = repo.listCalls.last()
        assertTrue(call.digest)
        assertEquals(1, call.page)
    }

    @Test
    fun `合集精华 同样走仓库的 stid 分支`() = runTest(main.dispatcher) {
        val vm = TopicListViewModel(repo)
        vm.open(fid = 510567, stid = 47206901)
        advanceUntilIdle()

        vm.toggleDigest(stid = 47206901)
        advanceUntilIdle()

        val call = repo.listCalls.last()
        assertTrue(call.digest)
        assertEquals(47206901L, call.stid)
    }

    @Test
    fun `列表内搜索 范围锁定当前版面`() = runTest(main.dispatcher) {
        val vm = TopicListViewModel(repo)
        vm.open(fid = 7)
        advanceUntilIdle()

        vm.search("显卡", SearchContent.TITLE)
        advanceUntilIdle()

        val call = repo.searchCalls.single()
        assertEquals("显卡", call.keyword)
        assertEquals(4, call.content)
        assertEquals(7L, call.fid)
        assertNull(call.stid)
        assertEquals(1, call.page)

        val search = vm.uiState.value.search!!
        assertEquals(1, search.page)
        assertTrue(search.items.isNotEmpty())
    }

    @Test
    fun `合集内搜索 带 stid 且不混 fid`() = runTest(main.dispatcher) {
        val vm = TopicListViewModel(repo)
        vm.open(fid = 510567, stid = 47206901)
        advanceUntilIdle()

        vm.search("合集词", SearchContent.TITLE_AND_BODY, stid = 47206901)
        advanceUntilIdle()

        val call = repo.searchCalls.single()
        assertEquals(47206901L, call.stid)
        assertEquals(5, call.content)
    }

    @Test
    fun `搜索 410 无结果是合法终态`() = runTest(main.dispatcher) {
        repo.onSearch = { _, _, _, _, _ -> throw NgaApiException.NoResult("没有符合条件的结果") }
        val vm = TopicListViewModel(repo)
        vm.open(fid = 7)
        advanceUntilIdle()

        vm.search("不存在的词", SearchContent.TITLE)
        advanceUntilIdle()

        val search = vm.uiState.value.search!!
        assertTrue(search.noResult)
        assertNull(search.error)
        assertFalse(search.hasNext)
    }

    @Test
    fun `搜索未登录引导登录而不是普通报错`() = runTest(main.dispatcher) {
        repo.onSearch = { _, _, _, _, _ -> throw NgaApiException.NotLoggedIn(null) }
        val vm = TopicListViewModel(repo)
        vm.open(fid = 7)
        advanceUntilIdle()

        vm.search("kw", SearchContent.TITLE)
        advanceUntilIdle()

        val search = vm.uiState.value.search!!
        assertTrue(search.needLogin)
        assertEquals("搜索需要登录", search.error)
    }

    @Test
    fun `搜索翻页整页替换 末页信号看原始行数`() = runTest(main.dispatcher) {
        repo.onSearch = { _, _, _, _, page -> topicPage(page = page, raw = if (page == 1) 35 else 0) }
        val vm = TopicListViewModel(repo)
        vm.open(fid = 7)
        advanceUntilIdle()

        vm.search("kw", SearchContent.TITLE)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.search!!.hasNext)

        vm.searchNext()
        advanceUntilIdle()

        val second = vm.uiState.value.search!!
        assertEquals(2, second.page)
        assertTrue(second.hasPrev)
        assertFalse("返回 0 行才是到底", second.hasNext)
        assertEquals(listOf(1, 2), repo.searchCalls.map { it.page })
    }

    @Test
    fun `退出搜索 原样回到列表`() = runTest(main.dispatcher) {
        val vm = TopicListViewModel(repo)
        vm.open(fid = 7)
        advanceUntilIdle()
        vm.goto(2)
        advanceUntilIdle()

        vm.search("kw", SearchContent.TITLE)
        advanceUntilIdle()
        vm.exitSearch()

        val state = vm.uiState.value
        assertNull(state.search)
        assertEquals(2, state.page)
    }

    @Test
    fun `空关键词不发请求`() = runTest(main.dispatcher) {
        val vm = TopicListViewModel(repo)
        vm.open(fid = 7)
        advanceUntilIdle()

        vm.search("   ", SearchContent.TITLE)
        advanceUntilIdle()

        assertTrue(repo.searchCalls.isEmpty())
        assertNull(vm.uiState.value.search)
    }
}

data class ListCall(
    val fid: Long,
    val stid: Long?,
    val page: Int,
    val order: TopicOrder?,
    val digest: Boolean,
)

data class SearchRequestCall(
    val keyword: String,
    val content: Int,
    val fid: Long,
    val stid: Long?,
    val page: Int,
)

/** 列表仓库假实现：记录每次调用的范围/页码/参数档位。 */
class FakeTopicListRepository(
    var onList: suspend (Long, Long?, Int, TopicOrder?, Boolean) -> TopicListPage =
        { _, _, page, _, _ -> topicPage(page = page, raw = 35, tids = longArrayOf(4001)) },
    var onSearch: suspend (String, Int, Long, Long?, Int) -> TopicListPage =
        { _, _, _, _, page -> topicPage(page = page, raw = 35, tids = longArrayOf(5001)) },
) : TopicListRepository {

    val listCalls = mutableListOf<ListCall>()
    val searchCalls = mutableListOf<SearchRequestCall>()

    override suspend fun list(
        fid: Long,
        stid: Long?,
        page: Int,
        orderBy: TopicOrder?,
        digestOnly: Boolean,
    ): TopicListPage {
        listCalls += ListCall(fid, stid, page, orderBy, digestOnly)
        return onList(fid, stid, page, orderBy, digestOnly)
    }

    override suspend fun search(
        keyword: String,
        content: Int,
        fid: Long,
        stid: Long?,
        page: Int,
    ): TopicListPage {
        searchCalls += SearchRequestCall(keyword, content, fid, stid, page)
        return onSearch(keyword, content, fid, stid, page)
    }
}
