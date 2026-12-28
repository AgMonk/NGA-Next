package com.nga.next.viewmodel

import com.nga.next.data.AutoCheckInResult
import com.nga.next.data.AutoCheckInStore
import com.nga.next.data.CheckInRepository
import com.nga.next.ui.checkin.CheckInTexts
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.CheckInOverview
import com.nga.webapi.model.CheckInResult
import com.nga.webapi.model.CheckInStatus
import com.nga.webapi.model.CheckInWallet
import com.nga.webapi.model.MissionCheckResult
import com.nga.webapi.model.MissionInfo
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * 签到与任务 VM（2.3 / 14.1 / 14.2）。
 *
 * 钉住的口径：
 * - 今日已签只认 `now_day == last_day`（`AccountApi.md` §1）；
 * - 写操作后必须重载（签到推进任务计数，`MissionApi.md` §5）；
 * - 自动签到由后台 Worker 跑：进页面不调用 `autoFor`，页面只回显 store 里的回执。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CheckInViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val repo = FakeCheckInRepository()
    private val store = FakeAutoCheckInStore()

    @Test
    fun `游客不请求接口 只提示登录`() = runTest(main.dispatcher) {
        val vm = CheckInViewModel(repo, selfUid = { null }, autoStore = store)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state.needLogin)
        assertFalse(state.loading)
        assertEquals("签到需要登录账号", state.error)
        assertEquals(0, repo.statusCalls + repo.missionCalls)
    }

    @Test
    fun `进页面即加载状态 钱包 文案与任务`() = runTest(main.dispatcher) {
        repo.onStatus = { overview(signed = false) }
        repo.onMissions = { listOf(mission(id = 30, done = false)) }

        val vm = CheckInViewModel(repo, selfUid = { 10000004 }, autoStore = store)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertFalse(state.loading)
        assertEquals(146, state.status!!.sum)
        assertEquals(459121L, state.wallet!!.money)
        assertEquals(listOf("我们做朋友好吗?"), state.quips)
        assertEquals(1, state.actionableMissions.size)
        assertFalse(state.signedToday)
    }

    @Test
    fun `立即签到 展示服务端文案并重载状态`() = runTest(main.dispatcher) {
        repo.onStatus = { overview(signed = false) }
        repo.onCheckIn = { CheckInResult(message = "签到成功 (任务进度更新)", status = status(signed = true)) }

        val vm = CheckInViewModel(repo, selfUid = { 10000004 }, autoStore = store)
        advanceUntilIdle()
        assertEquals(1, repo.statusCalls)

        repo.onStatus = { overview(signed = true) }
        repo.onMissions = { emptyList() }
        vm.sign()
        advanceUntilIdle()

        assertEquals(1, repo.checkInCalls)
        assertEquals("签到成功 (任务进度更新)", vm.message.value)
        assertTrue("签到后必须重载状态", repo.statusCalls >= 2)
        assertTrue(vm.uiState.value.signedToday)
        assertTrue(vm.uiState.value.missions.isEmpty())
    }

    @Test
    fun `手动签到成功 弹出用户名加签到成功 Toast`() = runTest(main.dispatcher) {
        repo.onStatus = { overview(signed = false) }
        repo.onCheckIn = { CheckInResult(message = "签到成功", status = status(signed = true)) }

        val vm = CheckInViewModel(
            repo,
            selfUid = { 10000004 },
            autoStore = store,
            selfUname = { "测试用户乙" },
        )
        advanceUntilIdle()

        vm.sign()
        advanceUntilIdle()

        assertEquals("测试用户乙 签到成功", vm.toast.value)
        vm.consumeToast()
        assertNull(vm.toast.value)
    }

    @Test
    fun `手动签到失败 不弹成功 Toast`() = runTest(main.dispatcher) {
        repo.onStatus = { overview(signed = false) }
        repo.onCheckIn = { throw NgaApiException.ApiError(null, 2048, "2048:你今天已经签到了(以当前服务器时间计算)") }

        val vm = CheckInViewModel(
            repo,
            selfUid = { 10000004 },
            autoStore = store,
            selfUname = { "测试用户乙" },
        )
        advanceUntilIdle()

        vm.sign()
        advanceUntilIdle()

        assertNull(vm.toast.value)
    }

    @Test
    fun `重复签到 按服务端文案提示并重载`() = runTest(main.dispatcher) {
        repo.onStatus = { overview(signed = false) }
        repo.onCheckIn = { throw NgaApiException.ApiError(null, 2048, "2048:你今天已经签到了(以当前服务器时间计算)") }

        val vm = CheckInViewModel(repo, selfUid = { 10000004 }, autoStore = store)
        advanceUntilIdle()

        vm.sign()
        advanceUntilIdle()

        // 业务码前缀对用户没意义，展示时剥掉（ErrorText.userMessage）
        assertEquals("你今天已经签到了(以当前服务器时间计算)", vm.message.value)
        assertTrue(repo.statusCalls >= 2)
        assertFalse(vm.uiState.value.signing)
    }

    @Test
    fun `完成任务 透出奖励文案并重载任务列表`() = runTest(main.dispatcher) {
        repo.onMissions = { listOf(mission(id = 30, done = false)) }

        val vm = CheckInViewModel(repo, selfUid = { 10000004 }, autoStore = store)
        advanceUntilIdle()

        repo.onMissions = { listOf(mission(id = 30, done = true)) }
        vm.complete(30)
        advanceUntilIdle()

        assertEquals(listOf(30L), repo.completeCalls)
        assertEquals("获得声望 N币(61) 1, ", vm.message.value)
        assertTrue(vm.uiState.value.missions.single().doneThisCycle)
        assertNull(vm.uiState.value.busyMissionId)
    }

    @Test
    fun `进页面不触发后台签到 不调用 autoFor`() = runTest(main.dispatcher) {
        store.checkIn = mutableSetOf(10000004, 10000001)

        val vm = CheckInViewModel(repo, selfUid = { 10000004 }, autoStore = store)
        advanceUntilIdle()

        assertTrue(repo.autoCalls.isEmpty())
    }

    @Test
    fun `回执来自 store 并展示在状态里`() = runTest(main.dispatcher) {
        store.report = "12-15 08:12 后台自动签到：UID 10000004 已签到"

        val vm = CheckInViewModel(repo, selfUid = { 10000004 }, autoStore = store)
        advanceUntilIdle()

        assertEquals("12-15 08:12 后台自动签到：UID 10000004 已签到", vm.uiState.value.lastAutoReport)
    }

    @Test
    fun `打开自动签到回调一次 关闭不回调`() = runTest(main.dispatcher) {
        var enabledCalls = 0
        val vm = CheckInViewModel(
            repo,
            selfUid = { 10000004 },
            autoStore = store,
            onAutoEnabled = { enabledCalls++ },
        )
        advanceUntilIdle()

        vm.setAutoCheckIn(true)
        assertEquals(1, enabledCalls)

        vm.setAutoCheckIn(false)
        assertEquals(1, enabledCalls)
    }

    @Test
    fun `开关按当前账号落库`() = runTest(main.dispatcher) {
        val vm = CheckInViewModel(repo, selfUid = { 10000004 }, autoStore = store)
        advanceUntilIdle()

        vm.setAutoCheckIn(true)
        vm.setAutoMission(true)
        advanceUntilIdle()

        assertEquals(setOf(10000004L), store.checkIn)
        assertEquals(setOf(10000004L), store.mission)
        assertTrue(vm.uiState.value.autoCheckIn)
        assertTrue(vm.uiState.value.autoMission)
        // 开关变化不触发网络请求
        assertEquals(1, repo.statusCalls)
    }

    // ------------------------------------------------------------ 文案口径

    @Test
    fun `上次签到文案按天数纪元相减`() {
        assertEquals("今天已签到", CheckInTexts.lastSignLabel(status(signed = true)))
        assertEquals("昨天签到", CheckInTexts.lastSignLabel(status(nowDay = 20797, lastDay = 20796)))
        assertEquals("5 天前签到", CheckInTexts.lastSignLabel(status(nowDay = 20797, lastDay = 20792)))
        assertEquals("还没有签到记录", CheckInTexts.lastSignLabel(status(nowDay = 0, lastDay = 0)))
        assertEquals("还没有签到记录", CheckInTexts.lastSignLabel(null))
    }

    @Test
    fun `任务按钮文案与可点判定`() {
        assertEquals("完成", CheckInTexts.missionActionLabel(mission(id = 30, done = false)))
        assertEquals("已完成", CheckInTexts.missionActionLabel(mission(id = 30, done = true)))
        assertEquals(
            "条件未满足",
            CheckInTexts.missionActionLabel(MissionInfo(id = 31, name = "看视频")),
        )
        assertTrue(CheckInTexts.missionEnabled(mission(id = 30, done = false)))
        assertFalse(CheckInTexts.missionEnabled(mission(id = 30, done = true)))
    }
}

// ------------------------------------------------------------ 测试替身

private fun status(
    signed: Boolean = false,
    continued: Int = 3,
    sum: Int = 146,
    nowDay: Int = 20797,
    lastDay: Int = if (signed) 20797 else 20796,
) = CheckInStatus(
    uid = 10000004,
    continued = continued,
    sum = sum,
    nowDay = nowDay,
    lastDay = lastDay,
    lastTime = 1_722_103_006,
)

private fun overview(signed: Boolean) = CheckInOverview(
    status = status(signed = signed),
    wallet = CheckInWallet(uid = 10000004, money = 459121, moneyN = 1),
    messages = listOf("我们做朋友好吗?"),
)

/** 只造判定需要的两个键：`raw_stat[6]`（是否完成）、`raw_stat[4]/[7]`（可做判定）。 */
private fun mission(id: Long, done: Boolean) = MissionInfo(
    id = id,
    name = "每日签到得N币",
    stat = "目前已经连续签到1天(任务计数)",
    rawStat = buildJsonObject {
        put("6", if (done) 1 else 0)
        put("4", if (done) 1_796_882_789L else 0L)
        put("7", 1_796_832_000L)
    },
)

private class FakeCheckInRepository(
    var onStatus: suspend () -> CheckInOverview = { overview(signed = false) },
    var onCheckIn: suspend () -> CheckInResult = { CheckInResult("签到成功", status(signed = true)) },
    var onMissions: suspend () -> List<MissionInfo> = { listOf(mission(id = 30, done = false)) },
    var onComplete: suspend (Long) -> MissionCheckResult =
        { MissionCheckResult(true, mission(it, done = true), "获得声望 N币(61) 1, ") },
    var onAuto: suspend (Long, Boolean) -> AutoCheckInResult =
        { uid, doMissions -> AutoCheckInResult(uid, signed = true, missionsDone = if (doMissions) 1 else 0, message = "签到成功") },
) : CheckInRepository {

    var statusCalls = 0
    var checkInCalls = 0
    var missionCalls = 0
    val completeCalls = mutableListOf<Long>()
    val autoCalls = mutableListOf<Pair<Long, Boolean>>()

    override suspend fun status(): CheckInOverview {
        statusCalls++
        return onStatus()
    }

    override suspend fun checkIn(): CheckInResult {
        checkInCalls++
        return onCheckIn()
    }

    override suspend fun missions(): List<MissionInfo> {
        missionCalls++
        return onMissions()
    }

    override suspend fun complete(mid: Long): MissionCheckResult {
        completeCalls += mid
        return onComplete(mid)
    }

    override suspend fun autoFor(uid: Long, doMissions: Boolean): AutoCheckInResult {
        autoCalls += uid to doMissions
        return onAuto(uid, doMissions)
    }
}

private class FakeAutoCheckInStore(
    var checkIn: MutableSet<Long> = mutableSetOf(),
    var mission: MutableSet<Long> = mutableSetOf(),
) : AutoCheckInStore {

    var report: String = ""

    override fun autoCheckInUids(): Set<Long> = checkIn.toSet()

    override fun autoMissionUids(): Set<Long> = mission.toSet()

    override fun setAutoCheckIn(uid: Long, on: Boolean) {
        if (on) checkIn += uid else checkIn -= uid
    }

    override fun setAutoMission(uid: Long, on: Boolean) {
        if (on) mission += uid else mission -= uid
    }

    override fun lastReport(): String = report

    override fun setLastReport(report: String) {
        this.report = report
    }
}
