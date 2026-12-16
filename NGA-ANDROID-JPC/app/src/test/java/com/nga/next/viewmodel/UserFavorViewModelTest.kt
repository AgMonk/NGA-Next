package com.nga.next.viewmodel

import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.FavoriteFolderPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 8.10 用户收藏夹（只读）：所有请求都必须带上被查看者的 uid。 */
class UserFavorViewModelTest {

    private val main = StandardTestDispatcher()
    private lateinit var repo: FakeFavoriteRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(main)
        repo = FakeFavoriteRepository()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `加载他人夹带 uid`() = runTest(main) {
        val vm = UserFavorViewModel(repo)
        vm.load(39841854L)
        advanceUntilIdle()

        val s = vm.uiState.value as UserFavorUiState.Folders
        assertEquals(1, s.items.size)
        assertEquals(listOf(1 to 39841854L), repo.folderCalls)
    }

    @Test
    fun `打开夹带 uid 并支持翻页`() = runTest(main) {
        val vm = UserFavorViewModel(repo)
        vm.load(39841854L)
        advanceUntilIdle()

        val folder = (vm.uiState.value as UserFavorUiState.Folders).items.single()
        vm.openFolder(folder, page = 2)
        advanceUntilIdle()

        val s = vm.uiState.value as UserFavorUiState.Topics
        assertEquals(2, s.page)
        assertTrue(s.hasPrev)
        assertEquals(listOf(Triple(folder.id, 2, 39841854L)), repo.topicCalls)
    }

    @Test
    fun `夹列表失败只置错误不清页`() = runTest(main) {
        repo.onFolders = { _, _ -> throw NgaApiException.ParseError("该用户设置了隐私") }
        val vm = UserFavorViewModel(repo)
        vm.load(39841854L)
        advanceUntilIdle()

        val s = vm.uiState.value as UserFavorUiState.Folders
        assertEquals("解析失败（该用户设置了隐私）", s.error)
        assertTrue(s.items.isEmpty())
    }

    @Test
    fun `未登录引导登录态`() = runTest(main) {
        repo.onFolders = { _, _ -> throw NgaApiException.NotLoggedIn("请先登录") }
        val vm = UserFavorViewModel(repo)
        vm.load(39841854L)
        advanceUntilIdle()

        val s = vm.uiState.value as UserFavorUiState.Error
        assertTrue(s.needLogin)
    }

    @Test
    fun `同 uid 重复进页不重发请求`() = runTest(main) {
        val vm = UserFavorViewModel(repo)
        vm.load(39841854L)
        advanceUntilIdle()
        vm.load(39841854L)
        advanceUntilIdle()

        assertEquals(1, repo.folderCalls.size)
    }

    @Test
    fun `夹内翻到第 2 页后重复 load 保持夹内页与页码`() = runTest(main) {
        val vm = UserFavorViewModel(repo)
        vm.load(39841854L)
        advanceUntilIdle()

        val folder = (vm.uiState.value as UserFavorUiState.Folders).items.single()
        vm.openFolder(folder, page = 2)
        advanceUntilIdle()

        // 回退进入再触发一次 load：夹内第 2 页的列表与页码不能被夹列表冲掉。
        vm.load(39841854L)
        advanceUntilIdle()

        val s = vm.uiState.value as UserFavorUiState.Topics
        assertEquals(2, s.page)
        assertTrue(s.hasPrev)
        assertEquals(1, repo.topicCalls.size)
    }
}
