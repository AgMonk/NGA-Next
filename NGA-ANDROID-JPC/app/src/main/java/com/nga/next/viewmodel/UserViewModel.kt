package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.IpLocationLookup
import com.nga.next.data.UserRepository
import com.nga.webapi.api.AccountApi
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.OldName
import com.nga.webapi.model.UserDetail
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * IP 轨迹一条记录：属地文案 + 本次查询时间（unix 秒）。
 *
 * 数据源为 Room 的 `ip_trace` 表：每次实际执行用户信息查询请求（`ucp get` / HTML 回退 /
 * 正文页 IP 查询）成功后各落一条，面板按时间倒序展示。
 */
data class IpLocationRecord(val location: String, val fetchedAt: Long)

sealed interface UserUiState {
    data object Loading : UserUiState
    data class Ready(
        val user: UserDetail,
        val oldNames: List<OldName> = emptyList(),
        val oldNamesFailed: Boolean = false,
        /** 签名（`AccountApi.getSignature` 回的 BBCode 原文；null = 尚未读到，空串 = 未设置）。 */
        val signature: String? = null,
        /** IP 属地快照记录（按时间倒序展示，见 [IpLocationRecord] 说明）。 */
        val ipRecords: List<IpLocationRecord> = emptyList(),
        /** 本次资料请求取回时间（本地时钟，毫秒），底部「数据版本」用。 */
        val dataVersion: Long = 0L,
        /** 概要是否由 JSON 主路径失败后回退 HTML 形态拿到（8.15，纯记录、无 UI 开关）。 */
        val htmlFallback: Boolean = false,
    ) : UserUiState

    data class Error(val message: String, val needLogin: Boolean = false) : UserUiState
}

/**
 * 用户中心 VM（8.1–8.8 + B5.1 三页骨架）：
 * 概要与曾用名并行加载（曾用名只在 `usernameChanged != 0` 时请求，省 ucp 限流窗口）；
 * 签名 / IP 轨迹作为概要之外的附加页各自独立加载，失败不阻塞主体展示。
 *
 * 主题 / 回复列表（8.9 / 8.17）**不在本 VM**：2026-12-15 用户口径
 * 「不要在用户中心查用户发布的主题/回复，用专门路由查询」，列表搬到独立列表页
 * （`viewmodel/UserPostListViewModel.kt` + `routes/UserPostListScreen.kt`），
 * 用户中心只留两个入口，这里也不再替列表占 ucp 限流窗口。
 */
class UserViewModel(
    private val repo: UserRepository,
    /** 当前登录 uid（屏蔽写需要；null = 未登录）。 */
    private val selfUidProvider: () -> Long? = { null },
    /** 签名读接口（B5.3）；未装配时签名页回落概要自带的 `sign` 字段。 */
    private val accountApi: AccountApi? = null,
    /** IP 属地查询入口（B5.4）；未装配时 IP 页给空态。 */
    private val ipLocation: IpLocationLookup? = null,
    /**
     * 该 uid 的 IP 属地**历史**（`ip_trace` 表，按 fetched_at 倒序）。
     * 与 [ipLocation] 分开注入：查询负责「补一次并落库」，这里是「读多条给面板」，
     * 默认空实现保证既有单测不用改。
     */
    private val ipHistory: suspend (Long) -> List<IpLocationRecord> = { emptyList() },
    /** 屏蔽 / 取消屏蔽写成功后回调（宿主 invalidate 官方屏蔽展示层状态，列表/楼层立即按新名单过滤）。 */
    private val onBlockChanged: () -> Unit = {},
) : ViewModel() {

    private val _uiState = MutableStateFlow<UserUiState>(UserUiState.Loading)
    val uiState: StateFlow<UserUiState> = _uiState.asStateFlow()

    /** 一次性消息（8.16 屏蔽结果等），UI 收到后 [consumeMessage]。 */
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private var blocking = false

    private var loadedUid: Long = 0

    fun load(uid: Long, force: Boolean = false) {
        if (!force && loadedUid == uid && _uiState.value is UserUiState.Ready) return
        loadedUid = uid
        _uiState.value = UserUiState.Loading
        viewModelScope.launch {
            runCatching { repo.infoSnapshot(uid, force = force) }
                .onSuccess { snapshot ->
                    // 2026-12-15 口径：底部「数据版本」= **这份数据的写入时间**。
                    // 命中 cache_entry（scope=user，TTL 3h）时就是库里 created_at，不会每次进页面都显示「刚刚」；
                    // 正好也是杀进程重进不重复打 ucp 的证据（版本号不变）。
                    _uiState.value = UserUiState.Ready(
                        snapshot.detail,
                        dataVersion = snapshot.version,
                        htmlFallback = snapshot.fromHtml,
                    )
                    // 曾用名仍只在 `usernameChanged != 0` 时请求（省 ucp 限流窗口），命中缓存时不会真打网络
                    if (snapshot.detail.usernameChanged != 0) loadOldNames(uid, force = force)
                    loadSignature(uid, force = force)
                    loadIpLocation(uid)
                }
                .onFailure { _uiState.value = it.toUserError() }
        }
    }

    fun loadOldNames(uid: Long, force: Boolean = false) {
        viewModelScope.launch {
            runCatching { repo.oldNames(uid, force = force) }
                .onSuccess { names ->
                    val s = _uiState.value as? UserUiState.Ready ?: return@launch
                    _uiState.value = s.copy(oldNames = names)
                }
                .onFailure {
                    // 曾用名失败静默不展示（web-vite 同口径），不影响主体
                    val s = _uiState.value as? UserUiState.Ready ?: return@launch
                    _uiState.value = s.copy(oldNamesFailed = true)
                }
        }
    }

    /**
     * 读签名（B5.3）：优先走共享 [UserRepository] 的缓存化签名读取
     * （`cache_entry` scope=`user`，key=`sign:<uid>`，TTL 3h），二次进入用户中心命中缓存
     * 不再打 `set_sign.get`；`force = true` 随整页强刷忽略缓存重取并覆盖。
     *
     * 仓库未装配缓存 / 读取失败返回 null 时，若宿主仍直装了 [accountApi]，按旧路径兜底一次；
     * 读失败最终回落概要 `sign` 字段，避免签名页整片空白。
     * 写入（2.4 / `setSignature`）不在本 VM：编辑页走 `viewmodel\SignatureEditViewModel`。
     */
    private fun loadSignature(uid: Long, force: Boolean = false) {
        viewModelScope.launch {
            // 读签名只走共享仓库缓存路径（不再直连 AccountApi 绕开缓存层）
            val raw = runCatching { repo.signature(uid, force = force) }.getOrNull()
            val cur = _uiState.value as? UserUiState.Ready ?: return@launch
            val fallback = raw?.takeIf { it.isNotBlank() } ?: cur.user.sign
            _uiState.value = cur.copy(signature = fallback)
        }
    }

    /**
     * 读 IP 属地轨迹（B5.4 / A23）。
     *
     * 2026-12-15 改造后**数据源是 Room 的 `ip_trace` 表**（`IpTraceRepository`）：
     * 先 `lookup` 让它「库里 3 小时内命中就直接返回、否则查一次并落库」，
     * 再把该 uid 的**多条历史**读出来给面板倒序展示——不再是「本次查询的一条内存快照」。
     * 未装配 / 查不到 → 空表（面板给「暂无属地记录」）。
     */
    private fun loadIpLocation(uid: Long) {
        val lookup = ipLocation ?: return
        viewModelScope.launch {
            runCatching { lookup.lookup(uid) }
            val records = runCatching { ipHistory(uid) }.getOrDefault(emptyList())
            val cur = _uiState.value as? UserUiState.Ready ?: return@launch
            _uiState.value = cur.copy(ipRecords = records)
        }
    }

    private fun Throwable.toUserError(): UserUiState.Error = when (this) {
        is NgaApiException.NotLoggedIn -> UserUiState.Error(detail ?: "未登录", needLogin = true)
        is NgaApiException -> UserUiState.Error(userMessage())
        else -> UserUiState.Error(userMessage())
    }

    /**
     * 屏蔽 / 取消屏蔽该用户（8.16）：写入成功后整页强刷（force=true）让概要与
     * 屏蔽状态回到服务端真值；自己不能屏蔽自己。
     */
    fun toggleBlock(targetUid: Long, block: Boolean) {
        if (blocking) return
        val self = selfUidProvider()
        if (self == null) {
            _message.value = "屏蔽需要先登录"
            return
        }
        if (self == targetUid) {
            _message.value = "不能屏蔽自己"
            return
        }
        blocking = true
        _message.value = if (block) "正在屏蔽…" else "正在取消屏蔽…"
        viewModelScope.launch {
            runCatching { repo.toggleBlock(selfUid = self, targetUid = targetUid, block = block) }
                .onSuccess {
                    _message.value = if (block) "已屏蔽该用户（关键词行未受影响）" else "已取消屏蔽"
                    onBlockChanged()
                    load(loadedUid, force = true)
                }
                .onFailure { _message.value = it.userMessage() }
            blocking = false
        }
    }

    fun consumeMessage() {
        _message.value = null
    }

    /**
     * 关注 / 取关（8.12）：判态用 [UserUiState.Ready.user] 的 `isFollowed`（ucp get 的
     * `follow` 字段，§9.41 ⑤）；查看自己时字段缺失 → 按钮不显示（UI 按 uid 比对）。
     * 成功后整页强刷，让 `follow` 判态与 follow_by_num 回到服务端真值。
     */
    fun toggleFollow(targetUid: Long, follow: Boolean) {
        if (blocking) return
        val self = selfUidProvider()
        if (self == null) {
            _message.value = "关注需要先登录"
            return
        }
        if (self == targetUid) {
            _message.value = "不能关注自己"
            return
        }
        blocking = true
        _message.value = if (follow) "正在关注…" else "正在取消关注…"
        viewModelScope.launch {
            runCatching { repo.toggleFollow(targetUid = targetUid, follow = follow) }
                .onSuccess {
                    _message.value = if (follow) "已关注" else "已取消关注"
                    load(loadedUid, force = true)
                }
                .onFailure { _message.value = it.userMessage() }
            blocking = false
        }
    }
}
