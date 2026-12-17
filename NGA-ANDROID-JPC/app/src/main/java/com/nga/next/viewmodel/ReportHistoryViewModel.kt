package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.ReportHistoryRecord
import com.nga.next.data.ReportHistoryRepository
import com.nga.next.data.matchesReportHistory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 举报记录页状态（A10 / B1.7）。
 *
 * @property loading 是否正在加载本地记录
 * @property entries 全部本地举报记录（按时间倒序；未按关键字过滤）
 * @property query 当前搜索关键字（用户名 / 标题 / 正文 / 理由）
 * @property error 可读错误文案；null = 无错误
 */
data class ReportHistoryUiState(
    val loading: Boolean = false,
    val entries: List<ReportHistoryRecord> = emptyList(),
    val query: String = "",
    val error: String? = null,
) {
    /** 按当前关键字过滤后的列表（大小写不敏感，命中用户名 / 标题 / 正文 / 理由任一）。 */
    val filteredEntries: List<ReportHistoryRecord>
        get() = entries.filter { matchesReportHistory(it, query) }

    /** 过滤后列表是否为空（空态文案以此为准）。 */
    val empty: Boolean get() = filteredEntries.isEmpty()
}

/**
 * 举报记录 VM：本地仓库只读列表 + 关键字过滤 + 单条删除 + 清空全部。
 *
 * 所有仓库异常都在 VM 内吞成可读文案落到 [ReportHistoryUiState.error]，不向上抛；
 * 写操作成功后刷新列表，失败保留现有列表并在 `error` 里提示。
 * 清空整份记录必须由 UI 二次确认后调 [clearAll]，VM 自身不弹确认框。
 */
class ReportHistoryViewModel(
    private val repo: ReportHistoryRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ReportHistoryUiState())
    val uiState: StateFlow<ReportHistoryUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    /** 重新从本地库加载记录。 */
    fun refresh() {
        _uiState.value = _uiState.value.copy(loading = true, error = null)
        viewModelScope.launch {
            runCatching { repo.list() }
                .onSuccess { entries ->
                    _uiState.value = _uiState.value.copy(loading = false, entries = entries, error = null)
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        loading = false,
                        error = it.userMessage("加载举报记录失败"),
                    )
                }
        }
    }

    /** 更新搜索关键字；过滤在 [ReportHistoryUiState.filteredEntries] 内纯逻辑完成。 */
    fun setQuery(query: String) {
        _uiState.value = _uiState.value.copy(query = query)
    }

    /** 落一条举报记录；不去重，成功后刷新列表。 */
    fun record(entry: ReportHistoryRecord) {
        viewModelScope.launch {
            runCatching { repo.record(entry) }
                .onSuccess { refresh() }
                .onFailure {
                    _uiState.value = _uiState.value.copy(error = it.userMessage("记录举报失败"))
                }
        }
    }

    /** 单条删除；成功后刷新列表。 */
    fun remove(id: Long) {
        viewModelScope.launch {
            runCatching { repo.delete(id) }
                .onSuccess { refresh() }
                .onFailure {
                    _uiState.value = _uiState.value.copy(error = it.userMessage("删除举报记录失败"))
                }
        }
    }

    /** 清空全部记录（UI 已二次确认）。 */
    fun clearAll() {
        viewModelScope.launch {
            runCatching { repo.clear() }
                .onSuccess { _uiState.value = ReportHistoryUiState(entries = emptyList()) }
                .onFailure {
                    _uiState.value = _uiState.value.copy(error = it.userMessage("清空举报记录失败"))
                }
        }
    }
}
