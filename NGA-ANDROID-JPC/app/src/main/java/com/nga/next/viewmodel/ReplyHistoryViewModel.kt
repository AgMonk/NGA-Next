package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.ReplyHistoryEntry
import com.nga.next.data.ReplyHistoryFilter
import com.nga.next.data.ReplyHistoryLogEntry
import com.nga.next.data.ReplyHistoryRepository
import com.nga.next.data.ReplyHistoryObservationEntry
import com.nga.next.data.ReplyHistoryTaskEntry
import com.nga.next.database.ReplyHistoryObservationKind
import com.nga.next.database.ReplyHistoryTaskType
import com.nga.next.database.ReplyHistoryTaskStatus
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 日志弹窗的过滤条件（result 空串=不限；page 空串/0=不限；keyword 空=不限）。 */
data class ReplyHistoryLogFilter(
    val result: String = "",
    val page: String = "",
    val keyword: String = "",
)

/**
 * 回复历史页状态（A09 / B1.6）。
 *
 * @param records 历史记录（按条目时间戳倒序）
 * @param tasks 扫描 / 监控任务（随 Room Flow 实时刷新状态）
 * @param observations 被观察的主题和用户
 * @param logs 当前查看的任务日志（随 Flow 实时新增）
 * @param logTaskId 当前查看日志的任务 id；null 表示未打开日志弹窗
 * @param logFilter 日志过滤条件
 * @param filter 记录过滤条件
 * @param message 一次性提示文案；null = 无
 * @param error 可读错误文案；null = 无错误
 */
data class ReplyHistoryUiState(
    val loading: Boolean = false,
    val records: List<ReplyHistoryEntry> = emptyList(),
    val tasks: List<ReplyHistoryTaskEntry> = emptyList(),
    val observations: List<ReplyHistoryObservationEntry> = emptyList(),
    val logs: List<ReplyHistoryLogEntry> = emptyList(),
    val logTaskId: Long? = null,
    val logFilter: ReplyHistoryLogFilter = ReplyHistoryLogFilter(),
    val filter: ReplyHistoryFilter = ReplyHistoryFilter(),
    /** 记录列表当前页大小（每次「加载更多」+ [RECORD_PAGE_SIZE]）。 */
    val recordLimit: Int = 50,
    val message: String? = null,
    val error: String? = null,
) {
    val recordsEmpty: Boolean get() = records.isEmpty()
}

/**
 * 回复历史 VM：本地仓库的记录 / 任务 / 观察（主题与用户） / 日志状态机。
 *
 * 所有仓库异常在 VM 内吞成可读文案落到 [ReplyHistoryUiState.error]，不向上抛；
 * 写操作成功后由 Flow 自动刷新列表。
 */
class ReplyHistoryViewModel(
    private val repo: ReplyHistoryRepository,
    /** 新增任务后若无在跑任务，用于立即触发对应执行链。 */
    private val onTriggerTask: (ReplyHistoryTaskType) -> Unit = {},
) : ViewModel() {

    private val _uiState = MutableStateFlow(ReplyHistoryUiState())
    val uiState: StateFlow<ReplyHistoryUiState> = _uiState.asStateFlow()

    private var recordsJob: Job? = null
    private var logsJob: Job? = null

    init {
        observeTasks()
        observeObservations()
        applyFilter(ReplyHistoryFilter())
    }

    // ------------------------------------------------------------ 记录

    /** 应用过滤条件；记录列表 Flow 重新收集（分页回到第一页）。 */
    fun applyFilter(filter: ReplyHistoryFilter) {
        _uiState.value = _uiState.value.copy(filter = filter, recordLimit = RECORD_PAGE_SIZE)
        collectRecords(filter, RECORD_PAGE_SIZE)
    }

    /** 记录列表加载更多（分页扩大 limit，仍保持实时监听）。 */
    fun loadMoreRecords() {
        val current = _uiState.value
        val nextLimit = current.recordLimit + RECORD_PAGE_SIZE
        _uiState.update { it.copy(recordLimit = nextLimit) }
        collectRecords(current.filter, nextLimit)
    }

    private fun collectRecords(filter: ReplyHistoryFilter, limit: Int) {
        recordsJob?.cancel()
        recordsJob = viewModelScope.launch {
            repo.observeRecords(filter, limit).collect { records ->
                _uiState.update { it.copy(records = records) }
            }
        }
    }

    /** 单条删除；失败在 error 提示。 */
    fun removeRecord(topicId: Long, replyId: Long, itemTimestamp: Long) {
        viewModelScope.launch {
            runCatching { repo.removeRecord(topicId, replyId, itemTimestamp) }
                .onFailure { _uiState.update { s -> s.copy(error = it.userMessage("删除记录失败")) } }
        }
    }

    /** 清空全部记录。 */
    fun clearRecords() {
        viewModelScope.launch {
            runCatching { repo.clearRecords() }
                .onSuccess { _uiState.update { it.copy(records = emptyList()) } }
                .onFailure { _uiState.update { s -> s.copy(error = it.userMessage("清空记录失败")) } }
        }
    }

    // ------------------------------------------------------------ 任务

    /**
     * 新增任务。
     * @param type SCANNER 给起止页；MONITOR 起止页传 0
     */
    fun addTask(
        topicId: Long,
        title: String,
        remark: String,
        type: ReplyHistoryTaskType,
        startPage: Int,
        endPage: Int,
    ) {
        if (topicId <= 0L) {
            _uiState.update { it.copy(error = "主题 ID 不能为空") }
            return
        }
        viewModelScope.launch {
            runCatching {
                repo.addTask(topicId, title, remark, type, startPage, endPage)
                val hasRunning = repo.listTasks().any {
                    it.type == type && it.status == ReplyHistoryTaskStatus.IN_PROCESS
                }
                if (!hasRunning) onTriggerTask(type)
            }
                .onSuccess { _uiState.update { it.copy(message = "任务已创建") } }
                .onFailure { _uiState.update { s -> s.copy(error = it.userMessage("创建任务失败")) } }
        }
    }

    fun editTask(
        id: Long,
        topicId: Long,
        title: String,
        remark: String,
        type: ReplyHistoryTaskType,
        startPage: Int,
        endPage: Int,
    ) {
        if (topicId <= 0L) {
            _uiState.update { it.copy(error = "主题 ID 不能为空") }
            return
        }
        viewModelScope.launch {
            runCatching {
                repo.editTask(id, topicId, title, remark, type, startPage, endPage)
                val hasRunning = repo.listTasks().any {
                    it.id != id && it.type == type && it.status == ReplyHistoryTaskStatus.IN_PROCESS
                }
                if (!hasRunning) onTriggerTask(type)
            }
                .onSuccess { _uiState.update { it.copy(message = "任务已保存并重置") } }
                .onFailure { _uiState.update { s -> s.copy(error = it.userMessage("保存任务失败")) } }
        }
    }

    fun pauseTask(id: Long) {
        viewModelScope.launch {
            runCatching { repo.pauseTask(id) }
                .onFailure { _uiState.update { s -> s.copy(error = it.userMessage("暂停任务失败")) } }
        }
    }

    fun resumeTask(id: Long) {
        viewModelScope.launch {
            runCatching { repo.resumeTask(id) }
                .onFailure { _uiState.update { s -> s.copy(error = it.userMessage("继续任务失败")) } }
        }
    }

    fun deleteTask(id: Long) {
        viewModelScope.launch {
            runCatching { repo.deleteTask(id) }
                .onFailure { _uiState.update { s -> s.copy(error = it.userMessage("删除任务失败")) } }
        }
    }

    /** 查看某任务的日志；再次调用切换目标任务（日志过滤条件重置）。 */
    fun openLogs(taskId: Long) {
        _uiState.update { it.copy(logTaskId = taskId, logFilter = ReplyHistoryLogFilter(), logs = emptyList()) }
        collectLogs(taskId, ReplyHistoryLogFilter())
    }

    /** 更新日志过滤条件并重新收集（保持实时新增）。 */
    fun applyLogFilter(filter: ReplyHistoryLogFilter) {
        val taskId = _uiState.value.logTaskId ?: return
        _uiState.update { it.copy(logFilter = filter) }
        collectLogs(taskId, filter)
    }

    private fun collectLogs(taskId: Long, filter: ReplyHistoryLogFilter) {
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

    fun closeLogs() {
        logsJob?.cancel()
        _uiState.update { it.copy(logs = emptyList(), logTaskId = null) }
    }

    // ------------------------------------------------------------ 主题 / 用户观察

    fun removeObservation(kind: ReplyHistoryObservationKind, targetId: Long) {
        viewModelScope.launch {
            runCatching { repo.removeObservation(kind, targetId) }
                .onFailure { _uiState.update { s -> s.copy(error = it.userMessage("移除观察失败")) } }
        }
    }

    fun consumeMessage() = _uiState.update { it.copy(message = null) }

    fun consumeError() = _uiState.update { it.copy(error = null) }

    // ------------------------------------------------------------ 内部收集

    private fun observeTasks() {
        viewModelScope.launch {
            repo.observeTasks().collect { tasks ->
                _uiState.update { it.copy(tasks = tasks) }
            }
        }
    }

    private fun observeObservations() {
        viewModelScope.launch {
            repo.observeObservations().collect { observations ->
                _uiState.update { it.copy(observations = observations) }
            }
        }
    }

    /** 任务状态展示文案（供 UI 直接取用）。 */
    companion object {
        const val RECORD_PAGE_SIZE: Int = 50

        fun statusLabel(status: ReplyHistoryTaskStatus): String = when (status) {
            ReplyHistoryTaskStatus.PAUSED -> "已暂停"
            ReplyHistoryTaskStatus.IN_PROCESS -> "进行中"
            ReplyHistoryTaskStatus.WAITING -> "排队中"
            ReplyHistoryTaskStatus.COMPLETED -> "已完成"
            ReplyHistoryTaskStatus.ERROR -> "请求错误"
        }
    }
}