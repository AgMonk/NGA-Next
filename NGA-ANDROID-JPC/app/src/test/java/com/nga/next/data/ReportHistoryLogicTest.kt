package com.nga.next.data

import com.nga.next.viewmodel.MainDispatcherRule
import com.nga.next.viewmodel.ReportHistoryViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * 举报记录（A10 / B1.7）纯逻辑回归：
 * - [reportHistoryRecordOf] 主楼 / 楼层 pid 归一、uid 可空、时间戳与理由透传；
 * - [matchesReportHistory] 关键字大小写不敏感、忽略首尾空白、四字段任一命中；
 * - [sortedByTimestampDesc] 按时间倒序；
 * - VM 用内存 Fake 仓库覆盖记录 / 删除 / 清空 / 搜索，不触 Room / MMKV / Android。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ReportHistoryLogicTest {

    @get:Rule
    val main = MainDispatcherRule()

    private fun record(
        id: Long,
        timestamp: Long,
        username: String = "张三",
        userId: Long? = 123L,
        topicId: Long = 100L,
        replyId: Long? = null,
        title: String = "测试主题",
        content: String = "测试正文",
        reason: String = "违规",
    ) = ReportHistoryRecord(
        id = id,
        timestamp = timestamp,
        username = username,
        userId = userId,
        topicId = topicId,
        replyId = replyId,
        title = title,
        content = content,
        reason = reason,
    )

    // ---------------------------------------------------------------- 纯函数归一

    @Test
    fun `主楼 pid=0 记录 replyId 为 null`() {
        val entry = reportHistoryRecordOf(
            tid = 100L,
            pid = 0L,
            title = "主题",
            content = "正文",
            username = "张三",
            userId = 123L,
            reason = "违规",
            now = 1_700_000_000_000L,
        )

        assertNull(entry.replyId)
        assertEquals(100L, entry.topicId)
    }

    @Test
    fun `楼层 pid 大于 0 记录 replyId 等于 pid`() {
        val entry = reportHistoryRecordOf(
            tid = 100L,
            pid = 555L,
            title = "主题",
            content = "正文",
            username = "张三",
            userId = 123L,
            reason = "违规",
            now = 1_700_000_000_000L,
        )

        assertEquals(555L, entry.replyId)
    }

    @Test
    fun `匿名或无 uid 时 userId 为 null`() {
        assertNull(reportHistoryRecordOf(
            tid = 100L, pid = 0L, title = null, content = null,
            username = null, userId = null, reason = "", now = 1L,
        ).userId)
        assertNull(reportHistoryRecordOf(
            tid = 100L, pid = 0L, title = null, content = null,
            username = null, userId = 0L, reason = "", now = 1L,
        ).userId)
        assertNull(reportHistoryRecordOf(
            tid = 100L, pid = 0L, title = null, content = null,
            username = null, userId = -1L, reason = "", now = 1L,
        ).userId)
        assertEquals(123L, reportHistoryRecordOf(
            tid = 100L, pid = 0L, title = null, content = null,
            username = null, userId = 123L, reason = "", now = 1L,
        ).userId)
    }

    @Test
    fun `时间戳与理由原样透传并去空白`() {
        val now = 1_700_000_000_123L
        val entry = reportHistoryRecordOf(
            tid = 100L,
            pid = 0L,
            title = "  标题  ",
            content = "  正文  ",
            username = "  张三  ",
            userId = 123L,
            reason = "  不友善的发言  ",
            now = now,
        )

        assertEquals(now, entry.timestamp)
        assertEquals("不友善的发言", entry.reason)
        assertEquals("标题", entry.title)
        assertEquals("正文", entry.content)
        assertEquals("张三", entry.username)
    }

    @Test
    fun `用户名空白回退未知用户`() {
        val entry = reportHistoryRecordOf(
            tid = 100L, pid = 0L, title = null, content = null,
            username = "   ", userId = null, reason = "", now = 1L,
        )

        assertEquals("未知用户", entry.username)
    }

    // ---------------------------------------------------------------- 关键字过滤

    @Test
    fun `关键字过滤大小写不敏感并忽略首尾空白`() {
        val entry = record(
            id = 1,
            timestamp = 1L,
            username = "Alice",
            title = "标题A",
            content = "正文B",
            reason = "广告",
        )

        assertTrue(matchesReportHistory(entry, " alice "))
        assertTrue(matchesReportHistory(entry, "标题a"))
        assertTrue(matchesReportHistory(entry, "正文b"))
        assertTrue(matchesReportHistory(entry, "广告"))
        assertFalse(matchesReportHistory(entry, "不存在的词"))
        // 空关键字返回全部
        assertTrue(matchesReportHistory(entry, ""))
        assertTrue(matchesReportHistory(entry, "   "))
    }

    @Test
    fun `列表按时间戳倒序最新在前`() {
        val sorted = listOf(
            record(id = 1, timestamp = 100L),
            record(id = 2, timestamp = 300L),
            record(id = 3, timestamp = 200L),
        ).sortedByTimestampDesc()

        assertEquals(listOf(300L, 200L, 100L), sorted.map { it.timestamp })
    }

    // ---------------------------------------------------------------- VM + Fake 仓库

    private class FakeReportHistoryRepo(
        seed: List<ReportHistoryRecord> = emptyList(),
    ) : ReportHistoryRepository {

        private val flow = MutableStateFlow(seed)

        override fun observeAll(): Flow<List<ReportHistoryRecord>> = flow

        override suspend fun list(): List<ReportHistoryRecord> = flow.value

        override suspend fun record(entry: ReportHistoryRecord) {
            flow.value = flow.value + entry.copy(id = flow.value.size + 1L)
        }

        override suspend fun delete(id: Long) {
            flow.value = flow.value.filterNot { it.id == id }
        }

        override suspend fun clear() {
            flow.value = emptyList()
        }

        override suspend fun search(keyword: String): List<ReportHistoryRecord> =
            flow.value.filter { matchesReportHistory(it, keyword) }
    }

    @Test
    fun `VM record 落库后列表可见并保留目标字段`() = runTest(main.dispatcher) {
        val repo = FakeReportHistoryRepo()
        val vm = ReportHistoryViewModel(repo)
        advanceUntilIdle()

        val entry = reportHistoryRecordOf(
            tid = 100L,
            pid = 555L,
            title = "主题",
            content = "正文",
            username = "张三",
            userId = 123L,
            reason = "违规",
            now = 1_700_000_000_000L,
        )
        vm.record(entry)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertFalse(state.empty)
        assertEquals(1, state.entries.size)
        val saved = state.entries.single()
        assertEquals("张三", saved.username)
        assertEquals(123L, saved.userId)
        assertEquals(555L, saved.replyId)
        assertEquals("违规", saved.reason)
    }

    @Test
    fun `VM remove 删除单条并刷新列表`() = runTest(main.dispatcher) {
        val repo = FakeReportHistoryRepo(
            seed = listOf(record(id = 1, timestamp = 1L), record(id = 2, timestamp = 2L)),
        )
        val vm = ReportHistoryViewModel(repo)
        advanceUntilIdle()

        vm.remove(1L)
        advanceUntilIdle()

        assertEquals(listOf(2L), vm.uiState.value.entries.map { it.id })
    }

    @Test
    fun `VM clearAll 清空全部记录`() = runTest(main.dispatcher) {
        val repo = FakeReportHistoryRepo(
            seed = listOf(record(id = 1, timestamp = 1L), record(id = 2, timestamp = 2L)),
        )
        val vm = ReportHistoryViewModel(repo)
        advanceUntilIdle()

        vm.clearAll()
        advanceUntilIdle()

        assertTrue(vm.uiState.value.entries.isEmpty())
        assertTrue(vm.uiState.value.empty)
    }

    @Test
    fun `VM setQuery 按用户名标题正文理由过滤`() = runTest(main.dispatcher) {
        val repo = FakeReportHistoryRepo(
            seed = listOf(
                record(id = 1, timestamp = 1L, username = "Alice", title = "原神", content = "抽卡", reason = "广告"),
                record(id = 2, timestamp = 2L, username = "Bob", title = "崩坏", content = "深渊", reason = "不友善"),
            ),
        )
        val vm = ReportHistoryViewModel(repo)
        advanceUntilIdle()

        vm.setQuery("alice")
        assertEquals(listOf(1L), vm.uiState.value.filteredEntries.map { it.id })

        vm.setQuery("崩坏")
        assertEquals(listOf(2L), vm.uiState.value.filteredEntries.map { it.id })

        vm.setQuery("深渊")
        assertEquals(listOf(2L), vm.uiState.value.filteredEntries.map { it.id })

        vm.setQuery("不友善")
        assertEquals(listOf(2L), vm.uiState.value.filteredEntries.map { it.id })

        vm.setQuery("")
        assertEquals(listOf(1L, 2L), vm.uiState.value.filteredEntries.map { it.id })
    }
}
