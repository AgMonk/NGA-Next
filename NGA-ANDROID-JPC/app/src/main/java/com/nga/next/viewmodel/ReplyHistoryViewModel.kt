package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.ReplyHistoryEntry
import com.nga.next.data.ReplyHistoryFilter
import com.nga.next.data.ReplyHistoryLogEntry
import com.nga.next.data.ReplyHistoryRepository
import com.nga.next.data.ReplyHistoryTaskEntry
import com.nga.next.database.ReplyHistoryTaskType
import com.nga.next.data.ReplyHistoryTopicEntry
import com.nga.next.data.ReplyHistoryUserEntry
import com.nga.next.database.ReplyHistoryTaskStatus
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 回复历史页状态（A09 / B1.6）。
 *
 * @param records 历史记录（按发布时间倒序）
 * @param tasks 扫描 / 监控任务
 * @param topics 被观察主题
 * @param users 被观察用户
 * @param logs 当前查看的任务日志
 * @param filter 记录过滤条件
 * @param message 一次性提示文案；null = 无
 * @param error 可读错误文案；null = 无错误
 */
data class ReplyHistoryUiState(
    val loading: Boolean = false,
    val records: List<ReplyHistoryEntry> = emptyList(),
    val tasks: List<ReplyHistoryTaskEntry> = emptyList(),
    val topics: List<ReplyHistoryTopicEntry> = emptyList(),
    val users: List<ReplyHistoryUserEntry> = emptyList(),
    val logs: List<ReplyHistoryLogEntry> = emptyList(),
    val filter: ReplyHistoryFilter = ReplyHistoryFilter(),
    val message: String? = null,
    val error: String? = null,
) {
    val recordsEmpty: Boolean get() = records.isEmpty()
}

/**
 * 回复历史 VM：本地仓库的记录 / 任务 / 主题观察 / 用户观察 / 日志状态机。
 *
 * 所有仓库异常在 VM 内吞成可读文案落到 [ReplyHistoryUiState.error]，不向上抛；
 * 写操作成功后由 Flow 自动刷新列表。
 *
 * @param scanOnceAction 手动「立即扫描」回调；由 Screen 接线到 `ReplyHistoryWorker.scanOnce(context)`
 */
class ReplyHistoryViewModel(
    private val repo: ReplyHistoryRepository,
    private val scanOnceAction: () -> Unit = {},
) : ViewModel() {

    private val _uiState = MutableStateFlow(ReplyHistoryUiState())
    val uiState: StateFlow<ReplyHistoryUiState> = _uiState.asStateFlow()

    private var recordsJob: Job? = null
    private var logsJob: Job? = null

    init {
        observeTasks()
        observeTopics()
        observeUsers()
        applyFilter(ReplyHistoryFilter())
    }

    // ------------------------------------------------------------ 记录

    /** 应用过滤条件；记录列表 Flow 重新收集。 */
    fun applyFilter(filter: ReplyHistoryFilter) {
        _uiState.value = _uiState.value.copy(filter = filter)
        recordsJob?.cancel()
        recordsJob = viewModelScope.launch {
            repo.observeRecords(filter).collect { records ->
                _uiState.update { it.copy(records = records) }
            }
        }
    }

    /** 单条删除；失败在 error 提示。 */
    fun removeRecord(uuid: String) {
        viewModelScope.launch {
            runCatching { repo.removeRecord(uuid) }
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
            runCatching { repo.addTask(topicId, title, remark, type, startPage, endPage) }
                .onSuccess { _uiState.update { it.copy(message = "任务已创建") } }
                .onFailure { _uiState.update { s -> s.copy(error = it.userMessage("创建任务失败")) } }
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

    /** 查看某任务的日志；再次调用切换目标任务。 */
    fun openLogs(taskId: Long) {
        logsJob?.cancel()
        logsJob = viewModelScope.launch {
            repo.observeLogs(taskId).collect { logs ->
                _uiState.update { it.copy(logs = logs) }
            }
        }
    }

    fun closeLogs() {
        logsJob?.cancel()
        _uiState.update { it.copy(logs = emptyList()) }
    }

    // ------------------------------------------------------------ 主题 / 用户观察

    fun addTopicObservation(topicId: Long, title: String) {
        if (topicId <= 0L) {
            _uiState.update { it.copy(error = "主题 ID 不能为空") }
            return
        }
        viewModelScope.launch {
            runCatching { repo.addTopicObservation(topicId, title) }
                .onFailure { _uiState.update { s -> s.copy(error = it.userMessage("添加主题失败")) } }
        }
    }

    fun removeTopicObservation(topicId: Long) {
        viewModelScope.launch {
            runCatching { repo.removeTopicObservation(topicId) }
                .onFailure { _uiState.update { s -> s.copy(error = it.userMessage("移除主题失败")) } }
        }
    }

    fun addUserObservation(userId: Long, username: String) {
        if (userId <= 0L) {
            _uiState.update { it.copy(error = "用户 ID 不能为空") }
            return
        }
        viewModelScope.launch {
            runCatching { repo.addUserObservation(userId, username) }
                .onFailure { _uiState.update { s -> s.copy(error = it.userMessage("添加用户失败")) } }
        }
    }

    fun removeUserObservation(userId: Long) {
        viewModelScope.launch {
            runCatching { repo.removeUserObservation(userId) }
                .onFailure { _uiState.update { s -> s.copy(error = it.userMessage("移除用户失败")) } }
        }
    }

    // ------------------------------------------------------------ 扫描触发

    /** 手动触发一次扫描（回调由 Screen 接到 Worker.scanOnce）。 */
    fun scanOnce() = scanOnceAction()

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

    private fun observeTopics() {
        viewModelScope.launch {
            repo.observeTopics().collect { topics ->
                _uiState.update { it.copy(topics = topics) }
            }
        }
    }

    private fun observeUsers() {
        viewModelScope.launch {
            repo.observeUsers().collect { users ->
                _uiState.update { it.copy(users = users) }
            }
        }
    }

    /** 任务状态展示文案（供 UI 直接取用）。 */
    companion object {
        fun statusLabel(status: ReplyHistoryTaskStatus): String = when (status) {
            ReplyHistoryTaskStatus.PAUSED -> "已暂停"
            ReplyHistoryTaskStatus.IN_PROCESS -> "进行中"
            ReplyHistoryTaskStatus.WAITING -> "排队中"
            ReplyHistoryTaskStatus.COMPLETED -> "已完成"
            ReplyHistoryTaskStatus.ERROR -> "请求错误"
        }
    }
}
