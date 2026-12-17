package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.FavoriteRepository
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.FavoriteFolder
import com.nga.webapi.model.TopicListPage
import com.nga.webapi.model.TopicSummary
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
        /** 夹内总数与每页容量：仅用于右下页码 chip 展示与跳页夹值，末页仍以 [hasNext] 为准。 */
        val totalRows: Int = 0,
        val rowsPage: Int = 0,
    ) : FavoriteUiState {
        val totalPages: Int
            get() {
                if (rowsPage <= 0 || totalRows <= 0) return page.coerceAtLeast(1)
                val estimate = (totalRows + rowsPage - 1) / rowsPage
                return estimate.coerceAtLeast(page.coerceAtLeast(1))
            }
    }

    data class Error(val message: String, val needLogin: Boolean) : FavoriteUiState
}

/**
 * 收藏夹只读 VM（10.1/10.2）：夹列表加载 + 夹内显式翻页（与主题列表同一套交互口径：
 * 页脚上一页/下一页 + 右下浮动刷新/页码 chip + 跳页弹窗，换页回顶）。
 */
class FavoriteViewModel(
    private val repo: FavoriteRepository,
    /** 收藏同步动作（3.5）；未装配时空实现，既有单测构造调用保持兼容。 */
    private val favorSync: suspend () -> String = { "" },
) : ViewModel() {

    private val _uiState = MutableStateFlow<FavoriteUiState>(FavoriteUiState.LoadingFolders)
    val uiState: StateFlow<FavoriteUiState> = _uiState.asStateFlow()

    /** 收藏同步进行中（3.5）：防重复点击，按钮禁用。 */
    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()

    /** 同步结果一次性消息（成功 / 失败）；UI 收到后 [consumeSyncMessage] 清空。 */
    private val _syncMessage = MutableStateFlow<String?>(null)
    val syncMessage: StateFlow<String?> = _syncMessage.asStateFlow()

    init {
        loadFolders()
    }

    fun loadFolders() {
        _uiState.value = FavoriteUiState.LoadingFolders
        viewModelScope.launch {
            runCatching { repo.folders() }
                .onSuccess { page ->
                    if (page.folders.isEmpty()) {
                        _uiState.value = FavoriteUiState.Error("还没有收藏夹或尚未登录", needLogin = false)
                    } else {
                        _uiState.value = FavoriteUiState.FolderList(
                            folders = page.folders,
                            hasMore = page.hasMore,
                        )
                    }
                }
                .onFailure { _uiState.value = it.toFavoriteError() }
        }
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

    /**
     * 同步收藏夹（3.5）：以服务端为准对齐本地收藏；进行中忽略重复点击，成功后重载夹列表。
     * 失败只给提示，不动当前视图（与 10.4–10.6 写操作口径一致）。
     */
    fun syncFavorites() {
        if (_syncing.value) return
        _syncing.value = true
        _syncMessage.value = null
        viewModelScope.launch {
            runCatching { favorSync() }
                .onSuccess { msg ->
                    _syncMessage.value = msg.ifBlank { "收藏已同步" }
                    loadFolders()
                }
                .onFailure { _syncMessage.value = it.userMessage("同步收藏失败") }
            _syncing.value = false
        }
    }

    /** 消费一次性同步消息（Snackbar 展示后调用）。 */
    fun consumeSyncMessage() {
        _syncMessage.value = null
    }

    private fun TopicListPage.toTopicList(folder: FavoriteFolder) =
        FavoriteUiState.TopicList(
            folder = folder,
            page = page,
            items = items,
            hasNext = rawRowCount > 0,
            hasPrev = page > 1,
            isEmptyPage = rawRowCount == 0,
            totalRows = totalRows,
            rowsPage = rowsPage,
        )

    private fun Throwable.toFavoriteError(): FavoriteUiState.Error = when (this) {
        is NgaApiException.NotLoggedIn ->
            FavoriteUiState.Error("收藏夹需要登录后查看", needLogin = true)
        else ->
            FavoriteUiState.Error(userMessage(), needLogin = false)
    }
}
