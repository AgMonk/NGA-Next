package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.TopicBookmarkEntry
import com.nga.next.data.TopicBookmarkRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 楼层书签状态（分包 B）。
 *
 * @param loading 是否正在拉取列表
 * @param entries 书签列表（按收藏时间倒序）
 * @param error 可读错误文案；null = 无错误
 */
data class TopicBookmarkUiState(
    val loading: Boolean = false,
    val entries: List<TopicBookmarkEntry> = emptyList(),
    val error: String? = null,
) {
    /** 列表是否为空（空态文案以此为准）。 */
    val empty: Boolean get() = entries.isEmpty()
}

/**
 * 楼层书签 VM：本地仓库只读列表 + 收藏 + 单条删除 + 清空。
 *
 * 所有仓库异常都在 VM 内吞成可读文案落到 [TopicBookmarkUiState.error]，不向上抛；
 * 写操作成功后刷新列表，失败保留现有列表并在 `error` 里提示。
 * 构造器注入仓库便于 JVM 单测用假实现。
 */
class TopicBookmarkViewModel(private val repo: TopicBookmarkRepository) : ViewModel() {

    private val _uiState = MutableStateFlow(TopicBookmarkUiState())
    val uiState: StateFlow<TopicBookmarkUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    /** 重新拉取书签列表。 */
    fun refresh() {
        _uiState.value = _uiState.value.copy(loading = true, error = null)
        viewModelScope.launch {
            runCatching { repo.list() }
                .onSuccess { entries ->
                    _uiState.value = TopicBookmarkUiState(loading = false, entries = entries)
                }
                .onFailure {
                    _uiState.value = TopicBookmarkUiState(
                        loading = false,
                        error = it.userMessage("加载书签失败"),
                    )
                }
        }
    }

    /** 收藏一个楼层；成功后刷新列表。 */
    fun add(
        tid: Long,
        pid: Long,
        lou: Int,
        page: Int,
        title: String,
        summary: String,
    ) {
        viewModelScope.launch {
            runCatching { repo.add(tid, pid, lou, page, title, summary) }
                .onSuccess { refresh() }
                .onFailure {
                    _uiState.value = _uiState.value.copy(error = it.userMessage("添加书签失败"))
                }
        }
    }

    /** 单条删除；成功后刷新列表。 */
    fun remove(tid: Long, pid: Long) {
        viewModelScope.launch {
            runCatching { repo.remove(tid, pid) }
                .onSuccess { refresh() }
                .onFailure {
                    _uiState.value = _uiState.value.copy(error = it.userMessage("删除书签失败"))
                }
        }
    }

    /** 清空全部书签。 */
    fun clearAll() {
        viewModelScope.launch {
            runCatching { repo.clear() }
                .onSuccess { _uiState.value = TopicBookmarkUiState(entries = emptyList()) }
                .onFailure {
                    _uiState.value = _uiState.value.copy(error = it.userMessage("清空书签失败"))
                }
        }
    }
}
