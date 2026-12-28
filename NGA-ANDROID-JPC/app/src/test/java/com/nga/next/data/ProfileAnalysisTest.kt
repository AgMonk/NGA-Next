package com.nga.next.data

import com.nga.next.database.ProfileReportPhase
import com.nga.next.database.ProfileReportStatus
import com.nga.next.viewmodel.MainDispatcherRule
import com.nga.next.viewmodel.ProfileAnalysisViewModel
import com.nga.webapi.core.NgaApiException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * 画像分析编排 / 仓库 / VM 状态机单测（A21 / E5）。
 *
 * 不依赖 Android / Room / MMKV：仓库用内存假实现，抓取用脚本假数据源，
 * 等待与时钟接缝全部注入空实现，避免 `delay` 与真实时间漂移。
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ProfileAnalysisTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val rangeStart = 1_700_000_000L
    private val rangeEnd = 1_700_100_000L

    private fun rec(kind: ActivityKind, tid: Long, fid: Long, subject: String, time: Long) =
        ActivityRecord(kind = kind, tid = tid, fid = fid, subject = subject, time = time)

    // ------------------------------------------------------------ 假实现

    private class FakeProfileAnalysisRepository : ProfileAnalysisRepository {
        val records = mutableListOf<ProfileReportRecord>()
        private val flow = MutableStateFlow<List<ProfileReportRecord>>(emptyList())

        override fun observeAll(): Flow<List<ProfileReportRecord>> = flow
        override suspend fun listAll(): List<ProfileReportRecord> = sorted()
        override suspend fun findById(id: Long): ProfileReportRecord? = records.firstOrNull { it.id == id }
        override suspend fun listByUid(uid: Long): List<ProfileReportRecord> =
            records.filter { it.uid == uid }.sortedByDescending { it.updatedAt }

        override suspend fun latestIncomplete(): ProfileReportRecord? =
            records.filter { it.incomplete }.maxByOrNull { it.createdAt }

        override suspend fun upsert(record: ProfileReportRecord): Long {
            val id = if (record.id == 0L) (records.maxOfOrNull { it.id } ?: 0L) + 1 else record.id
            val copy = record.copy(id = id)
            val idx = records.indexOfFirst { it.id == id }
            if (idx >= 0) records[idx] = copy else records += copy
            // 淘汰：非收藏只留最新 20 份，收藏不动
            val nonFavorite = records.filter { !it.favorite }.sortedByDescending { it.createdAt }
            val drop = nonFavorite.drop(MAX_NON_FAVORITE).map { it.id }
            records.removeAll { it.id in drop }
            flow.value = sorted()
            return id
        }

        override suspend fun delete(id: Long) {
            records.removeAll { it.id == id }
            flow.value = sorted()
        }

        override suspend fun setFavorite(id: Long, favorite: Boolean) {
            val idx = records.indexOfFirst { it.id == id }
            if (idx >= 0) records[idx] = records[idx].copy(favorite = favorite)
            flow.value = sorted()
        }

        override suspend fun clearAll() {
            records.clear()
            flow.value = emptyList()
        }

        override fun encodeRecords(records: List<ActivityRecord>): String = "[]"
        override fun decodeRecords(raw: String?): List<ActivityRecord> = emptyList()
        override fun encodeStats(records: List<ActivityRecord>, truncated: Boolean): String = ""

        private fun sorted() = records.sortedByDescending { it.updatedAt }

        companion object {
            const val MAX_NON_FAVORITE = 20
        }
    }

    private class FakeFetcher(
        val topics: List<AuthorPage> = emptyList(),
        val replies: List<AuthorPage> = emptyList(),
        var topicError: Throwable? = null,
        var replyError: Throwable? = null,
    ) : ProfileActivityFetcher {
        val topicCalls = mutableListOf<Int>()
        val replyCalls = mutableListOf<Int>()

        override suspend fun fetchTopics(uid: Long, page: Int): AuthorPage {
            topicCalls += page
            topicError?.let { throw it }
            return topics.getOrElse(page - 1) { AuthorPage(emptyList()) }
        }

        override suspend fun fetchReplies(uid: Long, page: Int): AuthorPage {
            replyCalls += page
            replyError?.let { throw it }
            return replies.getOrElse(page - 1) { AuthorPage(emptyList()) }
        }
    }

    private fun engine(
        fetcher: FakeFetcher,
        repo: FakeProfileAnalysisRepository,
        config: ProfileAnalysisConfig = ProfileAnalysisConfig(
            intervalMillis = 0L,
            backoffMillis = listOf(1L),
            maxRetry = 3,
            maxPageTopics = 2,
            maxPageReplies = 2,
        ),
        onState: (suspend (ProfileJobState) -> Unit)? = null,
    ) = ProfileAnalysisEngine(
        fetcher = fetcher,
        repo = repo,
        config = config,
        onState = { onState?.invoke(it) },
        sleeper = {},
        clock = { CLOCK_MS },
    )

    companion object {
        private const val CLOCK_MS = 1_700_000_000_000L
    }

    // ------------------------------------------------------------ 去重 / 时间窗

    @Test
    fun `主题按 tid 去重 回复按指纹去重`() {
        val seen = LinkedHashSet<String>()
        val page = AuthorPage(
            items = listOf(
                rec(ActivityKind.TOPIC, 11L, 100L, "主题A", rangeStart + 100),
                rec(ActivityKind.TOPIC, 11L, 100L, "重复主题", rangeStart + 200),
                rec(ActivityKind.REPLY, 22L, 200L, "回复A", rangeStart + 300),
                rec(ActivityKind.REPLY, 22L, 200L, "回复A", rangeStart + 300),
            ),
        )

        val result = collectPage(emptyList(), seen, page, rangeStart, rangeEnd, ActivityKind.TOPIC)
        // 主题重复被去重；回复指纹在同页也被去重
        assertEquals(2, result.records.size)
        assertEquals(2, result.duplicates)
    }

    @Test
    fun `时间窗外记录被丢弃`() {
        val seen = LinkedHashSet<String>()
        val page = AuthorPage(
            items = listOf(
                rec(ActivityKind.TOPIC, 1L, 100L, "窗内", rangeStart + 100),
                rec(ActivityKind.TOPIC, 2L, 100L, "早于起点", rangeStart - 100),
                rec(ActivityKind.TOPIC, 3L, 100L, "晚于终点", rangeEnd + 100),
                rec(ActivityKind.TOPIC, 4L, 100L, "无有效时间", 0L),
            ),
        )

        val result = collectPage(emptyList(), seen, page, rangeStart, rangeEnd, ActivityKind.TOPIC)

        assertEquals(1, result.records.size)
        assertEquals("窗内", result.records[0].subject)
    }

    @Test
    fun `页内最早记录早于起点即提前停止`() = runTest {
        val fetcher = FakeFetcher(
            topics = listOf(
                AuthorPage(
                    items = listOf(
                        rec(ActivityKind.TOPIC, 1L, 100L, "新", rangeStart + 500),
                        rec(ActivityKind.TOPIC, 2L, 100L, "旧", rangeStart - 100),
                    ),
                ),
            ),
        )
        val repo = FakeProfileAnalysisRepository()

        engine(fetcher, repo).start(uid = 99L, uname = "测试", rangeStart = rangeStart, rangeEnd = rangeEnd)

        val record = repo.findById(1L)
        assertNotNull(record)
        // 命中「早于起点」提前停：主题页只跑 1 页即推进回复阶段，回复页为空后收尾 DONE
        assertEquals(1, fetcher.topicCalls.size)
        assertEquals(listOf(1), fetcher.replyCalls)
        assertEquals(ProfileReportPhase.DONE, record!!.phase)
    }

    // ------------------------------------------------------------ 安全阀 / 重试

    @Test
    fun `翻页安全阀触发 truncated 并收尾`() = runTest {
        val fetcher = FakeFetcher(
            topics = listOf(
                AuthorPage(listOf(rec(ActivityKind.TOPIC, 1L, 100L, "T1", rangeStart + 100))),
                AuthorPage(listOf(rec(ActivityKind.TOPIC, 2L, 100L, "T2", rangeStart + 200))),
            ),
            replies = listOf(
                AuthorPage(listOf(rec(ActivityKind.REPLY, 3L, 100L, "R1", rangeStart + 300))),
            ),
        )
        val repo = FakeProfileAnalysisRepository()
        val config = ProfileAnalysisConfig(
            intervalMillis = 0L,
            backoffMillis = listOf(1L),
            maxRetry = 3,
            maxPageTopics = 2,
            maxPageReplies = 1,
        )

        engine(fetcher, repo, config).start(uid = 99L, uname = "测试", rangeStart, rangeEnd)

        val record = repo.findById(1L)
        assertNotNull(record)
        assertTrue(record!!.truncated)
        assertEquals(ProfileReportStatus.DONE, record.status)
        assertEquals(2, record.topicCount)
        assertEquals(1, record.replyCount)
    }

    @Test
    fun `限流退避重试用尽置 paused 可继续`() = runTest {
        val busy = NgaApiException.ApiError(
            httpCode = 200,
            code = 2048,
            detail = "2048:服务器忙",
        )
        val fetcher = FakeFetcher(topicError = busy)
        val repo = FakeProfileAnalysisRepository()
        val config = ProfileAnalysisConfig(
            intervalMillis = 0L,
            backoffMillis = listOf(1L),
            maxRetry = 3,
        )

        engine(fetcher, repo, config).start(uid = 99L, uname = "测试", rangeStart, rangeEnd)

        val record = repo.findById(1L)
        assertNotNull(record)
        assertEquals(ProfileReportStatus.PAUSED, record!!.status)
        // 重试次数 = maxRetry + 1（首次 + 三次重试）
        assertEquals(config.maxRetry + 1, fetcher.topicCalls.size)
        assertTrue(record.errorMessage.orEmpty().contains("限流"))
    }

    @Test
    fun `非限流错误置 error 不重试`() = runTest {
        val notFound = NgaApiException.ApiError(httpCode = 404, code = 404, detail = "404:版面不存在")
        val fetcher = FakeFetcher(topicError = notFound)
        val repo = FakeProfileAnalysisRepository()

        engine(fetcher, repo).start(uid = 99L, uname = "测试", rangeStart, rangeEnd)

        val record = repo.findById(1L)
        assertNotNull(record)
        assertEquals(ProfileReportStatus.ERROR, record!!.status)
        assertEquals(1, fetcher.topicCalls.size)
        assertFalse(record.errorMessage.orEmpty().contains("限流"))
    }

    // ------------------------------------------------------------ 续跑 / 阶段推进

    @Test
    fun `从 paused 报告续跑 游标从当前页继续`() = runTest {
        val repo = FakeProfileAnalysisRepository()
        val seeded = ProfileReportRecord(
            id = 1L,
            uid = 99L,
            uname = "测试",
            rangeStart = rangeStart,
            rangeEnd = rangeEnd,
            status = ProfileReportStatus.PAUSED,
            phase = ProfileReportPhase.REPLIES,
            cursorPage = 3,
            repliesPage = 3,
            records = listOf(rec(ActivityKind.TOPIC, 1L, 100L, "已有主题", rangeStart + 100)),
            createdAt = CLOCK_MS,
            updatedAt = CLOCK_MS,
        )
        val id = repo.upsert(seeded)

        val fetcher = FakeFetcher(
            replies = listOf(
                AuthorPage(emptyList()),
                AuthorPage(emptyList()),
                AuthorPage(listOf(rec(ActivityKind.REPLY, 9L, 100L, "续跑回复", rangeStart + 200))),
            ),
        )

        engine(fetcher, repo).resume(id)

        assertEquals(1, fetcher.replyCalls.size)
        assertEquals(3, fetcher.replyCalls.first())
        val record = repo.findById(id)
        assertNotNull(record)
        assertEquals(1, record!!.replyCount)
        // 已有记录不丢
        assertEquals(1, record.topicCount)
    }

    @Test
    fun `主题阶段完成自动推进回复阶段并收尾`() = runTest {
        val fetcher = FakeFetcher(
            topics = listOf(
                AuthorPage(listOf(rec(ActivityKind.TOPIC, 1L, 100L, "主题", rangeStart + 100))),
                AuthorPage(emptyList()),
            ),
            replies = listOf(
                AuthorPage(listOf(rec(ActivityKind.REPLY, 2L, 100L, "回复", rangeStart + 200))),
                AuthorPage(emptyList()),
            ),
        )
        val repo = FakeProfileAnalysisRepository()

        engine(fetcher, repo).start(uid = 99L, uname = "测试", rangeStart, rangeEnd)

        val record = repo.findById(1L)
        assertNotNull(record)
        assertEquals(ProfileReportPhase.DONE, record!!.phase)
        assertEquals(ProfileReportStatus.DONE, record.status)
        assertEquals(1, record.topicCount)
        assertEquals(1, record.replyCount)
        // 回复阶段确实被调用过
        assertTrue(fetcher.replyCalls.contains(1))
    }

    // ------------------------------------------------------------ 仓库淘汰

    @Test
    fun `历史报告超过 20 份淘汰最早非收藏 收藏保留`() = runTest {
        val repo = FakeProfileAnalysisRepository()

        // 25 份非收藏，createdAt 递增
        repeat(25) { i ->
            repo.upsert(
                ProfileReportRecord(
                    uid = 99L,
                    rangeStart = rangeStart,
                    rangeEnd = rangeEnd,
                    createdAt = CLOCK_MS + i,
                    updatedAt = CLOCK_MS + i,
                ),
            )
        }
        assertEquals(20, repo.records.size)
        // 最早的 5 份被淘汰；保留的是最新 20 份
        val kept = repo.records.map { it.createdAt }.sorted()
        assertEquals(CLOCK_MS + 5, kept.first())
        assertEquals(CLOCK_MS + 24, kept.last())

        // 补一份收藏：收藏不参与淘汰
        val favId = repo.upsert(
            ProfileReportRecord(
                uid = 99L,
                rangeStart = rangeStart,
                rangeEnd = rangeEnd,
                favorite = true,
                createdAt = CLOCK_MS,
                updatedAt = CLOCK_MS,
            ),
        )
        val fav = repo.findById(favId)
        assertNotNull(fav)
        assertTrue(fav!!.favorite)
        assertEquals(21, repo.records.size)
    }

    // ------------------------------------------------------------ VM 状态流转

    @Test
    fun `VM 开始分析到 done 计数与聚合落库`() = runTest {
        val repo = FakeProfileAnalysisRepository()
        val fetcher = FakeFetcher(
            topics = listOf(
                AuthorPage(listOf(rec(ActivityKind.TOPIC, 1L, 100L, "主题", rangeStart + 100))),
                AuthorPage(emptyList()),
            ),
            replies = listOf(
                AuthorPage(listOf(rec(ActivityKind.REPLY, 2L, 100L, "回复", rangeStart + 200))),
                AuthorPage(emptyList()),
            ),
        )
        val holder = object { var cb: (suspend (ProfileJobState) -> Unit)? = null }
        val engine = ProfileAnalysisEngine(
            fetcher = fetcher,
            repo = repo,
            onState = { holder.cb?.invoke(it) },
            sleeper = {},
            clock = { CLOCK_MS },
        )
        val vm = ProfileAnalysisViewModel(repo = repo, engine = engine, zone = zone)
        holder.cb = vm::onEngineState

        vm.start(uid = 99L, uname = "测试", startDate = "2023-11-15", endDate = "2023-11-16")
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(ProfileReportStatus.DONE, state.status)
        assertNotNull(state.report)
        assertEquals(1, state.topicCount)
        assertEquals(1, state.replyCount)
        assertEquals(2, state.totalCount)
        assertEquals(1, state.buckets.size)
        assertEquals(1, state.groups.size)
    }

    @Test
    fun `VM 暂停与续跑状态切换`() = runTest {
        val repo = FakeProfileAnalysisRepository()
        val fetcher = FakeFetcher(
            topics = listOf(
                AuthorPage(listOf(rec(ActivityKind.TOPIC, 1L, 100L, "主题", rangeStart + 100))),
            ),
        )
        val holder = object { var cb: (suspend (ProfileJobState) -> Unit)? = null }
        val engine = ProfileAnalysisEngine(
            fetcher = fetcher,
            repo = repo,
            onState = { holder.cb?.invoke(it) },
            sleeper = {},
            clock = { CLOCK_MS },
        )
        val vm = ProfileAnalysisViewModel(repo = repo, engine = engine, zone = zone)
        holder.cb = vm::onEngineState

        vm.start(uid = 99L, uname = "测试", startDate = "2023-11-15", endDate = "2023-11-16")
        advanceUntilIdle()
        vm.pause()
        assertEquals(ProfileReportStatus.PAUSED, vm.uiState.value.status)

        vm.retry()
        advanceUntilIdle()
        // 续跑后回复页为空即收尾 done
        assertEquals(ProfileReportStatus.DONE, vm.uiState.value.status)
    }

    @Test
    fun `VM 默认时间跨度为6个月`() {
        val today = LocalDate.of(2026, 8, 31)
        assertEquals("2026-02-28", ProfileAnalysisViewModel.defaultStartDate(zone, today))
    }

    @Test
    fun `VM 日期校验 非法与倒置被拦截`() = runTest {
        val repo = FakeProfileAnalysisRepository()
        val fetcher = FakeFetcher()
        val engine = engine(fetcher, repo)
        val vm = ProfileAnalysisViewModel(repo = repo, engine = engine, zone = zone)

        assertNotNull(vm.validateDates("2023-13-40", "2023-11-15"))
        assertNotNull(vm.validateDates("2023-11-15", "2023-11-14"))
        assertNull(vm.validateDates("2023-11-15", "2023-11-16"))

        vm.start(uid = 99L, uname = "测试", startDate = "2023-13-40", endDate = "2023-11-15")
        advanceUntilIdle()
        assertTrue(vm.uiState.value.errorMessage.orEmpty().contains("日期"))
    }

    @Test
    fun `VM 从 uid 启动时解析用户名并写入报告`() = runTest {
        val repo = FakeProfileAnalysisRepository()
        val fetcher = FakeFetcher(
            topics = listOf(AuthorPage(listOf(rec(ActivityKind.TOPIC, 1L, 100L, "主题", rangeStart + 100)))),
        )
        val holder = object { var cb: (suspend (ProfileJobState) -> Unit)? = null }
        val engine = ProfileAnalysisEngine(
            fetcher = fetcher,
            repo = repo,
            onState = { holder.cb?.invoke(it) },
            sleeper = {},
            clock = { CLOCK_MS },
        )
        var resolveCalls = 0
        val vm = ProfileAnalysisViewModel(
            repo = repo,
            engine = engine,
            zone = zone,
            resolveUsername = { uid -> resolveCalls++; if (uid == 99L) "自动解析用户名" else "" },
        )
        holder.cb = vm::onEngineState

        vm.setTargetUser(99L, "")
        vm.startAnalysis("2023-11-15", "2023-11-16")
        advanceUntilIdle()

        assertEquals(1, resolveCalls)
        assertEquals("自动解析用户名", vm.uiState.value.uname)
        assertTrue(repo.records.any { it.uid == 99L && it.uname == "自动解析用户名" })
    }

    @Test
    fun `VM 加载旧报告时回填记录内缺失的版面名`() = runTest {
        val repo = FakeProfileAnalysisRepository()
        val id = repo.upsert(
            ProfileReportRecord(
                uid = 99L,
                uname = "旧用户",
                rangeStart = rangeStart,
                rangeEnd = rangeEnd,
                records = listOf(rec(ActivityKind.TOPIC, 1L, 650L, "旧主题", rangeStart + 100)),
                createdAt = 1L,
                updatedAt = 1L,
            ),
        )
        val vm = ProfileAnalysisViewModel(
            repo = repo,
            engine = engine(FakeFetcher(), repo),
            zone = zone,
            resolveForumName = { fid -> if (fid == 650L) "原神" else "" },
        )
        vm.loadReport(id)
        advanceUntilIdle()

        assertEquals("原神", vm.uiState.value.buckets.first().name)
        assertEquals("原神", vm.uiState.value.report?.records?.first()?.forumName)
        assertEquals("原神", repo.records.first { it.id == id }.records.first().forumName)
    }

    @Test
    fun `VM 加载旧报告时把旧版兜底版面名视为未解析并回填`() = runTest {
        val repo = FakeProfileAnalysisRepository()
        val id = repo.upsert(
            ProfileReportRecord(
                uid = 43156936L,
                uname = "旧用户",
                rangeStart = rangeStart,
                rangeEnd = rangeEnd,
                records = listOf(
                    // 合集内子版面：旧版索引缺失时写入「版面 510495」
                    rec(ActivityKind.TOPIC, 1L, 510495L, "国服主题", rangeStart + 100)
                        .copy(forumName = "版面 510495"),
                    // 专区负 fid：旧版按 stid 失败后写入「个人版面 195362」
                    rec(ActivityKind.TOPIC, 2L, -195362L, "专区主题", rangeStart + 200)
                        .copy(forumName = "个人版面 195362"),
                ),
                createdAt = 1L,
                updatedAt = 1L,
            ),
        )
        val vm = ProfileAnalysisViewModel(
            repo = repo,
            engine = engine(FakeFetcher(), repo),
            zone = zone,
            resolveForumName = { fid ->
                when (fid) {
                    510495L -> "国服"
                    -195362L -> "少前2：追放"
                    else -> ""
                }
            },
        )
        vm.loadReport(id)
        advanceUntilIdle()

        assertEquals(listOf("国服", "少前2：追放"), vm.uiState.value.report?.records?.map { it.forumName })
        assertEquals(
            listOf("国服", "少前2：追放"),
            repo.records.first { it.id == id }.records.map { it.forumName },
        )
    }
}
