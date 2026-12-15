package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.AutoCheckInResult
import com.nga.next.data.AutoCheckInStore
import com.nga.next.data.CheckInRepository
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
 * [autoCheckIn] / [autoMission] 是**当前账号**的开关值；[autoResults] 是打开页面时
 * 对「所有开启了自动签到」的账号跑出来的回执（一次性的，不持久化）。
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
    val autoResults: List<AutoCheckInResult> = emptyList(),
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
 */
class CheckInViewModel(
    private val repo: CheckInRepository,
    private val selfUid: () -> Long?,
    private val autoStore: AutoCheckInStore,
) : ViewModel() {

    private val _uiState = MutableStateFlow(CheckInUiState())
    val uiState: StateFlow<CheckInUiState> = _uiState.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private var busy = false

    init {
        load(runAuto = true)
    }

    /** 下拉/重试：重新拉状态与任务。 */
    fun refresh() = load(runAuto = false)

    /**
     * 立即签到（2.3）。
     *
     * 成功后立刻重载：签到会推进任务计数，任务列表要跟着变（§5 第 3–4 步）。
     */
    fun sign() {
        if (busy) return
        if ((selfUid() ?: 0L) <= 0L) {
            _uiState.value = _uiState.value.copy(needLogin = true, loading = false)
            return
        }
        busy = true
        _uiState.value = _uiState.value.copy(signing = true)
        viewModelScope.launch {
            runCatching { repo.checkIn() }
                .onSuccess {
                    _message.value = it.message.ifBlank { "签到成功" }
                    load(runAuto = false)
                }
                .onFailure {
                    _message.value = it.userMessage("签到失败")
                    // 已签到 / 别的业务错误都重载一次：服务端状态才是真值
                    load(runAuto = false)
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
                    load(runAuto = false)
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

    /**
     * 拉状态 + 任务。
     *
     * [runAuto] 只在首次进入时为 true：把「开启了自动签到的账号」各跑一次（14.2），
     * 结果作为一次性回执放进 [CheckInUiState.autoResults]。
     */
    private fun load(runAuto: Boolean) {
        val uid = selfUid()
        val status = _uiState.value
        if (uid == null || uid <= 0) {
            _uiState.value = status.copy(
                loading = false,
                needLogin = true,
                error = "签到需要登录账号",
                autoCheckIn = false,
                autoMission = false,
            )
            return
        }

        _uiState.value = status.copy(
            loading = true,
            needLogin = false,
            error = null,
            autoCheckIn = uid in autoStore.autoCheckInUids(),
            autoMission = uid in autoStore.autoMissionUids(),
        )

        viewModelScope.launch {
            val autoResults = if (runAuto) runAutoCheckIn() else _uiState.value.autoResults
            runCatching {
                // 自动流程可能刚签过，先自动再查，拿到的就是最新状态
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
                        autoResults = autoResults,
                    )
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        loading = false,
                        needLogin = it is NgaApiException.NotLoggedIn,
                        error = it.userMessage("签到信息加载失败"),
                        autoResults = autoResults,
                    )
                }
        }
    }

    /**
     * 对所有开启了自动签到的账号各跑一次（先签到、再做任务）。
     *
     * 串行跑：这些是写请求，服务端对同一 IP 的并发写不友好；失败只记录不影响其它账号。
     */
    private suspend fun runAutoCheckIn(): List<AutoCheckInResult> {
        val uids = autoStore.autoCheckInUids()
        if (uids.isEmpty()) return emptyList()
        val missionUids = autoStore.autoMissionUids()
        val out = mutableListOf<AutoCheckInResult>()
        for (uid in uids) {
            val result = runCatching { repo.autoFor(uid, doMissions = uid in missionUids) }
                .getOrElse { AutoCheckInResult(uid, false, 0, it.userMessage("自动签到失败"), failed = true) }
            out += result
        }
        return out
    }
}
