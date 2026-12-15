package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.FavorForum
import com.nga.webapi.model.FavorGroup
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 社区页「收藏版面」tab 的三态（15.1）；空列表由 UI 出文案，不当错误。 */
sealed interface ForumFavorUiState {
    data object Loading : ForumFavorUiState
    data class Ready(val forums: List<FavorForum>) : ForumFavorUiState
    data class Error(val message: String, val needLogin: Boolean = false) : ForumFavorUiState
}

/**
 * 社区页第一个 tab「收藏版面」（旧 App 的 `MainFavorForumFragment`）。
 *
 * 数据源是 3.4/10.7 的 `nuke.php?__lib=forum_favor2&action=get`：服务端按「数组的数组」
 * 返回分组，App 侧按 `index` 排序后铺平成一行一个版面——旧 App 也只展示一层，不显分组名。
 *
 * `loadFavor` 用函数注入而不是塞 `ForumApi`，单测可以直接喂假数据。
 */
class ForumFavorViewModel(
    private val loadFavor: suspend () -> List<FavorGroup>,
) : ViewModel() {

    private val _uiState = MutableStateFlow<ForumFavorUiState>(ForumFavorUiState.Loading)
    val uiState: StateFlow<ForumFavorUiState> = _uiState.asStateFlow()

    init {
        load()
    }

    fun load() {
        _uiState.value = ForumFavorUiState.Loading
        viewModelScope.launch {
            runCatching { loadFavor() }
                .onSuccess { groups ->
                    _uiState.value = ForumFavorUiState.Ready(
                        groups.sortedBy { it.index }.flatMap { it.forums },
                    )
                }
                .onFailure { e ->
                    val needLogin = e is NgaApiException.NotLoggedIn
                    val message = if (needLogin) {
                        "收藏版面需要登录后查看"
                    } else {
                        e.message ?: "收藏版面加载失败"
                    }
                    _uiState.value = ForumFavorUiState.Error(message, needLogin)
                }
        }
    }
}