package com.nga.next.viewmodel

import com.nga.next.data.TopicBookmarkEntry
import com.nga.next.data.TopicBookmarkRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * 楼层书签 VM（分包 B）：假仓库覆盖刷新成功 / 失败文案 / 空态 / 收藏 / 单条删除 / 清空。
 * 不引 Robolectric、不建 inMemory Room。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TopicBookmarkViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private fun entry(tid: Long, pid: Long = 100, lou: Int = 1, page: Int = 1) =
        TopicBookmarkEntry(
            tid = tid,
            pid = pid,
            lou = lou,
            page = page,
            title = "主题$tid",
            summary = "摘要",
            createdAt = System.currentTimeMillis(),
        )

    private class FakeBookmarkRepo(
        var entries: List<TopicBookmarkEntry> = emptyList(),
        var listError: Throwable? = null,
        var addError: Throwable? = null,
        var removeError: Throwable? = null,
        var clearError: Throwable? = null,
    ) : TopicBookmarkRepository {

        val listCalls = mutableListOf<Unit>()
        val addCalls = mutableListOf<TopicBookmarkEntry>()
        val removeCalls = mutableListOf<Pair<Long, Long>>()
        val clearCalls = mutableListOf<Int>()

        override suspend fun add(
            tid: Long,
            pid: Long,
            lou: Int,
            page: Int,
            title: String,
            summary: String,
        ) {
            addCalls += TopicBookmarkEntry(tid, pid, lou, page, title, summary, System.currentTimeMillis())
            addError?.let { throw it }
        }

        override suspend fun remove(tid: Long, pid: Long) {
            removeCalls += tid to pid
            removeError?.let { throw it }
        }

        override suspend fun clear() {
            clearCalls += 1
            clearError?.let { throw it }
        }

        override suspend fun list(): List<TopicBookmarkEntry> {
            listCalls += Unit
            listError?.let { throw it }
            return entries
        }

        override fun observe(): Flow<List<TopicBookmarkEntry>> = flowOf(entries)
    }

    @Test
    fun `refresh 成功加载列表并清空错误`() = runTest(main.dispatcher) {
        val repo = FakeBookmarkRepo(entries = listOf(entry(11), entry(22)))
        val vm = TopicBookmarkViewModel(repo)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertFalse(state.loading)
        assertNull(state.error)
        assertFalse(state.empty)
        assertEquals(listOf(11L, 22L), state.entries.map { it.tid })
        assertEquals(1, repo.listCalls.size)
    }

    @Test
    fun `refresh 失败吞成可读错误文案`() = runTest(main.dispatcher) {
        val repo = FakeBookmarkRepo(listError = IllegalStateException("本地库不可用"))
        val vm = TopicBookmarkViewModel(repo)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertFalse(state.loading)
        assertTrue(state.empty)
        assertTrue(state.error?.contains("本地库不可用") == true)
    }

    @Test
    fun `空列表标记空态且无错误`() = runTest(main.dispatcher) {
        val repo = FakeBookmarkRepo(entries = emptyList())
        val vm = TopicBookmarkViewModel(repo)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state.empty)
        assertNull(state.error)
    }

    @Test
    fun `add 收藏成功后刷新列表`() = runTest(main.dispatcher) {
        val repo = FakeBookmarkRepo(entries = listOf(entry(11)))
        val vm = TopicBookmarkViewModel(repo)
        advanceUntilIdle()

        vm.add(tid = 22, pid = 202, lou = 5, page = 2, title = "主题22", summary = "摘要")
        advanceUntilIdle()

        assertEquals(1, repo.addCalls.size)
        assertEquals(22L, repo.addCalls.single().tid)
        // init 一次 + 收藏成功后刷新一次
        assertEquals(2, repo.listCalls.size)
    }

    @Test
    fun `add 失败保留现有列表并提示错误`() = runTest(main.dispatcher) {
        val repo = FakeBookmarkRepo(
            entries = listOf(entry(11)),
            addError = IllegalStateException("本地库不可用"),
        )
        val vm = TopicBookmarkViewModel(repo)
        advanceUntilIdle()

        vm.add(tid = 22, pid = 202, lou = 5, page = 2, title = "主题22", summary = "摘要")
        advanceUntilIdle()

        assertEquals(1, repo.addCalls.size)
        assertEquals(1, vm.uiState.value.entries.size)
        assertTrue(vm.uiState.value.error?.contains("本地库不可用") == true)
    }

    @Test
    fun `remove 删除单条并刷新列表`() = runTest(main.dispatcher) {
        val repo = FakeBookmarkRepo(entries = listOf(entry(11), entry(22)))
        val vm = TopicBookmarkViewModel(repo)
        advanceUntilIdle()

        vm.remove(11, 100)
        advanceUntilIdle()

        assertEquals(listOf(11L to 100L), repo.removeCalls)
        // init 一次 + 删除成功后刷新一次
        assertEquals(2, repo.listCalls.size)
    }

    @Test
    fun `clearAll 清空本地列表`() = runTest(main.dispatcher) {
        val repo = FakeBookmarkRepo(entries = listOf(entry(11), entry(22)))
        val vm = TopicBookmarkViewModel(repo)
        advanceUntilIdle()

        vm.clearAll()
        advanceUntilIdle()

        assertEquals(listOf(1), repo.clearCalls)
        assertTrue(vm.uiState.value.entries.isEmpty())
    }

    @Test
    fun `clearAll 失败保留列表并提示错误`() = runTest(main.dispatcher) {
        val repo = FakeBookmarkRepo(
            entries = listOf(entry(11), entry(22)),
            clearError = IllegalStateException("本地库不可用"),
        )
        val vm = TopicBookmarkViewModel(repo)
        advanceUntilIdle()

        vm.clearAll()
        advanceUntilIdle()

        assertEquals(1, repo.clearCalls.size)
        assertEquals(2, vm.uiState.value.entries.size)
        assertTrue(vm.uiState.value.error?.contains("本地库不可用") == true)
    }
}
