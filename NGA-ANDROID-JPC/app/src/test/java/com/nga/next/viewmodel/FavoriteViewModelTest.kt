package com.nga.next.viewmodel

import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.FavoriteFolderGroup
import com.nga.webapi.model.FavoriteFolderPage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * 收藏夹 VM（10.1/10.2）：夹列表 → 夹内列表是页内切换（不占路由），
 * 翻页与主题列表同一套口径（显式按钮 + 按原始行数判断）。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FavoriteViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val repo = FakeFavoriteRepository()

    @Test
    fun `进入即加载夹列表`() = runTest(main.dispatcher) {
        repo.onFolders = { _, _ -> FavoriteFolderPage(listOf(folder(72), folder(73, "技术")) , hasMore = true) }

        val vm = FavoriteViewModel(repo)
        advanceUntilIdle()

        val state = vm.uiState.value as FavoriteUiState.FolderList
        assertEquals(listOf(72L, 73L), state.folders.map { it.id })
        assertTrue(state.hasMore)
        assertEquals(listOf<Pair<Int, Long?>>(1 to null), repo.folderCalls)
    }

    @Test
    fun `空夹列表给文案而不是空白页`() = runTest(main.dispatcher) {
        repo.onFolders = { _, _ -> FavoriteFolderPage(emptyList()) }

        val vm = FavoriteViewModel(repo)
        advanceUntilIdle()

        val state = vm.uiState.value as FavoriteUiState.Error
        assertFalse(state.needLogin)
        assertEquals("还没有收藏夹或尚未登录", state.message)
    }

    @Test
    fun `未登录提示登录`() = runTest(main.dispatcher) {
        repo.onFolders = { _, _ -> throw NgaApiException.NotLoggedIn(null) }

        val vm = FavoriteViewModel(repo)
        advanceUntilIdle()

        val state = vm.uiState.value as FavoriteUiState.Error
        assertTrue(state.needLogin)
        assertEquals("收藏夹需要登录后查看", state.message)
    }

    @Test
    fun `进夹首页只显示下一页`() = runTest(main.dispatcher) {
        repo.onTopics = { _, _, _ -> topicPage(page = 1, raw = 20, tids = longArrayOf(1, 2, 3)) }
        val vm = FavoriteViewModel(repo)
        advanceUntilIdle()

        vm.openFolder(folder(72))
        advanceUntilIdle()

        val state = vm.uiState.value as FavoriteUiState.TopicList
        assertEquals(72L, state.folder.id)
        assertEquals(1, state.page)
        assertEquals(3, state.items.size)
        assertTrue(state.hasNext)
        assertFalse(state.hasPrev)
        assertFalse(state.isEmptyPage)
        assertEquals(listOf<Triple<Long, Int, Long?>>(Triple(72L, 1, null)), repo.topicCalls)
    }

    @Test
    fun `夹内翻到底给出空页标记`() = runTest(main.dispatcher) {
        repo.onTopics = { _, _, _ -> topicPage(page = 3, raw = 0) }
        val vm = FavoriteViewModel(repo)
        advanceUntilIdle()

        vm.gotoPage(folder(72), 3)
        advanceUntilIdle()

        val state = vm.uiState.value as FavoriteUiState.TopicList
        assertTrue(state.isEmptyPage)
        assertFalse(state.hasNext)
        assertTrue("第 3 页可以回上一页", state.hasPrev)
    }

    @Test
    fun `页码小于 1 不发请求`() = runTest(main.dispatcher) {
        val vm = FavoriteViewModel(repo)
        advanceUntilIdle()
        val before = vm.uiState.value

        vm.gotoPage(folder(72), 0)
        advanceUntilIdle()

        assertTrue(repo.topicCalls.isEmpty())
        assertEquals(before, vm.uiState.value)
    }

    // ---------------- 10.4–10.6 写操作 ----------------

    @Test
    fun `取消收藏按行键发请求并重载当前页`() = runTest(main.dispatcher) {
        repo.onTopics = { _, _, _ -> topicPage(page = 1, raw = 20, tids = longArrayOf(1)) }
        val vm = FavoriteViewModel(repo)
        advanceUntilIdle()
        vm.openFolder(folder(72))
        advanceUntilIdle()

        var msg = ""
        vm.removeFavorite(folder(72, length = 5), key = "47389174_886330788", page = 1) { msg = it }
        advanceUntilIdle()

        // 楼层行必须发 <tid>_<pid>，裸 tid 会误删主楼收藏
        assertEquals(listOf(FakeFavoriteRepository.RemoveCall(72, listOf("47389174_886330788"), 1)), repo.removeCalls)
        assertEquals("操作成功", msg)
        assertEquals(listOf<Triple<Long, Int, Long?>>(Triple(72L, 1, null), Triple(72L, 1, null)), repo.topicCalls)
        assertEquals("重载后夹内条数 -1", 4, (vm.uiState.value as FavoriteUiState.TopicList).folder.length)
    }

    @Test
    fun `取消收藏失败给出错误文案且不重载`() = runTest(main.dispatcher) {
        repo.onTopics = { _, _, _ -> topicPage(page = 1, raw = 20, tids = longArrayOf(1)) }
        repo.onRemove = { _, _, _ -> throw NgaApiException.ApiError(500, null, "boom") }
        val vm = FavoriteViewModel(repo)
        advanceUntilIdle()
        vm.openFolder(folder(72))
        advanceUntilIdle()

        var msg = ""
        vm.removeFavorite(folder(72), key = "1", page = 1) { msg = it }
        advanceUntilIdle()

        assertTrue("应回落到兜底文案：$msg", msg.isNotBlank() && msg != "操作成功")
        assertEquals("失败不重载", 1, repo.topicCalls.size)
    }

    @Test
    fun `改名保留原有 opt 位`() = runTest(main.dispatcher) {
        val vm = FavoriteViewModel(repo)
        advanceUntilIdle()

        // type=1 公开 + 默认 → opt=3；改名只带 name，opt 必须原样保留
        vm.modifyFolder(folder(72, type = 1, default = 1), name = "硬件")
        advanceUntilIdle()

        assertEquals(FakeFavoriteRepository.ModifyCall(72, "硬件", 3), repo.modifyCalls.single())
        assertEquals("成功后回到夹列表", 2, repo.folderCalls.size)
    }

    @Test
    fun `公开且默认的组合位不当成私密`() = runTest(main.dispatcher) {
        // 服务端把「公开+默认」存成 type=3：type == 1 的判据会把它当私密夹
        val both = folder(72, type = 3, default = 1)
        assertTrue(both.isPublic)
        assertTrue(both.isDefault)
        assertEquals(3, both.optValue)
        assertFalse("取消公开后仍保留默认位", (both.optValue xor 1) and 1 != 0)
    }

    @Test
    fun `设为默认只加 2 位`() = runTest(main.dispatcher) {
        val vm = FavoriteViewModel(repo)
        advanceUntilIdle()

        vm.modifyFolder(folder(72, type = 1, default = 0), opt = 3)
        advanceUntilIdle()

        assertEquals(FakeFavoriteRepository.ModifyCall(72, "", 3), repo.modifyCalls.single())
    }

    @Test
    fun `删除收藏夹后重载夹列表`() = runTest(main.dispatcher) {
        val vm = FavoriteViewModel(repo)
        advanceUntilIdle()

        var msg = ""
        vm.deleteFolder(folder(72)) { msg = it }
        advanceUntilIdle()

        assertEquals(listOf(72L), repo.deleteCalls)
        assertEquals("操作成功", msg)
        assertEquals(2, repo.folderCalls.size)
    }

    @Test
    fun `删除收藏夹失败给出错误文案`() = runTest(main.dispatcher) {
        repo.onDelete = { throw NgaApiException.ApiError(500, null, "boom") }
        val vm = FavoriteViewModel(repo)
        advanceUntilIdle()

        var msg = ""
        vm.deleteFolder(folder(72)) { msg = it }
        advanceUntilIdle()

        assertTrue("应回落到兜底文案：$msg", msg.isNotBlank() && msg != "操作成功")
        assertEquals("失败不重载", 1, repo.folderCalls.size)
    }

    // ---------------- B3.6 分组 tab ----------------

    @Test
    fun `夹列表按 type 位出分组 tab 并可筛选`() = runTest(main.dispatcher) {
        repo.onFolders = { _, _ ->
            FavoriteFolderPage(
                listOf(
                    folder(72, name = "默认", type = 2, default = 1),
                    folder(73, name = "公开", type = 1, default = 0),
                    folder(74, name = "私密", type = 0, default = 0),
                ),
            )
        }
        val vm = FavoriteViewModel(repo)
        advanceUntilIdle()

        val state = vm.uiState.value as FavoriteUiState.FolderList
        assertEquals(FavoriteFolderGroup.ALL, state.selectedGroup)
        assertEquals(
            listOf(
                FavoriteFolderGroup.ALL,
                FavoriteFolderGroup.DEFAULT,
                FavoriteFolderGroup.PUBLIC,
                FavoriteFolderGroup.PRIVATE,
            ),
            vm.visibleGroups,
        )
        assertEquals(listOf(72L, 73L, 74L), vm.filteredFolders.map { it.id })

        vm.selectGroup(FavoriteFolderGroup.PUBLIC)
        val filtered = vm.uiState.value as FavoriteUiState.FolderList
        assertEquals(FavoriteFolderGroup.PUBLIC, filtered.selectedGroup)
        assertEquals(listOf(73L), vm.filteredFolders.map { it.id })
        // 分组筛选只改列表，不发夹内请求
        assertTrue(repo.topicCalls.isEmpty())
    }

    @Test
    fun `切到空分组不生效也不发请求`() = runTest(main.dispatcher) {
        repo.onFolders = { _, _ ->
            FavoriteFolderPage(
                listOf(
                    folder(72, type = 2, default = 1),
                    folder(73, type = 1, default = 0),
                ),
            )
        }
        val vm = FavoriteViewModel(repo)
        advanceUntilIdle()

        vm.selectGroup(FavoriteFolderGroup.PRIVATE)
        val state = vm.uiState.value as FavoriteUiState.FolderList
        assertEquals(FavoriteFolderGroup.ALL, state.selectedGroup)
        assertTrue(repo.topicCalls.isEmpty())
    }

    @Test
    fun `重载后已空分组回落到全部`() = runTest(main.dispatcher) {
        repo.onFolders = { _, _ ->
            FavoriteFolderPage(
                listOf(
                    folder(72, type = 2, default = 1),
                    folder(73, type = 1, default = 0),
                ),
            )
        }
        val vm = FavoriteViewModel(repo)
        advanceUntilIdle()
        vm.selectGroup(FavoriteFolderGroup.DEFAULT)
        advanceUntilIdle()
        assertEquals(
            FavoriteFolderGroup.DEFAULT,
            (vm.uiState.value as FavoriteUiState.FolderList).selectedGroup,
        )

        // 默认夹被删/改位后重载只剩公开夹：上次的 DEFAULT 组已空 → 回落 ALL
        repo.onFolders = { _, _ -> FavoriteFolderPage(listOf(folder(73, type = 1, default = 0))) }
        vm.loadFolders()
        advanceUntilIdle()

        val state = vm.uiState.value as FavoriteUiState.FolderList
        assertEquals(FavoriteFolderGroup.ALL, state.selectedGroup)
        assertEquals(listOf(73L), state.folders.map { it.id })
    }

    @Test
    fun `重载后仍存在的分组保持选中`() = runTest(main.dispatcher) {
        repo.onFolders = { _, _ ->
            FavoriteFolderPage(
                listOf(
                    folder(72, type = 2, default = 1),
                    folder(73, type = 1, default = 0),
                ),
            )
        }
        val vm = FavoriteViewModel(repo)
        advanceUntilIdle()
        vm.selectGroup(FavoriteFolderGroup.PUBLIC)
        advanceUntilIdle()

        // 重载（改名/改公开后刷新）：公开夹仍在，分组不被打回全部
        vm.loadFolders()
        advanceUntilIdle()

        val state = vm.uiState.value as FavoriteUiState.FolderList
        assertEquals(FavoriteFolderGroup.PUBLIC, state.selectedGroup)
        assertEquals(listOf(73L), vm.filteredFolders.map { it.id })
    }

    @Test
    fun `分组切换不冲掉夹内分页`() = runTest(main.dispatcher) {
        repo.onTopics = { _, page, _ -> topicPage(page = page, raw = 20, tids = longArrayOf(1)) }
        val vm = FavoriteViewModel(repo)
        advanceUntilIdle()
        vm.openFolder(folder(72, type = 2, default = 1))
        advanceUntilIdle()
        vm.gotoPage(folder(72, type = 2, default = 1), 2)
        advanceUntilIdle()

        // 夹内态下调分组：不应该把夹内列表冲回夹列表
        vm.selectGroup(FavoriteFolderGroup.DEFAULT)
        advanceUntilIdle()

        val state = vm.uiState.value as FavoriteUiState.TopicList
        assertEquals(72L, state.folder.id)
        assertEquals(2, state.page)
    }
}