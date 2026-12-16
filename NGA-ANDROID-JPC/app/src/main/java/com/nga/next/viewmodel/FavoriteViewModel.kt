package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.FavoriteRepository
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.FavoriteFolder
import com.nga.webapi.model.FavoriteFolderGroup
import com.nga.webapi.model.TopicListPage
import com.nga.webapi.model.TopicSummary
import com.nga.webapi.model.filterByGroup
import com.nga.webapi.model.folderGroup
import com.nga.webapi.model.folderGroups
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 收藏夹两态：夹列表 ↔ 夹内列表（页内切换，不占路由）。 */
sealed interface FavoriteUiState {
    data object LoadingFolders : FavoriteUiState
    data class FolderList(
        val folders: List<FavoriteFolder>,
        val hasMore: Boolean = false,
        /** 夹列表当前筛选分组（B3.6 分组 tab）；夹内主题分页不随分组切换重置。 */
        val selectedGroup: FavoriteFolderGroup = FavoriteFolderGroup.ALL,
    ) : FavoriteUiState

    data class LoadingTopics(val folder: FavoriteFolder) : FavoriteUiState
    data class TopicList(
        val folder: FavoriteFolder,
        val page: Int,
        val items: List<TopicSummary>,
        val hasNext: Boolean,
        val hasPrev: Boolean,
        /** 服务端置空的页（page 超出深度）。 */
        val isEmptyPage: Boolean = false,
    ) : FavoriteUiState

    data class Error(val message: String, val needLogin: Boolean) : FavoriteUiState
}

/**
 * 收藏夹只读 VM（10.1/10.2）：夹列表加载 + 夹内显式翻页（与主题列表同一套交互口径）。
 *
 * B3.6：夹列表按 `type` 位分组 tab（全部 / 默认 / 公开 / 私密，分组口径见
 * [FavoriteFolderGroup]）；分组只筛选夹列表，夹内主题分页沿用现有 `favorTopics` 链路，
 * 切分组不翻页、不丢当前夹内状态。
 */
class FavoriteViewModel(private val repo: FavoriteRepository) : ViewModel() {

    private val _uiState = MutableStateFlow<FavoriteUiState>(FavoriteUiState.LoadingFolders)
    val uiState: StateFlow<FavoriteUiState> = _uiState.asStateFlow()

    init {
        loadFolders()
    }

    fun loadFolders() {
        // 进入 LoadingFolders 前先记下上次分组：重载后保留仍存在的组，已空（夹被删 / 改位）回落全部。
        val retainedGroup = (_uiState.value as? FavoriteUiState.FolderList)?.selectedGroup
        _uiState.value = FavoriteUiState.LoadingFolders
        viewModelScope.launch {
            runCatching { repo.folders() }
                .onSuccess { page ->
                    if (page.folders.isEmpty()) {
                        _uiState.value = FavoriteUiState.Error("还没有收藏夹或尚未登录", needLogin = false)
                    } else {
                        val group = retainedGroup?.takeIf { candidate ->
                            page.folders.any { it.folderGroup() == candidate }
                        }
                        _uiState.value = FavoriteUiState.FolderList(
                            folders = page.folders,
                            hasMore = page.hasMore,
                            selectedGroup = group ?: FavoriteFolderGroup.ALL,
                        )
                    }
                }
                .onFailure { _uiState.value = it.toFavoriteError() }
        }
    }

    /**
     * 切换夹列表分组 tab。目标组没有夹时不切（纯筛选态，不发请求、不动夹内分页）。
     */
    fun selectGroup(group: FavoriteFolderGroup) {
        val current = _uiState.value as? FavoriteUiState.FolderList ?: return
        if (current.selectedGroup == group) return
        if (current.folders.none { it.folderGroup() == group }) return
        _uiState.value = current.copy(selectedGroup = group)
    }

    /** 当前夹列表可见的分组 tab（纯函数，便于单测）。 */
    val visibleGroups: List<FavoriteFolderGroup>
        get() = ((_uiState.value as? FavoriteUiState.FolderList)?.folders ?: emptyList()).folderGroups()

    /** 按当前分组筛出的夹（夹列表渲染用；夹内分页不经过这里）。 */
    val filteredFolders: List<FavoriteFolder>
        get() {
            val current = _uiState.value as? FavoriteUiState.FolderList ?: return emptyList()
            return current.folders.filterByGroup(current.selectedGroup)
        }

    fun openFolder(folder: FavoriteFolder) {
        _uiState.value = FavoriteUiState.LoadingTopics(folder)
        viewModelScope.launch {
            runCatching { repo.topics(folder.id, page = 1) }
                .onSuccess { _uiState.value = it.toTopicList(folder) }
                .onFailure { _uiState.value = it.toFavoriteError() }
        }
    }

    fun gotoPage(folder: FavoriteFolder, page: Int) {
        if (page < 1) return
        _uiState.value = FavoriteUiState.LoadingTopics(folder)
        viewModelScope.launch {
            runCatching { repo.topics(folder.id, page) }
                .onSuccess { _uiState.value = it.toTopicList(folder) }
                .onFailure { _uiState.value = it.toFavoriteError() }
        }
    }

    // ---- 写操作（10.4–10.6）：成功后统一重载当前视图，界面只负责提示 ----

    /** 取消一条收藏（夹内列表）：`key` 由行自己算（`TopicSummary.favorRowKey`）。 */
    fun removeFavorite(folder: FavoriteFolder, key: String, page: Int, onDone: (String) -> Unit = {}) {
        viewModelScope.launch {
            runCatching { repo.remove(folder.id, listOf(key), page) }
                .onSuccess { msg ->
                    onDone(msg)
                    gotoPage(folder.copy(length = (folder.length - 1).coerceAtLeast(0)), page)
                }
                .onFailure { onDone(it.userMessage("取消收藏失败")) }
        }
    }

    /** 改夹（10.5）：`opt` 位掩码 1=公开、2=默认；改名传 `name`。 */
    fun modifyFolder(
        folder: FavoriteFolder,
        name: String = "",
        opt: Int = folder.optValue,
        onDone: (String) -> Unit = {},
    ) {
        viewModelScope.launch {
            runCatching { repo.modifyFolder(folder.id, name, opt) }
                .onSuccess { msg ->
                    onDone(msg)
                    loadFolders()
                }
                .onFailure { onDone(it.userMessage("修改收藏夹失败")) }
        }
    }

    /** 删除夹（10.6）：不可逆，调用方先弹确认。 */
    fun deleteFolder(folder: FavoriteFolder, onDone: (String) -> Unit = {}) {
        viewModelScope.launch {
            runCatching { repo.deleteFolder(folder.id) }
                .onSuccess { msg ->
                    onDone(msg)
                    loadFolders()
                }
                .onFailure { onDone(it.userMessage("删除收藏夹失败")) }
        }
    }

    private fun TopicListPage.toTopicList(folder: FavoriteFolder) =
        FavoriteUiState.TopicList(
            folder = folder,
            page = page,
            items = items,
            hasNext = rawRowCount > 0,
            hasPrev = page > 1,
            isEmptyPage = rawRowCount == 0,
        )

    private fun Throwable.toFavoriteError(): FavoriteUiState.Error = when (this) {
        is NgaApiException.NotLoggedIn ->
            FavoriteUiState.Error("收藏夹需要登录后查看", needLogin = true)
        else ->
            FavoriteUiState.Error(userMessage(), needLogin = false)
    }
}
