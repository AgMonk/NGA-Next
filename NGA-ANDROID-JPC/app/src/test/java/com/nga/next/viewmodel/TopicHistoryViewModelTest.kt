package com.nga.next.viewmodel

import com.nga.next.data.TopicHistoryEntry
import com.nga.next.data.TopicHistoryRepository
import kotlinx.coroutines.CompletableDeferred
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
 * 主题浏览历史 VM（B1.5 / A11）：假仓库覆盖刷新成功 / 失败文案 / 空态 / 单条删除 / 清空。
 * 不引 Robolectric、不建 inMemory Room。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TopicHistoryViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private fun entry(
        tid: Long,
        page: Int = 1,
        floor: Int = 0,
        title: String = "主题$tid",
        authorName: String = "",
    ) = TopicHistoryEntry(
        tid = tid,
        fid = 7,
        title = title,
        forumName = "网事杂谈",
        lastPage = page,
        lastFloor = floor,
        replyCount = 3,
        lastReadAt = System.currentTimeMillis(),
        authorName = authorName,
    )

    private class FakeHistoryRepo(
        var entries: List<TopicHistoryEntry> = emptyList(),
        var listError: Throwable? = null,
    ) : TopicHistoryRepository {

        val listCalls = mutableListOf<Unit>()
        val removeCalls = mutableListOf<Long>()
        val clearCalls = mutableListOf<Int>()

        /** 非空时 `list()` 挂起，用于观察「请求还没回来」时的中间状态。 */
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun record(
            tid: Long,
            fid: Long,
            title: String,
            forumName: String?,
            page: Int,
            floor: Int,
            replyCount: Int,
            authorUid: Long,
            authorName: String,
            lastPoster: String,
            postDate: Long,
        ) = Unit

        override suspend fun resume(tid: Long): TopicHistoryEntry? =
            entries.firstOrNull { it.tid == tid }

        override suspend fun list(): List<TopicHistoryEntry> {
            listCalls.add(Unit)
            gate?.await()
            listError?.let { throw it }
            return entries
        }

        override suspend fun remove(tid: Long) {
            removeCalls += tid
        }

        override suspend fun clear() {
            clearCalls += 1
        }
    }

    @Test
    fun `refresh 成功加载列表并清空错误`() = runTest(main.dispatcher) {
        val repo = FakeHistoryRepo(entries = listOf(entry(11), entry(22)))
        val vm = TopicHistoryViewModel(repo)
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
        val repo = FakeHistoryRepo(listError = IllegalStateException("本地库不可用"))
        val vm = TopicHistoryViewModel(repo)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertFalse(state.loading)
        assertTrue(state.empty)
        assertTrue(state.error?.contains("本地库不可用") == true)
    }

    @Test
    fun `空列表标记空态且无错误`() = runTest(main.dispatcher) {
        val repo = FakeHistoryRepo(entries = emptyList())
        val vm = TopicHistoryViewModel(repo)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state.empty)
        assertNull(state.error)
    }

    @Test
    fun `remove 删除单条并刷新列表`() = runTest(main.dispatcher) {
        val repo = FakeHistoryRepo(entries = listOf(entry(11), entry(22)))
        val vm = TopicHistoryViewModel(repo)
        advanceUntilIdle()

        vm.remove(11)
        advanceUntilIdle()

        assertEquals(listOf(11L), repo.removeCalls)
        // init 一次 + 删除成功后刷新一次
        assertEquals(2, repo.listCalls.size)
    }

    @Test
    fun `clearAll 清空本地列表`() = runTest(main.dispatcher) {
        val repo = FakeHistoryRepo(entries = listOf(entry(11), entry(22)))
        val vm = TopicHistoryViewModel(repo)
        advanceUntilIdle()

        vm.clearAll()
        advanceUntilIdle()

        assertEquals(listOf(1), repo.clearCalls)
        assertTrue(vm.uiState.value.entries.isEmpty())
    }

    @Test
    fun `已经列表后再 refresh 静默刷新不置 loading`() = runTest(main.dispatcher) {
        val repo = FakeHistoryRepo(entries = listOf(entry(11), entry(22)))
        val vm = TopicHistoryViewModel(repo)
        advanceUntilIdle()

        // 请求挂住：观察「刷新的中间态」是否把列表切成加载中
        val gate = CompletableDeferred<Unit>()
        repo.gate = gate
        repo.entries = listOf(entry(22), entry(11))
        vm.refresh()

        val pending = vm.uiState.value
        assertFalse("已有列表时 refresh 不应置 loading（会顶掉列表与滚动位置）", pending.loading)
        assertEquals(listOf(11L, 22L), pending.entries.map { it.tid })

        gate.complete(Unit)
        advanceUntilIdle()
        // 静默刷新仍然把最新顺序落地
        assertEquals(listOf(22L, 11L), vm.uiState.value.entries.map { it.tid })
        assertEquals(2, repo.listCalls.size)
    }

    @Test
    fun `首次刷新（列表为空）仍置 loading`() = runTest(main.dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val repo = FakeHistoryRepo(entries = listOf(entry(11)))
        repo.gate = gate
        val vm = TopicHistoryViewModel(repo)

        // init 里同步置位，首屏该看到加载态
        assertTrue(vm.uiState.value.loading)

        gate.complete(Unit)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.loading)
        assertEquals(listOf(11L), vm.uiState.value.entries.map { it.tid })
    }

    @Test
    fun `静默刷新失败保留现有列表且不弹错误页`() = runTest(main.dispatcher) {
        val repo = FakeHistoryRepo(entries = listOf(entry(11), entry(22)))
        val vm = TopicHistoryViewModel(repo)
        advanceUntilIdle()

        repo.listError = IllegalStateException("本地库不可用")
        vm.refresh()
        advanceUntilIdle()

        val state = vm.uiState.value
        assertFalse(state.loading)
        assertNull("已有列表的静默刷新失败不应把整页换成错误文案", state.error)
        assertEquals(listOf(11L, 22L), state.entries.map { it.tid })
    }

    // ---------------------------------------------------------------- 关键字搜索

    @Test
    fun `setKeyword 按标题过滤且不动原始列表`() = runTest(main.dispatcher) {
        val repo = FakeHistoryRepo(
            entries = listOf(
                entry(11, title = "原神 7.3 前瞻"),
                entry(22, title = "Steam Deck 体验"),
            ),
        )
        val vm = TopicHistoryViewModel(repo)
        advanceUntilIdle()

        vm.setKeyword("原神")

        val state = vm.uiState.value
        assertEquals("原神", state.keyword)
        assertEquals(listOf(11L), state.visibleEntries.map { it.tid })
        assertEquals("原始列表不被过滤结果覆盖", listOf(11L, 22L), state.entries.map { it.tid })
        assertFalse(state.empty)
        assertFalse(state.noMatch)
    }

    @Test
    fun `setKeyword 也匹配作者用户名`() = runTest(main.dispatcher) {
        val repo = FakeHistoryRepo(
            entries = listOf(
                entry(11, title = "无关标题", authorName = "张三丰"),
                entry(22, title = "另一条", authorName = "李四"),
            ),
        )
        val vm = TopicHistoryViewModel(repo)
        advanceUntilIdle()

        vm.setKeyword("三丰")

        assertEquals(listOf(11L), vm.uiState.value.visibleEntries.map { it.tid })
    }

    @Test
    fun `关键字无命中标记 noMatch 而不是 empty`() = runTest(main.dispatcher) {
        val repo = FakeHistoryRepo(entries = listOf(entry(11, title = "甲"), entry(22, title = "乙")))
        val vm = TopicHistoryViewModel(repo)
        advanceUntilIdle()

        vm.setKeyword("丙")

        val state = vm.uiState.value
        assertTrue(state.visibleEntries.isEmpty())
        assertTrue("有记录只是没命中，要跟「一条都没有」分开", state.noMatch)
        assertFalse(state.empty)
    }

    @Test
    fun `清空关键字恢复全量列表`() = runTest(main.dispatcher) {
        val repo = FakeHistoryRepo(entries = listOf(entry(11, title = "甲"), entry(22, title = "乙")))
        val vm = TopicHistoryViewModel(repo)
        advanceUntilIdle()

        vm.setKeyword("甲")
        vm.setKeyword("")

        val state = vm.uiState.value
        assertEquals(2, state.visibleEntries.size)
        assertFalse(state.noMatch)
    }

    @Test
    fun `刷新时保留关键字`() = runTest(main.dispatcher) {
        val repo = FakeHistoryRepo(entries = listOf(entry(11, title = "甲"), entry(22, title = "乙")))
        val vm = TopicHistoryViewModel(repo)
        advanceUntilIdle()

        vm.setKeyword("甲")
        vm.refresh()
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals("返回本页时搜索态要留着", "甲", state.keyword)
        assertEquals(listOf(11L), state.visibleEntries.map { it.tid })
        assertEquals(listOf(11L, 22L), state.entries.map { it.tid })
    }

    @Test
    fun `clearAll 清空后重置关键字回到真正的空态`() = runTest(main.dispatcher) {
        val repo = FakeHistoryRepo(entries = listOf(entry(11, title = "甲")))
        val vm = TopicHistoryViewModel(repo)
        advanceUntilIdle()

        vm.setKeyword("甲")
        vm.clearAll()
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals("", state.keyword)
        assertTrue(state.empty)
        assertFalse(state.noMatch)
    }
}
