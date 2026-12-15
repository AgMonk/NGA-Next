package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.IpLocationLookup
import com.nga.next.data.UserRepository
import com.nga.webapi.api.AccountApi
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.OldName
import com.nga.webapi.model.TopicListPage
import com.nga.webapi.model.TopicSummary
import com.nga.webapi.model.UserDetail
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 用户中心内嵌列表的三个 tab（8.9 / 8.17 / 8.11 最近主题）。 */
enum class UserListTab { TOPICS, REPLIES, RECENT }

/** 内嵌列表（tab + 显式翻页），与用户概要分离：概要失败/列表失败互不影响。 */
data class UserListState(
    val tab: UserListTab = UserListTab.TOPICS,
    val page: Int = 1,
    val items: List<TopicSummary> = emptyList(),
    val hasNext: Boolean = false,
    val hasPrev: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
)

/**
 * IP 轨迹一条记录：属地文案 + 本次查询时间（unix 秒）。
 *
 * 旧 App 的轨迹来自本地 Room 历史表（每次翻正文都落一条）；本端 [IpLocationLookup]
 * 目前只有内存快照、没有历史持久化，所以这里先按「本次查到的属地」出一条记录，
 * 历史时间线待数据库表 / Store 改造后再补（见功能追踪表 B5.4）。
 */
data class IpLocationRecord(val location: String, val fetchedAt: Long)

sealed interface UserUiState {
    data object Loading : UserUiState
    data class Ready(
        val user: UserDetail,
        val oldNames: List<OldName> = emptyList(),
        val oldNamesFailed: Boolean = false,
        val list: UserListState = UserListState(),
        /** 签名（`AccountApi.getSignature` 回的 BBCode 原文；null = 尚未读到，空串 = 未设置）。 */
        val signature: String? = null,
        /** IP 属地快照记录（按时间倒序展示，见 [IpLocationRecord] 说明）。 */
        val ipRecords: List<IpLocationRecord> = emptyList(),
        /** 本次资料请求取回时间（本地时钟，毫秒），底部「数据版本」用。 */
        val dataVersion: Long = 0L,
    ) : UserUiState

    data class Error(val message: String, val needLogin: Boolean = false) : UserUiState
}

/**
 * 用户中心 VM（8.1–8.9/8.17 + B5.1 三页骨架）：
 * 概要与曾用名并行加载（曾用名只在 `usernameChanged != 0` 时请求，省 ucp 限流窗口）；
 * 内嵌列表显式翻页，tab 切换即加载；签名 / IP 轨迹作为概要之外的附加页各自独立加载，
 * 失败不阻塞主体展示。
 */
class UserViewModel(
    private val repo: UserRepository,
    /** 当前登录 uid（屏蔽写需要；null = 未登录）。 */
    private val selfUidProvider: () -> Long? = { null },
    /** 签名读接口（B5.3）；未装配时签名页回落概要自带的 `sign` 字段。 */
    private val accountApi: AccountApi? = null,
    /** IP 属地查询入口（B5.4）；未装配时 IP 页给空态。 */
    private val ipLocation: IpLocationLookup? = null,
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
            runCatching { repo.info(uid) }
                .onSuccess { user ->
                    // 数据版本取概要请求成功的本地时刻（旧 App 用服务端数据时间戳，本端无该字段，用本地时钟兜底）
                    _uiState.value = UserUiState.Ready(user, dataVersion = System.currentTimeMillis())
                    loadList(uid, UserListTab.TOPICS)
                    if (user.usernameChanged != 0) loadOldNames(uid)
                    loadSignature(uid)
                    loadIpLocation(uid)
                }
                .onFailure { _uiState.value = it.toUserError() }
        }
    }

    fun loadOldNames(uid: Long) {
        viewModelScope.launch {
            runCatching { repo.oldNames(uid) }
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

    fun switchTab(tab: UserListTab) {
        val s = _uiState.value as? UserUiState.Ready ?: return
        if (s.list.tab == tab && s.list.items.isNotEmpty()) return
        loadList(loadedUid, tab)
    }

    fun gotoPage(page: Int) {
        val s = _uiState.value as? UserUiState.Ready ?: return
        if (page < 1) return
        // 8.11 最近主题整份返回、没有分页语义
        if (s.list.tab == UserListTab.RECENT) return
        loadList(loadedUid, s.list.tab, page)
    }

    /**
     * 读签名（B5.3，`AccountApi.getSignature`）。
     *
     * 写入（2.4 / `setSignature`）不在本 VM：用户中心签名 tab 的「编辑签名」走
     * `viewmodel\SignatureEditViewModel`（写入 + 回读 + 缓存延迟提示），本类只负责读与展示。
     * 读失败时回落概要 `sign` 字段，避免签名页整片空白。
     */
    private fun loadSignature(uid: Long) {
        val api = accountApi ?: return
        viewModelScope.launch {
            val raw = runCatching { api.getSignature(uid) }.getOrNull()
            val cur = _uiState.value as? UserUiState.Ready ?: return@launch
            val fallback = raw?.takeIf { it.isNotBlank() } ?: cur.user.sign
            _uiState.value = cur.copy(signature = fallback)
        }
    }

    /**
     * 读 IP 属地快照（B5.4）。Store 内部命中缓存时不打网络请求；查不到 / 未装配 → 空记录。
     */
    private fun loadIpLocation(uid: Long) {
        val lookup = ipLocation ?: return
        viewModelScope.launch {
            val location = runCatching { lookup.lookup(uid) }.getOrNull()
            val cur = _uiState.value as? UserUiState.Ready ?: return@launch
            val records = location?.takeIf { it.isNotBlank() }
                ?.let { listOf(IpLocationRecord(it, System.currentTimeMillis() / 1000)) }
                ?: emptyList()
            _uiState.value = cur.copy(ipRecords = records)
        }
    }

    private fun loadList(uid: Long, tab: UserListTab, page: Int = 1) {
        val s = _uiState.value as? UserUiState.Ready ?: return
        _uiState.value = s.copy(
            list = s.list.copy(tab = tab, page = page, loading = true, error = null),
        )
        viewModelScope.launch {
            runCatching {
                when (tab) {
                    UserListTab.TOPICS -> repo.topics(uid, page)
                    UserListTab.REPLIES -> repo.replies(uid, page)
                    // 8.11 最近主题整份返回（服务端 `page` 无效），包成单页喂给同一套渲染
                    UserListTab.RECENT -> {
                        val items = repo.recentTopics(uid)
                        TopicListPage(
                            items = items,
                            totalRows = items.size,
                            rowsPage = items.size,
                            page = 1,
                            rawRowCount = items.size,
                        )
                    }
                }
            }
                .onSuccess { page_ ->
                    val cur = _uiState.value as? UserUiState.Ready ?: return@launch
                    _uiState.value = cur.copy(
                        list = cur.list.copy(
                            page = page_.page,
                            items = page_.items,
                            hasNext = tab != UserListTab.RECENT && page_.rawRowCount > 0,
                            hasPrev = tab != UserListTab.RECENT && page_.page > 1,
                            loading = false,
                        ),
                    )
                }
                .onFailure { e ->
                    val cur = _uiState.value as? UserUiState.Ready ?: return@launch
                    _uiState.value = cur.copy(
                        list = cur.list.copy(loading = false, error = e.userMessage()),
                    )
                }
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
