package com.nga.next.routes

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathData
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.data.ReplyHistoryEntry
import com.nga.next.data.ReplyHistoryLogEntry
import com.nga.next.data.ReplyHistoryTaskEntry
import com.nga.next.database.ReplyHistoryTaskType
import com.nga.next.data.ReplyHistoryTopicEntry
import com.nga.next.data.ReplyHistoryUserEntry
import com.nga.next.database.ReplyHistoryTaskStatus
import com.nga.next.ui.common.NgaSectionTopBar
import com.nga.next.ui.forum.topicTimeLabel
import com.nga.next.viewmodel.ReplyHistoryViewModel
import com.nga.next.worker.ReplyHistoryWorker

/**
 * 回复历史页（A09 / B1.6）：记录 / 任务 / 主题观察 / 用户观察 四个分组。
 *
 * VM 在本屏内装配（与 [BlockListScreen] 同口径），仓库由 [container.replyHistoryRepository]
 * 注入；手动「立即扫描」回调接到 [ReplyHistoryWorker.scanOnce]。
 *
 * @param onBack 返回上一屏
 * @param onOpenTopic 点记录行跳转正文（tid）
 */
@Composable
fun ReplyHistoryScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenTopic: (Long) -> Unit = {},
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val vm: ReplyHistoryViewModel = viewModel(key = "reply-history") {
        ReplyHistoryViewModel(
            repo = container.replyHistoryRepository,
            scanOnceAction = { ReplyHistoryWorker.scanOnce(context) },
        )
    }
    val state by vm.uiState.collectAsStateWithLifecycle()

    var tab by remember { mutableStateOf(HistoryTab.RECORDS) }
    var pendingClearRecords by remember { mutableStateOf(false) }
    var pendingDeleteTask by remember { mutableStateOf<ReplyHistoryTaskEntry?>(null) }
    var showAddTask by remember { mutableStateOf(false) }
    var showAddTopic by remember { mutableStateOf(false) }
    var showAddUser by remember { mutableStateOf(false) }
    var logsTask by remember { mutableStateOf<ReplyHistoryTaskEntry?>(null) }

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message, state.error) {
        state.message?.let { snackbar.showSnackbar(it); vm.consumeMessage() }
        state.error?.let { snackbar.showSnackbar(it); vm.consumeError() }
    }

    Scaffold(
        topBar = {
            NgaSectionTopBar(
                title = "回复历史",
                onBack = onBack,
                actions = {
                    TextButton(onClick = { vm.scanOnce() }) { Text("立即扫描") }
                    if (tab == HistoryTab.RECORDS) {
                        TextButton(onClick = { pendingClearRecords = true }) { Text("清空") }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            TabRow(selectedTabIndex = tab.ordinal) {
                HistoryTab.entries.forEach { candidate ->
                    Tab(
                        selected = tab == candidate,
                        onClick = { tab = candidate },
                        text = { Text(candidate.label, maxLines = 1) },
                    )
                }
            }

            when (tab) {
                HistoryTab.RECORDS -> RecordsPanel(
                    records = state.records,
                    onOpenTopic = onOpenTopic,
                    onRemove = vm::removeRecord,
                )
                HistoryTab.TASKS -> TasksPanel(
                    tasks = state.tasks,
                    onPause = vm::pauseTask,
                    onResume = vm::resumeTask,
                    onDelete = { pendingDeleteTask = it },
                    onLogs = { task -> logsTask = task; vm.openLogs(task.id) },
                    onAdd = { showAddTask = true },
                )
                HistoryTab.TOPICS -> TopicsPanel(
                    topics = state.topics,
                    onRemove = vm::removeTopicObservation,
                    onAdd = { showAddTopic = true },
                )
                HistoryTab.USERS -> UsersPanel(
                    users = state.users,
                    onRemove = vm::removeUserObservation,
                    onAdd = { showAddUser = true },
                )
            }

            Text(
                text = "说明：自动扫描监控默认关闭；单次最多处理 5 个对象，周期间隔 ≥30 分钟，主题监控仅扫最后 2 页。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }

    if (pendingClearRecords) {
        AlertDialog(
            onDismissRequest = { pendingClearRecords = false },
            title = { Text("清空回复记录") },
            text = { Text("确定清空全部回复历史记录吗？此操作不可恢复。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingClearRecords = false
                        vm.clearRecords()
                    },
                ) { Text("清空", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { pendingClearRecords = false }) { Text("取消") } },
        )
    }

    pendingDeleteTask?.let { task ->
        AlertDialog(
            onDismissRequest = { pendingDeleteTask = null },
            title = { Text("删除任务") },
            text = { Text("确定删除任务「${task.title}」及其日志吗？") },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.deleteTask(task.id)
                        pendingDeleteTask = null
                    },
                ) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { pendingDeleteTask = null }) { Text("取消") } },
        )
    }

    if (showAddTask) {
        AddTaskDialog(
            onDismiss = { showAddTask = false },
            onSubmit = { topicId, title, remark, type, startPage, endPage ->
                vm.addTask(topicId, title, remark, type, startPage, endPage)
                showAddTask = false
            },
        )
    }

    if (showAddTopic) {
        AddTopicDialog(
            onDismiss = { showAddTopic = false },
            onSubmit = { topicId, title ->
                vm.addTopicObservation(topicId, title)
                showAddTopic = false
            },
        )
    }

    if (showAddUser) {
        AddUserDialog(
            onDismiss = { showAddUser = false },
            onSubmit = { userId, username ->
                vm.addUserObservation(userId, username)
                showAddUser = false
            },
        )
    }

    logsTask?.let { task ->
        LogsDialog(
            task = task,
            logs = state.logs,
            onDismiss = { logsTask = null; vm.closeLogs() },
        )
    }
}

private enum class HistoryTab(val label: String) {
    RECORDS("记录"),
    TASKS("任务"),
    TOPICS("主题"),
    USERS("用户"),
}

// ---------------------------------------------------------------------------
// 记录分组
// ---------------------------------------------------------------------------

@Composable
private fun RecordsPanel(
    records: List<ReplyHistoryEntry>,
    onOpenTopic: (Long) -> Unit,
    onRemove: (String) -> Unit,
) {
    if (records.isEmpty()) {
        EmptyBlock("还没有回复记录", "浏览过的楼层回复会出现在这里；也可以在任务页添加扫描 / 监控任务")
        return
    }
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(records, key = { it.uuid }) { entry ->
            RecordRow(entry = entry, onClick = { onOpenTopic(entry.topicId) }, onRemove = { onRemove(entry.uuid) })
            HorizontalDivider()
        }
    }
}

@Composable
private fun RecordRow(
    entry: ReplyHistoryEntry,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = entry.topicTitle?.ifBlank { null } ?: "（无标题主题）",
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "第 ${entry.floorNumber} 楼 · ${entry.username.ifBlank { "匿名" }} · ${topicTimeLabel(entry.postDateTime / 1000L)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = entry.content.trim().ifBlank { "（本楼没有正文）" },
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onRemove) { Icon(HistoryDeleteIcon, contentDescription = "删除该记录") }
    }
}

// ---------------------------------------------------------------------------
// 任务分组
// ---------------------------------------------------------------------------

@Composable
private fun TasksPanel(
    tasks: List<ReplyHistoryTaskEntry>,
    onPause: (Long) -> Unit,
    onResume: (Long) -> Unit,
    onDelete: (ReplyHistoryTaskEntry) -> Unit,
    onLogs: (ReplyHistoryTaskEntry) -> Unit,
    onAdd: () -> Unit,
) {
    if (tasks.isEmpty()) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.weight(1f)) {
                EmptyBlock("还没有任务", "添加扫描任务（指定起止页）或监控任务（持续观察主题末两页）")
            }
            TextButton(onClick = onAdd, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text("新增任务")
            }
        }
        return
    }
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(tasks, key = { it.id }) { task ->
            TaskRow(
                task = task,
                onPause = { onPause(task.id) },
                onResume = { onResume(task.id) },
                onDelete = { onDelete(task) },
                onLogs = { onLogs(task) },
            )
            HorizontalDivider()
        }
        item {
            TextButton(onClick = onAdd, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text("新增任务")
            }
        }
    }
}

@Composable
private fun TaskRow(
    task: ReplyHistoryTaskEntry,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onDelete: () -> Unit,
    onLogs: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = task.title.ifBlank { "主题 #${task.topicId}" },
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${typeLabel(task.type)} · ${ReplyHistoryViewModel.statusLabel(task.status)} · " +
                    "第 ${task.currentPage.coerceAtLeast(1)}/${task.totalPage.coerceAtLeast(1)} 页",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (task.remark.isNotBlank()) {
                Text(
                    text = task.remark,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        when (task.status) {
            ReplyHistoryTaskStatus.PAUSED, ReplyHistoryTaskStatus.ERROR -> TextButton(onClick = onResume) { Text("继续") }
            ReplyHistoryTaskStatus.IN_PROCESS, ReplyHistoryTaskStatus.WAITING -> TextButton(onClick = onPause) { Text("暂停") }
            ReplyHistoryTaskStatus.COMPLETED -> Unit
        }
        TextButton(onClick = onLogs) { Text("日志") }
        IconButton(onClick = onDelete) { Icon(HistoryDeleteIcon, contentDescription = "删除任务") }
    }
}

// ---------------------------------------------------------------------------
// 主题 / 用户观察分组
// ---------------------------------------------------------------------------

@Composable
private fun TopicsPanel(
    topics: List<ReplyHistoryTopicEntry>,
    onRemove: (Long) -> Unit,
    onAdd: () -> Unit,
) {
    if (topics.isEmpty()) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.weight(1f)) {
                EmptyBlock("还没有观察主题", "添加需要持续跟踪回复的主题；记录会按主题自动归集计数")
            }
            TextButton(onClick = onAdd, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text("添加主题")
            }
        }
        return
    }
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(topics, key = { it.topicId }) { topic ->
            ObservationRow(
                title = topic.title.ifBlank { "主题 #${topic.topicId}" },
                subtitle = "tid ${topic.topicId} · ${topic.count} 条回复",
                onRemove = { onRemove(topic.topicId) },
            )
            HorizontalDivider()
        }
        item {
            TextButton(onClick = onAdd, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text("添加主题")
            }
        }
    }
}

@Composable
private fun UsersPanel(
    users: List<ReplyHistoryUserEntry>,
    onRemove: (Long) -> Unit,
    onAdd: () -> Unit,
) {
    if (users.isEmpty()) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.weight(1f)) {
                EmptyBlock("还没有观察用户", "添加需要跟踪回复的用户；记录会按作者自动归集计数")
            }
            TextButton(onClick = onAdd, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text("添加用户")
            }
        }
        return
    }
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(users, key = { it.userId }) { user ->
            ObservationRow(
                title = user.username.ifBlank { "用户 #${user.userId}" },
                subtitle = "uid ${user.userId} · ${user.count} 条回复",
                onRemove = { onRemove(user.userId) },
            )
            HorizontalDivider()
        }
        item {
            TextButton(onClick = onAdd, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text("添加用户")
            }
        }
    }
}

@Composable
private fun ObservationRow(title: String, subtitle: String, onRemove: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onRemove) { Icon(HistoryDeleteIcon, contentDescription = "移除") }
    }
}

// ---------------------------------------------------------------------------
// 弹窗
// ---------------------------------------------------------------------------

@Composable
private fun AddTaskDialog(
    onDismiss: () -> Unit,
    onSubmit: (topicId: Long, title: String, remark: String, type: ReplyHistoryTaskType, startPage: Int, endPage: Int) -> Unit,
) {
    var topicId by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var remark by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(ReplyHistoryTaskType.SCANNER) }
    var startPage by remember { mutableStateOf("1") }
    var endPage by remember { mutableStateOf("1") }

    val topicIdLong = topicId.trim().toLongOrNull()
    val start = startPage.trim().toIntOrNull() ?: 1
    val end = endPage.trim().toIntOrNull() ?: start

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新增任务") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = topicId,
                    onValueChange = { topicId = it },
                    label = { Text("主题 tid") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("主题标题（可空）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReplyHistoryTaskType.entries.forEach { candidate ->
                        FilterChip(
                            selected = type == candidate,
                            onClick = { type = candidate },
                            label = { Text(if (candidate == ReplyHistoryTaskType.SCANNER) "扫描" else "监控") },
                        )
                    }
                }
                if (type == ReplyHistoryTaskType.SCANNER) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = startPage,
                            onValueChange = { startPage = it },
                            label = { Text("起始页") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = endPage,
                            onValueChange = { endPage = it },
                            label = { Text("结束页") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                OutlinedTextField(
                    value = remark,
                    onValueChange = { remark = it },
                    label = { Text("备注（可空）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = topicIdLong != null && topicIdLong > 0L,
                onClick = {
                    onSubmit(
                        topicIdLong ?: 0L,
                        title.trim(),
                        remark.trim(),
                        type,
                        start,
                        end,
                    )
                },
            ) { Text("添加") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun AddTopicDialog(
    onDismiss: () -> Unit,
    onSubmit: (topicId: Long, title: String) -> Unit,
) {
    var topicId by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    val topicIdLong = topicId.trim().toLongOrNull()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加观察主题") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = topicId,
                    onValueChange = { topicId = it },
                    label = { Text("主题 tid") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("主题标题（可空）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = topicIdLong != null && topicIdLong > 0L,
                onClick = { onSubmit(topicIdLong ?: 0L, title.trim()) },
            ) { Text("添加") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun AddUserDialog(
    onDismiss: () -> Unit,
    onSubmit: (userId: Long, username: String) -> Unit,
) {
    var userId by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    val userIdLong = userId.trim().toLongOrNull()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加观察用户") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = userId,
                    onValueChange = { userId = it },
                    label = { Text("用户 uid") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("用户名（可空）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = userIdLong != null && userIdLong > 0L,
                onClick = { onSubmit(userIdLong ?: 0L, username.trim()) },
            ) { Text("添加") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun LogsDialog(
    task: ReplyHistoryTaskEntry,
    logs: List<ReplyHistoryLogEntry>,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("任务日志 · ${task.title.ifBlank { "主题 #${task.topicId}" }}") },
        text = {
            if (logs.isEmpty()) {
                Text("暂无日志")
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(logs, key = { it.id }) { log ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "[${log.code}] ${log.message}",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                text = topicTimeLabel(log.timestamp / 1000L),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

@Composable
private fun EmptyBlock(title: String, subtitle: String) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(
            subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

private fun typeLabel(type: ReplyHistoryTaskType): String =
    if (type == ReplyHistoryTaskType.SCANNER) "扫描" else "监控"

/** 行尾删除图标（Outlined.Delete，与主题历史页同口径就地落一份）。 */
private val HistoryDeleteIcon: ImageVector = ImageVector.Builder(
    name = "ReplyHistoryDelete",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    addPath(
        pathData = PathData {
            moveTo(6.0f, 19.0f)
            lineTo(19.0f, 19.0f)
            verticalLineTo(9.0f)
            horizontalLineTo(17.0f)
            verticalLineTo(19.0f)
            horizontalLineTo(8.0f)
            verticalLineTo(9.0f)
            horizontalLineTo(6.0f)
            close()
            moveTo(9.0f, 4.0f)
            lineTo(8.0f, 6.0f)
            horizontalLineTo(5.0f)
            verticalLineTo(8.0f)
            horizontalLineTo(19.0f)
            verticalLineTo(6.0f)
            horizontalLineTo(16.0f)
            lineTo(15.0f, 4.0f)
            close()
        },
        pathFillType = PathFillType.NonZero,
        fill = SolidColor(Color.Black),
    )
}.build()
