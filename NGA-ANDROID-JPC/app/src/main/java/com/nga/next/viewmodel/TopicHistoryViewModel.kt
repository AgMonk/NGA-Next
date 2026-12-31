package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.TopicHistoryEntry
import com.nga.next.data.TopicHistoryRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 主题浏览历史页状态（B1.5 / A11）。
 *
 * @param loading 是否正在拉取列表
 * @param entries 历史记录（按最近阅读时间倒序）
 * @param error 可读错误文案；null = 无错误
 */
data class TopicHistoryUiState(
    val loading: Boolean = false,
    val entries: List<TopicHistoryEntry> = emptyList(),
    val error: String? = null,
) {
    /** 列表是否为空（空态文案以此为准）。 */
    val empty: Boolean get() = entries.isEmpty()
}

/**
 * 主题浏览历史 VM：本地仓库只读列表 + 单条删除 + 清空。
 *
 * 所有仓库异常都在 VM 内吞成可读文案落到 [TopicHistoryUiState.error]，不向上抛；
 * 写操作成功后刷新列表，失败保留现有列表并在 `error` 里提示。
 */
class TopicHistoryViewModel(private val repo: TopicHistoryRepository) : ViewModel() {

    private val _uiState = MutableStateFlow(TopicHistoryUiState())
    val uiState: StateFlow<TopicHistoryUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    /**
     * 重新拉取历史列表。
     *
     * 已经有列表时走**静默刷新**（不置 `loading`）：本页每次回到前台都会 refresh 一次更新
     * 「上次读到第几页」，若置 `loading = true`，页面会先被「加载中」占一帧，`LazyColumn`
     * 随之短暂移出组合，滚动位置就回顶了（点一条主题再返回必然命中）。
     */
    fun refresh() {
        val current = _uiState.value
        val silent = current.entries.isNotEmpty()
        _uiState.value = current.copy(loading = !silent, error = null)
        viewModelScope.launch {
            runCatching { repo.list() }
                .onSuccess { entries ->
                    _uiState.value = TopicHistoryUiState(loading = false, entries = entries)
                }
                .onFailure {
                    val keep = _uiState.value.entries
                    _uiState.value = if (keep.isEmpty()) {
                        TopicHistoryUiState(
                            loading = false,
                            error = it.userMessage("加载浏览记录失败"),
                        )
                    } else {
                        // 静默刷新失败：保留现有列表，不把整页换成错误文案
                        TopicHistoryUiState(loading = false, entries = keep)
                    }
                }
        }
    }

    /** 单条删除；成功后刷新列表。 */
    fun remove(tid: Long) {
        viewModelScope.launch {
            runCatching { repo.remove(tid) }
                .onSuccess { refresh() }
                .onFailure {
                    _uiState.value = _uiState.value.copy(error = it.userMessage("删除浏览记录失败"))
                }
        }
    }

    /** 清空全部历史。 */
    fun clearAll() {
        viewModelScope.launch {
            runCatching { repo.clear() }
                .onSuccess { _uiState.value = TopicHistoryUiState(entries = emptyList()) }
                .onFailure {
                    _uiState.value = _uiState.value.copy(error = it.userMessage("清空浏览记录失败"))
                }
        }
    }
}
