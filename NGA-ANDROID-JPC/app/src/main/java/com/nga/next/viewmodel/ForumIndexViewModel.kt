package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.ForumIndexRepository
import com.nga.webapi.model.ForumGroup
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 首页版面索引四态（开发计划 §4.1）。 */
sealed interface ForumIndexUiState {
    data object Loading : ForumIndexUiState
    data class Success(val groups: List<ForumGroup>, val refreshing: Boolean = false) : ForumIndexUiState
    data class Error(val message: String, val needLogin: Boolean = false) : ForumIndexUiState
}

/**
 * 首页版面索引（D21）。
 *
 * 与列表页一致：**每次进入只取一次**，不做无限滚动；刷新是显式的（D20），
 * `refresh()` 带 `force = true` 跳缓存。
 */
class ForumIndexViewModel(private val repository: ForumIndexRepository) : ViewModel() {

    private val _uiState = MutableStateFlow<ForumIndexUiState>(ForumIndexUiState.Loading)
    val uiState: StateFlow<ForumIndexUiState> = _uiState.asStateFlow()

    init {
        load()
    }

    fun load(force: Boolean = false) {
        val current = _uiState.value
        _uiState.value = if (current is ForumIndexUiState.Success) {
            current.copy(refreshing = true)
        } else {
            ForumIndexUiState.Loading
        }
        viewModelScope.launch {
            runCatching { repository.load(force) }
                .onSuccess { groups ->
                    _uiState.value = if (groups.isEmpty()) {
                        ForumIndexUiState.Error("版面索引为空")
                    } else {
                        ForumIndexUiState.Success(groups)
                    }
                }
                .onFailure { e ->
                    // 有旧数据时不要把整页打成错误态，保留列表并让调用方看得到失败原因
                    val message = e.message ?: "版面索引加载失败"
                    val needLogin = message.contains("未登录") || message.contains("403")
                    _uiState.value = current.takeIf { it is ForumIndexUiState.Success }
                        ?.let { ForumIndexUiState.Success((it as ForumIndexUiState.Success).groups) }
                        ?: ForumIndexUiState.Error(message, needLogin)
                }
        }
    }

    fun refresh() = load(force = true)
}
