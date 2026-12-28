package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.ReplyHistoryLogEntry
import com.nga.next.data.ReplyHistoryRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ReplyHistoryLogsUiState(
    val taskTitle: String = "",
    val logs: List<ReplyHistoryLogEntry> = emptyList(),
    val filter: ReplyHistoryLogFilter = ReplyHistoryLogFilter(),
)

/** 任务日志独立路由 VM：实时收集某任务的日志，筛选条件由顶栏弹窗更新。 */
class ReplyHistoryLogsViewModel(
    private val repo: ReplyHistoryRepository,
    private val taskId: Long,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ReplyHistoryLogsUiState())
    val uiState: StateFlow<ReplyHistoryLogsUiState> = _uiState.asStateFlow()

    private var logsJob: Job? = null

    init {
        observeTaskTitle()
        collectLogs(ReplyHistoryLogFilter())
    }

    fun applyFilter(filter: ReplyHistoryLogFilter) {
        _uiState.update { it.copy(filter = filter) }
        collectLogs(filter)
    }

    private fun observeTaskTitle() {
        viewModelScope.launch {
            repo.observeTasks().collect { tasks ->
                val task = tasks.firstOrNull { it.id == taskId }
                val title = task?.title?.ifBlank { null } ?: "主题 #${task?.topicId ?: taskId}"
                _uiState.update { it.copy(taskTitle = title) }
            }
        }
    }

    private fun collectLogs(filter: ReplyHistoryLogFilter) {
        logsJob?.cancel()
        val page = filter.page.trim().toIntOrNull()?.coerceAtLeast(0) ?: 0
        logsJob = viewModelScope.launch {
            repo.observeLogs(
                taskId = taskId,
                result = filter.result,
                page = page,
                keyword = filter.keyword.trim(),
            ).collect { logs ->
                _uiState.update { it.copy(logs = logs) }
            }
        }
    }
}