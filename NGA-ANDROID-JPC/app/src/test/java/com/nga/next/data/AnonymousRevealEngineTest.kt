package com.nga.next.data

import com.nga.next.viewmodel.MainDispatcherRule
import com.nga.next.viewmodel.AnonymousRevealViewModel
import com.nga.next.viewmodel.RevealCandidateInput
import com.nga.next.database.RevealPhase
import com.nga.next.database.RevealStatus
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
 * A20 匿名识破引擎 / VM 单测（夹具重放，不初始化 Android / MMKV / Room）。
 *
 * 覆盖：判定三条件与 90% 边界、rows=0 / 无记录、单页 rows 取值、多页末页公式、
 * 100% 命中即停、达标者收集、节流 / 退避常量与重试耗尽、中止、失败保留续跑、
 * 续跑状态流转、跑前提醒 / 非法 uid。
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class AnonymousRevealEngineTest {

    @get:Rule
    val main = MainDispatcherRule()

    // ------------------------------------------------------------ 夹具

    private fun page(
        rows: Int,
        rowsPage: Int = 20,
        totalPages: Int = 1,
        lous: List<Int>,
        users: Map<Long, String> = emptyMap(),
        source: String = "json",
    ): PageView = PageView(
        rows = rows,
        rowsPage = rowsPage,
        totalPages = totalPages,
        lous = lous,
        pids = emptyList(),
        users = users,
        source = source,
    )

    private fun snap(
        rows: Int,
        lous: List<Int>,
        totalPages: Int = 1,
        pages: Int = 1,
        rowsRecovered: Boolean = false,
        users: Map<Long, String> = emptyMap(),
    ) = RevealViewSnapshot(
        rows = rows,
        rowsPage = 20,
        totalPages = totalPages,
        lous = lous,
        pids = emptyList(),
        pages = pages,
        rowsRecovered = rowsRecovered,
        users = users,
    )

    /** 可编排取页适配器：作者视图按 uid 给页，匿名视图按页号给页；可抛限流异常。 */
    private inner class FakeFetcher(
        val authorByUid: Map<Long, List<PageView>> = emptyMap(),
        val anonPages: List<PageView> = emptyList(),
        val authorError: Throwable? = null,
        val anonError: Throwable? = null,
    ) : AnonymousRevealFetcher {

        override suspend fun fetchAuthor(tid: Long, uid: Long, page: Int): PageView {
            authorError?.let { throw it }
            val pages = authorByUid[uid] ?: emptyList()
            return pages.getOrElse(page - 1) { page(rows = 0, lous = emptyList()) }
        }

        override suspend fun fetchAnonymous(tid: Long, pid: Long, page: Int): PageView {
            anonError?.let { throw it }
            return anonPages.getOrElse(page - 1) { page(rows = 0, lous = emptyList()) }
        }
    }

    private fun engine(
        fetcher: AnonymousRevealFetcher,
        waits: MutableList<Long> = mutableListOf(),
    ) = AnonymousRevealEngine(
        fetcher = fetcher,
        sleeper = { waits.add(it) },
        // 真实量级的当前时间：避免 lastRequestAt 初值 0 在 0 时钟下误触发首次页间隔等待
        now = { 1_700_000_000_000L },
    )

    // ------------------------------------------------------------ 判定口径

    @Test
    fun `三条件同时满足判定命中`() {
        val author = snap(rows = 10, lous = (1..10).toList())
        val anon = snap(rows = 10, lous = (11..20).toList())

        val verdict = judgeReveal(author, anon)

        assertTrue(verdict.matched)
        assertEquals(0, verdict.intersection.size)
        assertEquals(20, verdict.unionCount)
    }

    @Test
    fun `rows 不一致不命中`() {
        val author = snap(rows = 10, lous = (1..10).toList())
        val anon = snap(rows = 9, lous = (11..19).toList())

        val verdict = judgeReveal(author, anon)

        assertFalse(verdict.matched)
        assertTrue(verdict.reason.contains("__ROWS 不一致"))
    }

    @Test
    fun `楼层有交集不命中`() {
        val author = snap(rows = 10, lous = listOf(1, 2, 3, 4, 5))
        val anon = snap(rows = 10, lous = listOf(5, 6, 7, 8, 9))

        val verdict = judgeReveal(author, anon)

        assertFalse(verdict.matched)
        assertEquals(listOf(5), verdict.intersection)
        assertTrue(verdict.reason.contains("交集"))
    }

    @Test
    fun `覆盖率恰好 90% 命中`() {
        // rows=10：作者 5 层 + 匿名 4 层，交集为空，并集 9 → 0.9 达标。
        val author = snap(rows = 10, lous = (1..5).toList())
        val anon = snap(rows = 10, lous = (11..14).toList())

        val verdict = judgeReveal(author, anon)

        assertTrue(verdict.matched)
        assertEquals(0.9, verdict.coverage, 1e-9)
    }

    @Test
    fun `覆盖率 89% 不命中`() {
        // rows=9：作者 5 层 + 匿名 3 层，并集 8 → 8/9 ≈ 0.889 < 0.9。
        val author = snap(rows = 9, lous = (1..5).toList())
        val anon = snap(rows = 9, lous = (11..13).toList())

        val verdict = judgeReveal(author, anon)

        assertFalse(verdict.matched)
        assertTrue(verdict.reason.contains("并集覆盖不足"))
    }

    @Test
    fun `rows 为 0 不命中`() {
        val author = snap(rows = 0, lous = emptyList())
        val anon = snap(rows = 0, lous = emptyList())

        val verdict = judgeReveal(author, anon)

        assertFalse(verdict.matched)
        assertEquals(0.0, verdict.coverage, 1e-9)
    }

    // ------------------------------------------------------------ rows 取值 / 还原

    @Test
    fun `单页主题直接用 detail rows`() = runTest(main.dispatcher) {
        val fetcher = FakeFetcher(
            anonPages = listOf(page(rows = 10, totalPages = 1, lous = (1..10).toList())),
            authorByUid = mapOf(101L to listOf(page(rows = 10, lous = (1..10).toList()))),
        )

        val verdict = engine(fetcher).revealSingle(tid = 100L, uid = 101L, anonymPid = 900L)

        assertEquals(10, verdict.author.rows)
        assertEquals(10, verdict.anonymous.rows)
        assertFalse(verdict.author.rowsRecovered)
    }

    @Test
    fun `多页视图用末页公式还原 rows`() = runTest(main.dispatcher) {
        // 截断页 raw rows=0；rowsPage=20、totalPages=3、末页 5 行 → 还原 (3-1)*20+5=45。
        val anonPages = listOf(
            page(rows = 0, rowsPage = 20, totalPages = 3, lous = (1..20).toList(), source = "html"),
            page(rows = 0, rowsPage = 20, totalPages = 3, lous = (21..40).toList(), source = "html"),
            page(rows = 0, rowsPage = 20, totalPages = 3, lous = (41..45).toList(), source = "html"),
        )
        val fetcher = FakeFetcher(
            anonPages = anonPages,
            authorByUid = mapOf(101L to anonPages),
        )

        val verdict = engine(fetcher).revealSingle(tid = 100L, uid = 101L, anonymPid = 900L)

        assertEquals(45, verdict.anonymous.rows)
        assertTrue(verdict.anonymous.rowsRecovered)
        assertEquals(3, verdict.anonymous.pages)
    }

    // ------------------------------------------------------------ 全主题扫描

    @Test
    fun `100 命中即停只保留最强候选`() = runTest(main.dispatcher) {
        val users = mapOf(101L to "AAA甲", 102L to "BBB乙")
        // 甲：并集 9/10 = 0.9 弱命中；乙：并集 10/10 = 1.0 完美命中。
        val fetcher = FakeFetcher(
            authorByUid = mapOf(
                101L to listOf(page(rows = 10, lous = (1..4).toList())),
                102L to listOf(page(rows = 10, lous = (1..5).toList())),
            ),
            anonPages = listOf(page(rows = 10, lous = (11..15).toList(), users = users)),
        )

        val result = engine(fetcher).revealScan(tid = 100L, anonymPid = 900L, maxUsers = 30)

        assertTrue(result.stoppedOnPerfect)
        assertEquals(1, result.matched.size)
        assertEquals(102L, result.matched.first().uid)
        assertEquals(2, result.scanned)
        assertEquals(2, result.candidates)
    }

    @Test
    fun `无 100 命中返回全部达标者`() = runTest(main.dispatcher) {
        val users = mapOf(101L to "甲", 102L to "乙")
        // 两侧各 5 / 4 层，交集为空，并集 9/10 = 0.9 达标但非完美。
        val fetcher = FakeFetcher(
            authorByUid = mapOf(
                101L to listOf(page(rows = 10, lous = (1..5).toList())),
                102L to listOf(page(rows = 10, lous = (1..5).toList())),
            ),
            anonPages = listOf(page(rows = 10, lous = (11..14).toList(), users = users)),
        )

        val result = engine(fetcher).revealScan(tid = 100L, anonymPid = 900L, maxUsers = 30)

        assertFalse(result.stoppedOnPerfect)
        assertEquals(2, result.matched.size)
        assertEquals(2, result.scanned)
    }

    // ------------------------------------------------------------ 节流 / 退避 / 中止

    @Test
    fun `节流与退避常量照抄 web-vite`() {
        assertEquals(2_000L, AnonymousRevealConfig.REQUEST_INTERVAL_MS)
        assertEquals(listOf(15_000L, 30_000L, 60_000L), AnonymousRevealConfig.COOLDOWN_STEPS)
        assertEquals(6, AnonymousRevealConfig.MAX_RATE_RETRY)
        assertEquals(1_000, AnonymousRevealConfig.MAX_PAGES)
        assertEquals(0.9999, AnonymousRevealConfig.PERFECT_COVERAGE, 1e-12)
        assertEquals(0.9, AnonymousRevealConfig.COVERAGE_THRESHOLD, 1e-12)
    }

    @Test
    fun `限流重试耗尽抛 RateLimitException 且退避阶梯到位`() = runTest(main.dispatcher) {
        val fetcher = FakeFetcher(authorError = RevealRateLimitException())
        val waits = mutableListOf<Long>()

        runCatching { engine(fetcher, waits).revealSingle(tid = 100L, uid = 101L, anonymPid = 900L) }
            .onFailure { assertTrue(it is RevealRateLimitException) }

        assertEquals(AnonymousRevealConfig.MAX_RATE_RETRY, waits.size)
        assertEquals(15_000L, waits[0])
        assertEquals(30_000L, waits[1])
        assertEquals(60_000L, waits[2])
        assertEquals(60_000L, waits[5])
    }

    @Test
    fun `中止在检查点抛 AbortedException`() = runTest(main.dispatcher) {
        val fetcher = FakeFetcher()
        val revealEngine = engine(fetcher)
        revealEngine.abort()

        runCatching { revealEngine.revealSingle(tid = 100L, uid = 101L, anonymPid = 900L) }
            .onFailure { assertTrue(it is RevealAbortedException) }
    }

    @Test
    fun `非法 tid uid pid 抛 IllegalArgumentException`() = runTest(main.dispatcher) {
        val fetcher = FakeFetcher()

        runCatching { engine(fetcher).revealSingle(tid = 0L, uid = 101L, anonymPid = 900L) }
            .onFailure { assertTrue(it is IllegalArgumentException); assertEquals("无效的主题 ID", it.message) }

        runCatching { engine(fetcher).revealSingle(tid = 100L, uid = 0L, anonymPid = 900L) }
            .onFailure { assertTrue(it is IllegalArgumentException); assertEquals("请选择有效的实名用户 UID", it.message) }

        runCatching { engine(fetcher).revealSingle(tid = 100L, uid = 101L, anonymPid = 0L) }
            .onFailure { assertTrue(it is IllegalArgumentException); assertEquals("缺少匿名楼层 pid", it.message) }
    }

    // ------------------------------------------------------------ VM 持久化 / 续跑

    private class FakeRepo : AnonymousRevealRepository {
        val records = mutableMapOf<Long, RevealRecord>()
        private var nextId = 1L

        override fun observeHistory(): Flow<List<RevealRecord>> =
            flowOf(records.values.sortedByDescending { it.createdAt })

        override suspend fun listHistory(): List<RevealRecord> =
            records.values.sortedByDescending { it.createdAt }

        override suspend fun listByTid(tid: Long): List<RevealRecord> =
            records.values.filter { it.tid == tid }.sortedByDescending { it.createdAt }

        override suspend fun findByUniqueKey(tid: Long, anonKey: String, targetUid: Long): RevealRecord? =
            records.values.firstOrNull { it.tid == tid && it.anonKey == anonKey && it.targetUid == targetUid }

        override suspend fun findById(id: Long): RevealRecord? = records[id]

        override suspend fun listUnfinished(): List<RevealRecord> =
            records.values.filter { it.status != RevealStatus.DONE }.sortedByDescending { it.updatedAt }

        override suspend fun save(record: RevealRecord): Long {
            val id = if (record.id > 0L) record.id else nextId++
            records[id] = record.copy(id = id)
            return id
        }

        override suspend fun delete(id: Long) {
            records.remove(id)
        }

        override suspend fun clearAll() {
            records.clear()
        }
    }

    private fun buildVm(
        repo: FakeRepo,
        fetcher: AnonymousRevealFetcher,
        defaultUid: Long = 101L,
    ) = AnonymousRevealViewModel(
        tid = 100L,
        anonymPid = 900L,
        anonymName = "匿名甲",
        anonymLou = 3,
        defaultUid = defaultUid,
        candidates = listOf(RevealCandidateInput(101L, "甲")),
        repository = repo,
        fetcher = fetcher,
        sleeper = {},
        now = { 1_700_000_000_000L },
    )

    @Test
    fun `startSingle 成功落库 DONE 并展示结论`() = runTest(main.dispatcher) {
        val repo = FakeRepo()
        val fetcher = FakeFetcher(
            authorByUid = mapOf(101L to listOf(page(rows = 10, lous = (1..5).toList()))),
            anonPages = listOf(page(rows = 10, lous = (11..15).toList())),
        )
        val vm = buildVm(repo, fetcher)
        vm.startSingle(101L, "甲")
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state.verdict?.matched == true)
        assertEquals(1, repo.records.size)
        val record = repo.records.values.first()
        assertEquals(RevealStatus.DONE, record.status)
        assertEquals(RevealPhase.COMPARE, record.phase)
        assertEquals(10, record.authorRows)
    }

    @Test
    fun `失败保留 FAILED 与光标可续跑`() = runTest(main.dispatcher) {
        val repo = FakeRepo()
        val fetcher = FakeFetcher(authorError = IllegalStateException("读取超时"))
        val vm = buildVm(repo, fetcher)
        vm.startSingle(101L, "甲")
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state.error?.contains("读取超时") == true)
        assertEquals(1, repo.records.size)
        val record = repo.records.values.first()
        assertEquals(RevealStatus.FAILED, record.status)
        assertTrue(state.hasResumable)

        // 续跑：换成功 fetcher 后 resume 把记录转 DONE。
        val okFetcher = FakeFetcher(
            authorByUid = mapOf(101L to listOf(page(rows = 10, lous = (1..5).toList()))),
            anonPages = listOf(page(rows = 10, lous = (11..15).toList())),
        )
        val vm2 = buildVm(repo, okFetcher)
        vm2.resume(record.id)
        advanceUntilIdle()

        val resumed = repo.records[record.id]
        assertEquals(RevealStatus.DONE, resumed?.status)
    }

    @Test
    fun `非法 uid 不落库并提示`() = runTest(main.dispatcher) {
        val repo = FakeRepo()
        val fetcher = FakeFetcher()
        val vm = buildVm(repo, fetcher)

        vm.startSingle(0L, null)
        advanceUntilIdle()

        assertTrue(vm.uiState.value.message?.contains("UID") == true)
        assertTrue(repo.records.isEmpty())
    }

    @Test
    fun `跑前提醒包含长任务 可中止 可续跑`() {
        val repo = FakeRepo()
        val fetcher = FakeFetcher()
        val vm = buildVm(repo, fetcher)

        val reminder = vm.revealReminder()
        assertTrue(reminder.contains("长任务"))
        assertTrue(reminder.contains("中止"))
        assertTrue(reminder.contains("续跑"))
    }

    @Test
    fun `删除记录后列表移除`() = runTest(main.dispatcher) {
        val repo = FakeRepo()
        val fetcher = FakeFetcher(
            authorByUid = mapOf(101L to listOf(page(rows = 10, lous = (1..5).toList()))),
            anonPages = listOf(page(rows = 10, lous = (11..15).toList())),
        )
        val vm = buildVm(repo, fetcher)
        vm.startSingle(101L, "甲")
        advanceUntilIdle()
        val id = repo.records.keys.first()

        vm.deleteRecord(id)
        advanceUntilIdle()

        assertTrue(repo.records.isEmpty())
        assertNull(vm.uiState.value.history.firstOrNull())
    }
}
