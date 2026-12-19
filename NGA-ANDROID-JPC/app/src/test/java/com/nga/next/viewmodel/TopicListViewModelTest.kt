package com.nga.next.viewmodel

import com.nga.next.data.TopicListRepository
import com.nga.webapi.api.TopicOrder
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.PrivilegePage
import com.nga.webapi.model.PrivilegeSection
import com.nga.webapi.model.SubForum
import com.nga.webapi.model.TopicListPage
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
    fun `已有数据时重复 open 不重置页码不清列表`() = runTest(main.dispatcher) {
        val vm = TopicListViewModel(repo)
        vm.open(fid = 7)
        advanceUntilIdle()
        vm.goto(page = 2)
        advanceUntilIdle()

        // 正文二级页返回后，页面 LaunchedEffect 会再调一次 open：VM 已有数据必须原样保留——
        // 不回第 1 页、不清列表、不再打一次列表接口。
        vm.open(fid = 7)
        advanceUntilIdle()

        assertEquals(2, vm.uiState.value.page)
        assertTrue(vm.uiState.value.items.isNotEmpty())
        assertEquals(listOf(1, 2), repo.listCalls.map { it.page })
    }

    @Test
    fun `重新进入版面（新 entryId）重置回第一页`() = runTest(main.dispatcher) {
        val vm = TopicListViewModel(repo)
        vm.open(fid = 7, entryId = 1)
        advanceUntilIdle()
        vm.goto(page = 2)
        advanceUntilIdle()

        // 退出后重新进入版面：宿主分配新 entryId，必须回到第 1 页而不是记忆上次的页码。
        vm.open(fid = 7, entryId = 2)
        advanceUntilIdle()

        assertEquals(1, vm.uiState.value.page)
        assertEquals(listOf(1, 2, 1), repo.listCalls.map { it.page })
    }

    @Test
    fun `手动刷新置 refreshing 并在完成后复位`() = runTest(main.dispatcher) {
        val vm = TopicListViewModel(repo)
        vm.open(fid = 7)
        advanceUntilIdle()
        vm.goto(page = 2)
        advanceUntilIdle()

        vm.refresh()
        assertTrue(vm.uiState.value.refreshing)
        advanceUntilIdle()

        assertFalse(vm.uiState.value.refreshing)
        assertEquals(2, vm.uiState.value.page)
        assertEquals(2, repo.listCalls.last().page)
        assertTrue(repo.listCalls.last().force)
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
    fun `手动刷新跳过列表缓存 其余入口允许命中缓存`() = runTest(main.dispatcher) {
        val vm = TopicListViewModel(repo)
        vm.open(fid = 7)
        advanceUntilIdle()
        vm.goto(page = 2)
        advanceUntilIdle()
        vm.refresh()
        advanceUntilIdle()
        vm.toggleDigest()
        advanceUntilIdle()

        // open / 翻页 / 切精华都允许吃 2 分钟缓存；只有手动刷新 force=true 必须回源。
        assertEquals(listOf(false, false, true, false), repo.listCalls.map { it.force })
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
    fun `精华区独立入口 open(digestOnly=true) 直接按精华模式拉第一页`() = runTest(main.dispatcher) {
        val vm = TopicListViewModel(repo)
        vm.open(fid = 7, digestOnly = true)
        advanceUntilIdle()

        assertTrue(vm.uiState.value.digestOnly)
        assertEquals(1, vm.uiState.value.page)
        val call = repo.listCalls.single()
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

    @Test
    fun `列表成功 子版面与合集名透传到状态`() = runTest(main.dispatcher) {
        val subForums = listOf(
            SubForum(id = 510567, name = "综合讨论"),
            SubForum(id = 47206901, name = "[股市]技术分析", mirrorId = 510567, bit = 16),
        )
        repo.onList = { _, _, _, _, _ ->
            topicPage().copy(collectionName = "独立游戏", subForums = subForums)
        }
        val vm = TopicListViewModel(repo)
        vm.open(fid = 541)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals("独立游戏", state.collectionName)
        assertEquals(subForums, state.subForums)
        assertTrue(state.subForums[1].isCollection)
    }

    @Test
    fun `打开权限弹窗 成功加载权限页`() = runTest(main.dispatcher) {
        repo.onPrivileges = { fid ->
            PrivilegePage(listOf(PrivilegeSection("版面层级", "公开版面")))
        }
        val vm = TopicListViewModel(repo)
        vm.open(fid = 7)
        advanceUntilIdle()

        vm.openPrivileges()
        advanceUntilIdle()

        val state = vm.privileges.value!!
        assertFalse(state.loading)
        assertNull(state.error)
        assertFalse(state.page!!.isEmpty)
        assertEquals("版面层级", state.page!!.sections.single().title)
        assertEquals(7L, repo.privilegeCalls.single())
    }

    @Test
    fun `权限弹窗失败 转成可读文案不向上抛`() = runTest(main.dispatcher) {
        repo.onPrivileges = { throw NgaApiException.ApiError(404, 56, "56:版面ID7不存在") }
        val vm = TopicListViewModel(repo)
        vm.open(fid = 7)
        advanceUntilIdle()

        vm.openPrivileges()
        advanceUntilIdle()

        val state = vm.privileges.value!!
        assertFalse(state.loading)
        assertNull(state.page)
        // 业务码前缀剥掉，服务端文案透出（404 + 56:版面ID<fid>不存在）
        assertEquals("版面ID7不存在", state.error)
    }

    @Test
    fun `合集视图打开权限弹窗 用父版面 fid 且标注父版面`() = runTest(main.dispatcher) {
        // 合集没有自己的权限页：__F.fid 在合集里指父版面（合集名在 set_topic_subject）
        repo.onList = { _, _, _, _, _ ->
            topicPage().copy(collectionName = "[股市]技术分析", forumFid = 510567)
        }
        repo.onPrivileges = { PrivilegePage(listOf(PrivilegeSection("版面层级", "公开版面"))) }
        val vm = TopicListViewModel(repo)
        vm.open(fid = 0, stid = 47206901)
        advanceUntilIdle()

        vm.openPrivileges(isCollection = true)
        advanceUntilIdle()

        assertEquals(510567L, repo.privilegeCalls.single())
        val state = vm.privileges.value!!
        assertTrue(state.parentOfCollection)
        assertNull(state.error)
        assertNotNull(state.page)
    }

    @Test
    fun `合集视图拿不到父版面 不发请求只给错误文案`() = runTest(main.dispatcher) {
        repo.onList = { _, _, _, _, _ -> topicPage().copy(collectionName = "[股市]技术分析") }
        val vm = TopicListViewModel(repo)
        vm.open(fid = 0, stid = 47206901)
        advanceUntilIdle()

        vm.openPrivileges(isCollection = true)
        advanceUntilIdle()

        assertTrue(repo.privilegeCalls.isEmpty())
        val state = vm.privileges.value!!
        assertEquals("合集没有可查询权限的父版面", state.error)
        assertTrue(state.parentOfCollection)
        assertNull(state.page)
    }

    @Test
    fun `未定位版面打开权限弹窗 不发请求只给错误文案`() = runTest(main.dispatcher) {
        val vm = TopicListViewModel(repo)

        vm.openPrivileges()
        advanceUntilIdle()

        assertTrue(repo.privilegeCalls.isEmpty())
        val state = vm.privileges.value!!
        assertEquals("这个版面没有权限页", state.error)
        assertFalse(state.parentOfCollection)
        assertNull(state.page)
    }

    @Test
    fun `负极版面号也算有效 照常请求权限页`() = runTest(main.dispatcher) {
        // 游戏版 / 网事杂谈这类版面号是负数（少前2：追放实测 -134225），不能按 <= 0 判无效
        repo.onPrivileges = { PrivilegePage(listOf(PrivilegeSection("版面层级", "公开版面"))) }
        val vm = TopicListViewModel(repo)
        vm.open(fid = -134225)
        advanceUntilIdle()

        vm.openPrivileges()
        advanceUntilIdle()

        assertEquals(-134225L, repo.privilegeCalls.single())
        assertNull(vm.privileges.value!!.error)
    }

    @Test
    fun `关闭权限弹窗 状态回到未打开`() = runTest(main.dispatcher) {
        val vm = TopicListViewModel(repo)
        vm.open(fid = 7)
        advanceUntilIdle()

        vm.openPrivileges()
        advanceUntilIdle()
        assertNotNull(vm.privileges.value)

        vm.dismissPrivileges()
        assertNull(vm.privileges.value)
    }
}

data class ListCall(
    val fid: Long,
    val stid: Long?,
    val page: Int,
    val order: TopicOrder?,
    val digest: Boolean,
    /** 是否跳过列表缓存（手动刷新为 true）。 */
    val force: Boolean = false,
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
    var onPrivileges: suspend (Long) -> PrivilegePage = { PrivilegePage(emptyList()) },
) : TopicListRepository {

    val listCalls = mutableListOf<ListCall>()
    val searchCalls = mutableListOf<SearchRequestCall>()
    val privilegeCalls = mutableListOf<Long>()

    override suspend fun list(
        fid: Long,
        stid: Long?,
        page: Int,
        orderBy: TopicOrder?,
        digestOnly: Boolean,
        force: Boolean,
    ): TopicListPage {
        listCalls += ListCall(fid, stid, page, orderBy, digestOnly, force)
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

    override suspend fun privileges(fid: Long): PrivilegePage {
        privilegeCalls += fid
        return onPrivileges(fid)
    }
}
