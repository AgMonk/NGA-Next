package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.UserRepository
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.TopicListPage
import com.nga.webapi.model.TopicSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 用户主题 / 回复列表页的三个 tab（8.9 主题 / 8.17 回复 / 8.11 最近主题）。 */
enum class UserPostTab { TOPICS, REPLIES, RECENT }

/**
 * 「TA 的主题 / 回复 / 最近主题」独立列表页状态（tab + 显式翻页 + 三态）。
 *
 * 形态对齐原用户中心内嵌的 `UserListState`，但**独立成类**：2026-12-15 用户口径
 * 「不要在用户中心查用户发布的主题/回复，用专门路由查询」——列表搬进
 * `routes/UserPostListScreen.kt` 后，用户中心只剩概要与入口，两者不再共享状态机。
 */
data class UserPostListState(
    val tab: UserPostTab = UserPostTab.TOPICS,
    val page: Int = 1,
    val items: List<TopicSummary> = emptyList(),
    val hasPrev: Boolean = false,
    val hasNext: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
    /**
     * 限定版面号（7.17「本版回复 / 本版主题」）；null = 全站发言。
     *
     * 仅回复 / 主题检索透传给仓库；最近主题整份返回，不携带范围。
     */
    val forumId: Long? = null,
    /**
     * 错误是否属于「未登录」（`NgaApiException.NotLoggedIn`）。
     *
     * 透出来是为了让列表页能弱化红色、给「去登录」口径，与用户中心概要、
     * [FollowUiState.Error] 同一套处理方式。
     */
    val needLogin: Boolean = false,
)

/**
 * 用户主题 / 回复 / 最近主题列表 VM（8.9 / 8.17 / 8.11）：tab 切换即加载，非最近主题显式翻页。
 *
 * 数据源只用 [UserRepository] 的三个只读方法（`topics` / `replies` / `recentTopics`），
 * 不碰 ucp 概要，所以打开列表页不会再占一次 `ucp` 限流窗口。
 *
 * 首次加载由宿主页的 `LaunchedEffect` 调 [load] 触发（与 `UserViewModel` 在
 * `UserScreen` 里由 `LaunchedEffect(uid)` 驱动的写法一致），VM 不在 `init` 里自己发请求。
 */
class UserPostListViewModel(
    private val repo: UserRepository,
    uid: Long,
    initialTab: UserPostTab = UserPostTab.TOPICS,
    /** 7.17 限定版面号；null = 全站发言（TA 的主题 / 回复 / 最近主题原口径）。 */
    private val forumId: Long? = null,
) : ViewModel() {

    /** 初始即 `loading = true`：宿主页的 `LaunchedEffect` 会立刻调 [load]，避免先闪一帧空态。 */
    private val _uiState = MutableStateFlow(
        UserPostListState(tab = initialTab, forumId = forumId, loading = true),
    )
    val uiState: StateFlow<UserPostListState> = _uiState.asStateFlow()

    /** 当前查看的 uid（[load] 可换人，翻页 / 重试沿用）。 */
    private var currentUid: Long = uid

    /** 当前限定版面（[load] 可换范围，翻页 / 重试沿用）；null = 全站。 */
    private var currentForumId: Long? = forumId

    /**
     * 入口 / 回退进入：同实例回退时（VM 由 Activity 的 ViewModelStore 持有），已有同 uid + 同 tab
     * 的列表就复用当前列表与页码，不重拉、不闪一屏 spinner、也不打回第 1 页。
     * 显式翻页走 [load]（带目标页码），不要走这里。
     */
    fun enter(uid: Long, tab: UserPostTab, forumId: Long? = currentForumId) {
        val cur = _uiState.value
        if (currentUid == uid && cur.tab == tab && cur.forumId == forumId &&
            cur.items.isNotEmpty() && cur.error == null
        ) {
            return
        }
        currentUid = uid
        currentForumId = forumId
        fetch(tab, page = 1)
    }

    /**
     * 显式翻页：[tab] 由宿主按入口决定（主题 / 回复 / 最近主题），[page] 为目标页码。
     * 同 uid + 同 tab + 同页码 + 同版面且已有行时不重复请求。
     */
    fun load(uid: Long, tab: UserPostTab, page: Int = 1, forumId: Long? = currentForumId) {
        val cur = _uiState.value
        if (currentUid == uid && cur.tab == tab && cur.page == page && cur.forumId == forumId &&
            cur.items.isNotEmpty() && cur.error == null
        ) {
            return
        }
        currentUid = uid
        currentForumId = forumId
        fetch(tab, page)
    }

    /** tab 切换：同一 tab 不重复请求（当前 tab 要刷新走 [retry]），换 tab 一律回第 1 页。 */
    fun switchTab(tab: UserPostTab) {
        if (_uiState.value.tab == tab) return
        fetch(tab, page = 1)
    }

    /** 错误重试 / 顶栏刷新：重取当前 tab 的当前页。 */
    fun retry() {
        fetch(_uiState.value.tab, _uiState.value.page)
    }

    /**
     * 拉一页。
     *
     * 每次请求都把状态整份重置（`items` 清空）——tab 或页码变了还留着上一份行，
     * 会让新标题下面短暂显示别的 tab 的内容（8.11 最近主题整份返回时尤其明显）。
     *
     * 回声防抖：请求返回时若 tab / page 已被换掉（连点翻页、tab 来回切），旧请求直接丢弃，
     * 不覆盖新状态。
     */
    private fun fetch(tab: UserPostTab, page: Int) {
        if (page < 1) return
        _uiState.value = UserPostListState(
            tab = tab,
            page = page,
            forumId = currentForumId,
            loading = true,
        )

        viewModelScope.launch {
            runCatching {
                when (tab) {
                    UserPostTab.TOPICS -> repo.topics(currentUid, page, currentForumId)
                    UserPostTab.REPLIES -> repo.replies(currentUid, page, currentForumId)
                    // 8.11 最近主题整份返回（服务端 `page` 无效），包成单页喂给同一套渲染
                    UserPostTab.RECENT -> {
                        val items = repo.recentTopics(currentUid)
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
                .onSuccess { data ->
                    if (!stillCurrent(tab, page)) return@onSuccess
                    _uiState.value = UserPostListState(
                        tab = tab,
                        page = data.page,
                        items = data.items,
                        forumId = currentForumId,
                        // 整份返回的最近主题没有翻页语义，别给「下一页」
                        hasPrev = tab != UserPostTab.RECENT && data.page > 1,
                        hasNext = tab != UserPostTab.RECENT && data.rawRowCount > 0,
                        loading = false,
                    )
                }
                .onFailure { e ->
                    if (!stillCurrent(tab, page)) return@onFailure
                    _uiState.value = UserPostListState(
                        tab = tab,
                        page = page,
                        forumId = currentForumId,
                        loading = false,
                        error = e.toPostMessage(),
                        needLogin = e is NgaApiException.NotLoggedIn,
                    )
                }
        }
    }

    private fun stillCurrent(tab: UserPostTab, page: Int): Boolean {
        val cur = _uiState.value
        return cur.tab == tab && cur.page == page && cur.forumId == currentForumId
    }

    /** 错误文案口径照抄 [UserViewModel]：未登录取 `detail`（兜底「未登录」），其余走 [userMessage]。 */
    private fun Throwable.toPostMessage(): String =
        if (this is NgaApiException.NotLoggedIn) detail ?: "未登录" else userMessage()
}