package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.FollowRepository
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.FollowDynamic
import com.nga.webapi.model.FollowUser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** /follows 页的两个 tab（10.8）。 */
enum class FollowTab { LIST, DYNAMICS }

sealed interface FollowUiState {
    data object Loading : FollowUiState

    /** 关注列表（可取关）；`hasMore=false` 即到底（服务端不回总页数）。 */
    data class FollowList(
        val page: Int,
        val items: List<FollowUser>,
        val hasMore: Boolean,
        val hasPrev: Boolean,
    ) : FollowUiState

    /** 关注动态（显式翻页；总页数服务端给）。 */
    data class FollowDynamics(
        val page: Int,
        val totalPages: Int,
        val items: List<FollowDynamic>,
        val hasNext: Boolean,
        val hasPrev: Boolean,
    ) : FollowUiState

    data class Error(val message: String, val needLogin: Boolean = false) : FollowUiState
}

/**
 * /follows VM（10.8）：两 tab 显式翻页，不做滚到底自动续页；
 * 取关成功后重取当前页（列表即时反映「最新关注在前」，§9.41 ②）。
 */
class FollowViewModel(private val repo: FollowRepository) : ViewModel() {

    private val _uiState = MutableStateFlow<FollowUiState>(FollowUiState.Loading)
    val uiState: StateFlow<FollowUiState> = _uiState.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private var unfollowing: Long? = null

    init {
        load(FollowTab.LIST, 1)
    }

    fun switchTab(tab: FollowTab) {
        val cur = _uiState.value
        val already = when (tab) {
            FollowTab.LIST -> cur is FollowUiState.FollowList
            FollowTab.DYNAMICS -> cur is FollowUiState.FollowDynamics
        }
        if (!already) load(tab, 1)
    }

    fun gotoPage(tab: FollowTab, page: Int) {
        if (page < 1) return
        load(tab, page)
    }

    /** 取关（关注列表行内）：成功后重取当前页。 */
    fun unfollow(uid: Long, page: Int) {
        if (unfollowing != null) return
        unfollowing = uid
        _message.value = "正在取消关注…"
        viewModelScope.launch {
            runCatching { repo.toggleFollow(uid, follow = false) }
                .onSuccess {
                    _message.value = "已取消关注"
                    load(FollowTab.LIST, page)
                }
                .onFailure { _message.value = it.userMessage() }
            unfollowing = null
        }
    }

    fun consumeMessage() {
        _message.value = null
    }

    private fun load(tab: FollowTab, page: Int) {
        _uiState.value = FollowUiState.Loading
        viewModelScope.launch {
            runCatching {
                if (tab == FollowTab.LIST) {
                    val p = repo.followList(page)
                    FollowUiState.FollowList(
                        page = p.page,
                        items = p.items,
                        hasMore = p.hasMore,
                        hasPrev = p.page > 1,
                    )
                } else {
                    val p = repo.pushList(page)
                    FollowUiState.FollowDynamics(
                        page = p.page,
                        totalPages = p.totalPages,
                        items = p.items,
                        hasNext = p.page < p.totalPages,
                        hasPrev = p.page > 1,
                    )
                }
            }
                .onSuccess { _uiState.value = it }
                .onFailure { _uiState.value = it.toFollowError() }
        }
    }

    private fun Throwable.toFollowError(): FollowUiState.Error = when (this) {
        is NgaApiException.NotLoggedIn -> FollowUiState.Error(detail ?: "未登录", needLogin = true)
        is NgaApiException -> FollowUiState.Error(userMessage())
        else -> FollowUiState.Error(userMessage())
    }
}
