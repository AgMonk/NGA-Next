package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.FavoriteRepository
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.FavoriteFolder
import com.nga.webapi.model.TopicSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 用户收藏夹（8.10，只读）：看**别人**的公开夹。
 *
 * 与自己的收藏夹（[FavoriteViewModel]）分开：这条路径没有任何写操作——长按菜单、取消收藏、
 * 改夹全部不出现，避免"能点但服务端拒绝"的假入口。
 */
sealed interface UserFavorUiState {
    data object Loading : UserFavorUiState

    data class Folders(
        val items: List<FavoriteFolder> = emptyList(),
        val loading: Boolean = false,
        val error: String? = null,
    ) : UserFavorUiState

    data class Topics(
        val folder: FavoriteFolder,
        val page: Int = 1,
        val items: List<TopicSummary> = emptyList(),
        val hasPrev: Boolean = false,
        val hasNext: Boolean = false,
        val loading: Boolean = false,
        val error: String? = null,
    ) : UserFavorUiState

    data class Error(val message: String, val needLogin: Boolean = false) : UserFavorUiState
}

class UserFavorViewModel(private val repo: FavoriteRepository) : ViewModel() {

    private val _uiState = MutableStateFlow<UserFavorUiState>(UserFavorUiState.Loading)
    val uiState: StateFlow<UserFavorUiState> = _uiState.asStateFlow()

    private var uid: Long = 0
    private var loaded = false

    /** 进入页面即加载夹列表；[force] 用于手动刷新（D20）。 */
    fun load(uid: Long, force: Boolean = false) {
        if (!force && loaded && this.uid == uid) return
        this.uid = uid
        loaded = true
        val cur = _uiState.value
        _uiState.value = if (cur is UserFavorUiState.Folders) {
            cur.copy(loading = true, error = null)
        } else {
            UserFavorUiState.Folders(loading = true)
        }
        viewModelScope.launch {
            runCatching { repo.folders(page = 1, uid = uid) }
                .onSuccess { page ->
                    _uiState.value = UserFavorUiState.Folders(items = page.folders)
                }
                .onFailure { e ->
                    _uiState.value = when (e) {
                        is NgaApiException.NotLoggedIn ->
                            UserFavorUiState.Error(e.detail ?: "未登录", needLogin = true)
                        is NgaApiException ->
                            UserFavorUiState.Folders(error = e.userMessage())
                        else -> UserFavorUiState.Folders(error = e.userMessage())
                    }
                }
        }
    }

    fun openFolder(folder: FavoriteFolder, page: Int = 1) {
        if (uid == 0L) return
        _uiState.value = UserFavorUiState.Topics(folder = folder, page = page, loading = true)
        viewModelScope.launch {
            runCatching { repo.topics(favorId = folder.id, page = page, uid = uid) }
                .onSuccess { page_ ->
                    _uiState.value = UserFavorUiState.Topics(
                        folder = folder,
                        page = page_.page,
                        items = page_.items,
                        hasPrev = page_.page > 1,
                        hasNext = page_.rawRowCount > 0,
                    )
                }
                .onFailure { e ->
                    _uiState.value = UserFavorUiState.Topics(
                        folder = folder,
                        page = page,
                        error = e.userMessage(),
                    )
                }
        }
    }

    fun backToFolders() {
        load(uid, force = true)
    }
}