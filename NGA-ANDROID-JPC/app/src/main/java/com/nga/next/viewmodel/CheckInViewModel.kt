package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.AutoCheckInStore
import com.nga.next.data.CheckInRepository
import com.nga.next.data.checkInSuccessToast
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.CheckInStatus
import com.nga.webapi.model.CheckInWallet
import com.nga.webapi.model.MissionInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 签到页状态（2.3 / 14.1 / 14.2 同页）。
 *
 * [autoCheckIn] / [autoMission] 是**当前账号**的开关值；[lastAutoReport] 是后台 Worker
 * 上次执行的回执，页面只读展示——签到本身由后台任务跑，打开页面不再触发签到。
 */
data class CheckInUiState(
    val loading: Boolean = true,
    val status: CheckInStatus? = null,
    val wallet: CheckInWallet? = null,
    /** 服务端每日随机文案（"我们做朋友好吗?" 这类，可能多句）。 */
    val quips: List<String> = emptyList(),
    val missions: List<MissionInfo> = emptyList(),
    val needLogin: Boolean = false,
    val error: String? = null,
    val signing: Boolean = false,
    /** 正在完成的任务 id（按钮转圈）。 */
    val busyMissionId: Long? = null,
    val autoCheckIn: Boolean = false,
    val autoMission: Boolean = false,
    /** 后台 Worker 上次执行的回执（空串=后台还没跑过）。 */
    val lastAutoReport: String = "",
) {
    /** 今天是否已经签过（`now_day == last_day`，见 `CheckInStatus.signedToday`）。 */
    val signedToday: Boolean get() = status?.signedToday == true

    /** 可做的任务（`raw_stat[6]` 说未完成）；签到任务在已签后不会再返回。 */
    val actionableMissions: List<MissionInfo> get() = missions.filter { it.actionable }
}

/**
 * 签到与任务 VM。
 *
 * 三条语义来自实测（`MissionApi.md` §5 / `AccountApi.md` §1）：
 * 1. 今日是否已签只认 `now_day == last_day`，不要用 `last_time` 猜；
 * 2. **先签到再查任务**：签到会推进任务计数，反过来会少做一次；
 * 3. 重复签到是 HTTP 200 + `error.0` 文案，不是异常状态码，所以按 [NgaApiException.ApiError]
 *    的 detail 展示，并顺手刷新状态（服务端可能已经算过今天）。
 *
 * 自动签到不在页面跑：本页只查状态 / 任务并回显后台回执，真正的签到由
 * [com.nga.next.worker.AutoCheckInWorker] 在启动与每日定时执行。
 */
class CheckInViewModel(
    private val repo: CheckInRepository,
    private val selfUid: () -> Long?,
    private val autoStore: AutoCheckInStore,
    /** 当前账号展示用户名（手动签到成功 Toast：`{用户名} 签到成功`）；缺省退回 UID。 */
    private val selfUname: suspend () -> String? = { null },
    /** 打开自动签到后的回调：界面借此补排一次后台任务（Worker 的注册由 App 层接线）。 */
    private val onAutoEnabled: () -> Unit = {},
) : ViewModel() {

    private val _uiState = MutableStateFlow(CheckInUiState())
    val uiState: StateFlow<CheckInUiState> = _uiState.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    /** 手动签到成功的一次性 Toast 文案（`{用户名} 签到成功`）；界面弹完调 [consumeToast]。 */
    private val _toast = MutableStateFlow<String?>(null)
    val toast: StateFlow<String?> = _toast.asStateFlow()

    private var busy = false

    init {
        load()
    }

    /** 下拉/重试：重新拉状态与任务。 */
    fun refresh() = load()

    /**
     * 立即签到（2.3）。
     *
     * 成功后立刻重载：签到会推进任务计数，任务列表要跟着变（§5 第 3–4 步）。
     */
    fun sign() {
        if (busy) return
        val uid = selfUid() ?: 0L
        if (uid <= 0L) {
            _uiState.value = _uiState.value.copy(needLogin = true, loading = false)
            return
        }
        busy = true
        _uiState.value = _uiState.value.copy(signing = true)
        viewModelScope.launch {
            runCatching { repo.checkIn() }
                .onSuccess {
                    _message.value = it.message.ifBlank { "签到成功" }
                    // 签到执行成功：弹出「{账号用户名} 签到成功」Toast（与后台自动签到同一口径）。
                    val uname = runCatching { selfUname() }.getOrNull()
                    _toast.value = checkInSuccessToast(uname, uid)
                    load()
                }
                .onFailure {
                    _message.value = it.userMessage("签到失败")
                    // 已签到 / 别的业务错误都重载一次：服务端状态才是真值
                    load()
                }
            _uiState.value = _uiState.value.copy(signing = false)
            busy = false
        }
    }

    /** 完成单个任务（14.1）：展示服务端奖励文案（自然语言，原样透出）。 */
    fun complete(mid: Long) {
        if (busy || mid <= 0) return
        busy = true
        _uiState.value = _uiState.value.copy(busyMissionId = mid)
        viewModelScope.launch {
            runCatching { repo.complete(mid) }
                .onSuccess { r ->
                    _message.value = r.message.ifBlank {
                        if (r.completed) "任务已完成" else "服务端未确认完成，请稍后刷新"
                    }
                    load()
                }
                .onFailure { _message.value = it.userMessage("任务完成失败") }
            _uiState.value = _uiState.value.copy(busyMissionId = null)
            busy = false
        }
    }

    /** 14.2：当前账号的「自动签到」开关。 */
    fun setAutoCheckIn(on: Boolean) {
        val uid = selfUid() ?: return
        autoStore.setAutoCheckIn(uid, on)
        _uiState.value = _uiState.value.copy(autoCheckIn = on)
        // 刚打开就补排一次后台任务；关闭不触发，避免空跑
        if (on) onAutoEnabled()
    }

    /** 14.2：当前账号的「签到后顺手做任务」开关。 */
    fun setAutoMission(on: Boolean) {
        val uid = selfUid() ?: return
        autoStore.setAutoMission(uid, on)
        _uiState.value = _uiState.value.copy(autoMission = on)
    }

    fun consumeMessage() {
        _message.value = null
    }

    fun consumeToast() {
        _toast.value = null
    }

    /**
     * 只回读**本地**开关与后台回执，不发任何请求。
     *
     * 为什么需要：「我的」页把本 VM 提升在导航条目里，切走再回来时组合会重建、VM 不会，
     * 页面于是还显示上次进入时的快照（自动签到开关是关的、也没有后台回执），
     * 与设置页刚改完的真实值对不上。入场调一次本函数即可对齐；网络刷新仍由
     * `init` / 下拉重试 / 手动签到触发，避免每次进页面都多打一遍 `get_stat`。
     */
    fun refreshLocalFlags() {
        val uid = selfUid()
        val loggedIn = uid != null && uid > 0
        _uiState.value = _uiState.value.copy(
            autoCheckIn = loggedIn && uid in autoStore.autoCheckInUids(),
            autoMission = loggedIn && uid in autoStore.autoMissionUids(),
            lastAutoReport = autoStore.lastReport(),
        )
    }

    /**
     * 拉状态 + 任务，并回读后台回执。
     *
     * 这里不触发任何签到写请求：自动流程归后台 Worker，本页只做状态展示与手动补签。
     */
    private fun load() {
        val uid = selfUid()
        val status = _uiState.value
        val lastReport = autoStore.lastReport()
        if (uid == null || uid <= 0) {
            _uiState.value = status.copy(
                loading = false,
                needLogin = true,
                error = "签到需要登录账号",
                autoCheckIn = false,
                autoMission = false,
                lastAutoReport = lastReport,
            )
            return
        }

        _uiState.value = status.copy(
            loading = true,
            needLogin = false,
            error = null,
            autoCheckIn = uid in autoStore.autoCheckInUids(),
            autoMission = uid in autoStore.autoMissionUids(),
            lastAutoReport = lastReport,
        )

        viewModelScope.launch {
            runCatching {
                val overview = repo.status()
                overview to repo.missions()
            }
                .onSuccess { (overview, missions) ->
                    _uiState.value = _uiState.value.copy(
                        loading = false,
                        status = overview.status,
                        wallet = overview.wallet,
                        quips = overview.messages,
                        missions = missions,
                        lastAutoReport = lastReport,
                    )
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        loading = false,
                        needLogin = it is NgaApiException.NotLoggedIn,
                        error = it.userMessage("签到信息加载失败"),
                        lastAutoReport = lastReport,
                    )
                }
        }
    }
}
