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
 * - 自动签到对所有开启的账号各跑一次，且只在进入页面时跑。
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

        val vm = CheckInViewModel(repo, selfUid = { 993945 }, autoStore = store)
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

        val vm = CheckInViewModel(repo, selfUid = { 993945 }, autoStore = store)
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
    fun `重复签到 按服务端文案提示并重载`() = runTest(main.dispatcher) {
        repo.onStatus = { overview(signed = false) }
        repo.onCheckIn = { throw NgaApiException.ApiError(null, 2048, "2048:你今天已经签到了(以当前服务器时间计算)") }

        val vm = CheckInViewModel(repo, selfUid = { 993945 }, autoStore = store)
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

        val vm = CheckInViewModel(repo, selfUid = { 993945 }, autoStore = store)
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
    fun `自动签到 对所有开启的账号各跑一次`() = runTest(main.dispatcher) {
        store.checkIn = mutableSetOf(993945, 39841854)
        store.mission = mutableSetOf(39841854)
        repo.onAuto = { uid, doMissions -> AutoCheckInResult(uid, signed = true, missionsDone = if (doMissions) 2 else 0, message = "签到成功") }

        val vm = CheckInViewModel(repo, selfUid = { 993945 }, autoStore = store)
        advanceUntilIdle()

        assertEquals(setOf(993945L to false, 39841854L to true), repo.autoCalls.toSet())
        assertEquals(2, vm.uiState.value.autoResults.size)
        assertTrue(vm.uiState.value.autoResults.all { it.signed })
    }

    @Test
    fun `没开自动签到时 不进自动流程`() = runTest(main.dispatcher) {
        val vm = CheckInViewModel(repo, selfUid = { 993945 }, autoStore = store)
        advanceUntilIdle()

        assertTrue(repo.autoCalls.isEmpty())
        assertTrue(vm.uiState.value.autoResults.isEmpty())
    }

    @Test
    fun `自动流程失败 只记录该账号错误`() = runTest(main.dispatcher) {
        store.checkIn = mutableSetOf(993945, 2)
        repo.onAuto = { uid, _ ->
            if (uid == 2L) {
                AutoCheckInResult(uid, false, 0, "本地没有该账号的完整登录态", failed = true)
            } else {
                AutoCheckInResult(uid, signed = false, missionsDone = 0, message = "今天已签到")
            }
        }

        val vm = CheckInViewModel(repo, selfUid = { 993945 }, autoStore = store)
        advanceUntilIdle()

        val results = vm.uiState.value.autoResults
        assertEquals(2, results.size)
        assertEquals(1, results.count { it.failed })
        assertEquals("今天已签到", results.first { !it.failed }.message)
    }

    @Test
    fun `开关按当前账号落库`() = runTest(main.dispatcher) {
        val vm = CheckInViewModel(repo, selfUid = { 993945 }, autoStore = store)
        advanceUntilIdle()

        vm.setAutoCheckIn(true)
        vm.setAutoMission(true)
        advanceUntilIdle()

        assertEquals(setOf(993945L), store.checkIn)
        assertEquals(setOf(993945L), store.mission)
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
    uid = 993945,
    continued = continued,
    sum = sum,
    nowDay = nowDay,
    lastDay = lastDay,
    lastTime = 1_722_103_006,
)

private fun overview(signed: Boolean) = CheckInOverview(
    status = status(signed = signed),
    wallet = CheckInWallet(uid = 993945, money = 459121, moneyN = 1),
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

    override fun autoCheckInUids(): Set<Long> = checkIn.toSet()

    override fun autoMissionUids(): Set<Long> = mission.toSet()

    override fun setAutoCheckIn(uid: Long, on: Boolean) {
        if (on) checkIn += uid else checkIn -= uid
    }

    override fun setAutoMission(uid: Long, on: Boolean) {
        if (on) mission += uid else mission -= uid
    }
}
