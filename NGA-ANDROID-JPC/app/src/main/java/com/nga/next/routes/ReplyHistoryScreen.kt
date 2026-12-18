package com.nga.next.routes

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathData
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.data.ProfileStats
import com.nga.next.data.ReplyHistoryEntry
import com.nga.next.data.ReplyHistoryFilter
import com.nga.next.data.ReplyHistoryLogEntry
import com.nga.next.data.ReplyHistoryTaskEntry
import com.nga.next.data.ReplyHistoryObservationEntry
import com.nga.next.data.sanitizeTaskPageInput
import com.nga.next.database.ReplyHistoryLogResult
import com.nga.next.database.ReplyHistoryObservationKind
import com.nga.next.database.ReplyHistoryTaskStatus
import com.nga.next.database.ReplyHistoryTaskType
import com.nga.next.ui.bbcode.BbCodeContent
import com.nga.next.ui.bbcode.BbCodeContext
import com.nga.next.ui.bbcode.ReplyTemplate
import com.nga.next.ui.bbcode.markdownCompatEnabled
import com.nga.next.ui.bbcode.parseBbCode
import com.nga.next.ui.common.NgaDatePickerField
import com.nga.next.ui.common.NgaSectionTopBar
import com.nga.next.ui.forum.topicTimeLabel
import com.nga.next.viewmodel.ReplyHistoryLogFilter
import com.nga.next.viewmodel.ReplyHistoryViewModel
import com.nga.next.worker.ReplyHistoryMonitorWorker
import com.nga.next.worker.ReplyHistoryWorker
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * 回复历史页（A09 / B1.6）：记录 / 任务 / 观察 三个分组。
 *
 * - 记录正文走主题正文同一套 BBCode 管线渲染；
 * - 记录支持多关键词（空格分隔全部命中）、用户名、图片/匿名三态、时间区间检索与分页；
 * - 任务状态与日志弹窗由 Room Flow 实时刷新，日志支持结果类型/页码/关键词过滤；
 * - 观察主题从主题详情页菜单添加，观察用户从用户中心菜单添加，本页统一展示管理与移除。
 */
@Composable
fun ReplyHistoryScreen(
    container: AppContainer,
    onBack: () -> Unit,
    initialTabIndex: Int = 0,
    onTabChanged: (Int) -> Unit = {},
    onOpenRecord: (Long, Long) -> Unit = { _, _ -> },
    onOpenTaskLogs: (Long) -> Unit = {},
) {
    val appContext = LocalContext.current
    val vm: ReplyHistoryViewModel = viewModel(key = "reply-history") {
        ReplyHistoryViewModel(
            repo = container.replyHistoryRepository,
            onTriggerTask = { type ->
                when (type) {
                    ReplyHistoryTaskType.SCANNER -> ReplyHistoryWorker.triggerNow(appContext)
                    ReplyHistoryTaskType.MONITOR -> ReplyHistoryMonitorWorker.triggerNow(appContext)
                }
            },
        )
    }
    val state by vm.uiState.collectAsStateWithLifecycle()
    val bbContext = remember(appContext) {
        BbCodeContext(
            onOpenUrl = { url ->
                try {
                    appContext.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                } catch (_: Exception) {
                    // 无外链处理器时忽略
                }
            },
        )
    }

    val pagerState = rememberPagerState(
        initialPage = initialTabIndex.coerceIn(0, HistoryTab.entries.lastIndex),
        pageCount = { HistoryTab.entries.size },
    )
    val scope = rememberCoroutineScope()

    // 滑动/点 tab 落定后回写根路由持有的 tab 索引，路由切换返回时不丢失。
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collect { onTabChanged(it) }
    }
    var showRecordsFilter by remember { mutableStateOf(false) }
    var pendingClearRecords by remember { mutableStateOf(false) }
    var pendingDeleteTask by remember { mutableStateOf<ReplyHistoryTaskEntry?>(null) }
    var showAddTask by remember { mutableStateOf(false) }
    var editingTask by remember { mutableStateOf<ReplyHistoryTaskEntry?>(null) }

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message, state.error) {
        state.message?.let { snackbar.showSnackbar(it); vm.consumeMessage() }
        state.error?.let { snackbar.showSnackbar(it); vm.consumeError() }
    }

    val currentTab = HistoryTab.entries[pagerState.currentPage]

    Scaffold(
        topBar = {
            NgaSectionTopBar(
                title = "回复历史",
                onBack = onBack,
                actions = {
                    if (currentTab == HistoryTab.RECORDS) {
                        TextButton(onClick = { showRecordsFilter = true }) { Text("查询条件") }
                        TextButton(onClick = { pendingClearRecords = true }) { Text("清空") }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            TabRow(selectedTabIndex = pagerState.currentPage) {
                HistoryTab.entries.forEachIndexed { index, candidate ->
                    Tab(
                        selected = pagerState.currentPage == index,
                        onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                        text = { Text(candidate.label, maxLines = 1) },
                    )
                }
            }

            HorizontalPager(
                state = pagerState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) { page ->
                when (HistoryTab.entries[page]) {
                    HistoryTab.RECORDS -> RecordsPanel(
                        records = state.records,
                        filter = state.filter,
                        recordLimit = state.recordLimit,
                        bbContext = bbContext,
                        onLoadMore = vm::loadMoreRecords,
                        onOpenRecord = onOpenRecord,
                        onRemove = vm::removeRecord,
                    )
                    HistoryTab.TASKS -> TasksPanel(
                        tasks = state.tasks,
                        onPause = vm::pauseTask,
                        onResume = vm::resumeTask,
                        onEdit = { editingTask = it },
                        onDelete = { pendingDeleteTask = it },
                        onLogs = { task -> onOpenTaskLogs(task.id) },
                        onAdd = { showAddTask = true },
                    )
                    HistoryTab.OBSERVATIONS -> ObservationsPanel(
                        observations = state.observations,
                        onRemove = vm::removeObservation,
                    )
                }
            }

            Text(
                text = "说明：扫描任务每 1 分钟执行一次，监控任务每 5 分钟执行一次；单页失败重试 5 次后停止该任务并推送通知；" +
                    "观察主题请在主题详情页添加，观察用户请在用户中心添加。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }

    if (showRecordsFilter) {
        RecordsFilterDialog(
            filter = state.filter,
            onApplyFilter = {
                vm.applyFilter(it)
                showRecordsFilter = false
            },
            onDismiss = { showRecordsFilter = false },
        )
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

    editingTask?.let { task ->
        AddTaskDialog(
            initial = task,
            onDismiss = { editingTask = null },
            onSubmit = { topicId, title, remark, type, startPage, endPage ->
                vm.editTask(task.id, topicId, title, remark, type, startPage, endPage)
                editingTask = null
            },
        )
    }
}

private enum class HistoryTab(val label: String) {
    RECORDS("记录"),
    TASKS("任务"),
    OBSERVATIONS("观察"),
}

// ---------------------------------------------------------------------------
// 记录分组
// ---------------------------------------------------------------------------

@Composable
private fun RecordsPanel(
    records: List<ReplyHistoryEntry>,
    filter: ReplyHistoryFilter,
    recordLimit: Int,
    bbContext: BbCodeContext,
    onLoadMore: () -> Unit,
    onOpenRecord: (Long, Long) -> Unit,
    onRemove: (Long, Long, Long) -> Unit,
) {
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        item(key = "records-filter") {
            Text(
                text = filterSummary(filter),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        if (records.isEmpty()) {
            item(key = "records-empty") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("没有符合条件的回复记录", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = "任务扫描或浏览被观察的主题/用户后，记录会出现在这里",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            items(
                items = records,
                key = { "${it.topicId}_${it.replyId}_${it.itemTimestamp}" },
            ) { entry ->
                RecordRow(
                    entry = entry,
                    bbContext = bbContext,
                    onOpenRecord = { onOpenRecord(entry.topicId, entry.replyId) },
                    onRemove = { onRemove(entry.topicId, entry.replyId, entry.itemTimestamp) },
                )
                HorizontalDivider()
            }
            if (records.size >= recordLimit) {
                item(key = "records-load-more") {
                    TextButton(onClick = onLoadMore, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Text("加载更多")
                    }
                }
            }
        }
    }
}

private fun filterSummary(filter: ReplyHistoryFilter): String {
    val parts = mutableListOf<String>()
    if (filter.keyword.isNotBlank()) parts += "关键词:${filter.keyword.trim()}"
    if (filter.username.isNotBlank()) parts += "用户:${filter.username.trim()}"
    if (filter.from > 0L) parts += "起:${millisToDateInput(filter.from)}"
    if (filter.to > 0L) parts += "止:${millisToDateInput(filter.to)}"
    when (filter.hasImage) {
        1 -> parts += "含图"
        0 -> parts += "无图"
    }
    when (filter.anonymous) {
        1 -> parts += "匿名"
        0 -> parts += "非匿名"
    }
    return if (parts.isEmpty()) "当前未设置查询条件" else parts.joinToString(" · ")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecordsFilterDialog(
    filter: ReplyHistoryFilter,
    onApplyFilter: (ReplyHistoryFilter) -> Unit,
    onDismiss: () -> Unit,
) {
    var keyword by remember(filter.keyword) { mutableStateOf(filter.keyword) }
    var username by remember(filter.username) { mutableStateOf(filter.username) }
    var fromText by remember(filter.from) { mutableStateOf(millisToDateInput(filter.from)) }
    var toText by remember(filter.to) { mutableStateOf(millisToDateInput(filter.to)) }
    var hasImage by remember(filter.hasImage) { mutableIntStateOf(filter.hasImage) }
    var anonymous by remember(filter.anonymous) { mutableIntStateOf(filter.anonymous) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("查询条件") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = keyword,
                    onValueChange = { keyword = it },
                    label = { Text("内容关键词（空格分隔，需全部命中）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("用户名（模糊匹配）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NgaDatePickerField(
                        value = fromText,
                        onValueChange = { fromText = it },
                        label = "起始日期",
                        allowClear = true,
                        modifier = Modifier.weight(1f),
                    )
                    NgaDatePickerField(
                        value = toText,
                        onValueChange = { toText = it },
                        label = "结束日期",
                        allowClear = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    Text("图片", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 14.dp))
                    listOf(-1 to "不限", 1 to "含图", 0 to "无图").forEach { (value, label) ->
                        FilterChip(
                            selected = hasImage == value,
                            onClick = { hasImage = value },
                            label = { Text(label) },
                        )
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    Text("匿名", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 14.dp))
                    listOf(-1 to "不限", 1 to "匿名", 0 to "非匿名").forEach { (value, label) ->
                        FilterChip(
                            selected = anonymous == value,
                            onClick = { anonymous = value },
                            label = { Text(label) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onApplyFilter(
                        ReplyHistoryFilter(
                            keyword = keyword.trim(),
                            username = username.trim(),
                            from = dateStartMillis(fromText) ?: 0L,
                            to = dateEndMillis(toText) ?: 0L,
                            hasImage = hasImage,
                            anonymous = anonymous,
                        ),
                    )
                },
            ) { Text("查询") }
        },
        dismissButton = {
            Row {
                TextButton(
                    onClick = {
                        keyword = ""
                        username = ""
                        fromText = ""
                        toText = ""
                        hasImage = -1
                        anonymous = -1
                        onApplyFilter(ReplyHistoryFilter())
                    },
                ) { Text("重置") }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        },
    )
}

private fun millisToDateInput(millis: Long): String =
    if (millis <= 0L) "" else Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate().toString()

private fun dateStartMillis(text: String): Long? = runCatching {
    LocalDate.parse(text.trim()).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
}.getOrNull()

private fun dateEndMillis(text: String): Long? = runCatching {
    LocalDate.parse(text.trim()).plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() - 1L
}.getOrNull()

@Composable
private fun RecordRow(
    entry: ReplyHistoryEntry,
    bbContext: BbCodeContext,
    onOpenRecord: () -> Unit,
    onRemove: () -> Unit,
) {
    val markdownCompat = markdownCompatEnabled()
    val nodes = remember(entry.content, markdownCompat) {
        if (entry.content.isBlank()) emptyList()
        else parseBbCode(ReplyTemplate.normalize(entry.content), markdownCompat).children
    }
    Column(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenRecord)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = entry.topicTitle?.ifBlank { null } ?: "（无标题主题）",
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "第 ${entry.floorNumber} 楼 · ${entry.username.ifBlank { "匿名" }} · " +
                        "${topicTimeLabel(entry.itemTimestamp / 1000L)}" +
                        if (entry.hasImage) " · 含图" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                // 本地登记时间（`reply_history.created_at`）：这条记录是什么时候被记下来的，
                // 与上面那行「楼层发布时间 / 最后编辑」是两件事，别混在一起。
                Text(
                    text = "记录时间：${ProfileStats.fmtMs(entry.createdAt)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (entry.title?.isNotBlank() == true) {
                    Text(
                        text = entry.title,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = onRemove) { Icon(HistoryDeleteIcon, contentDescription = "删除该记录") }
        }
        when {
            entry.content.isBlank() -> Text(
                text = "（本楼没有正文）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            nodes.isEmpty() -> Text(
                text = entry.content,
                style = MaterialTheme.typography.bodyMedium,
            )
            else -> SelectionContainer {
                BbCodeContent(nodes = nodes, context = bbContext)
            }
        }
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
    onEdit: (ReplyHistoryTaskEntry) -> Unit,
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
                onEdit = { onEdit(task) },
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
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onLogs: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // 标题行
        Text(
            text = task.title.ifBlank { "主题 #${task.topicId}" },
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        // 状态行
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
        // 操作按钮行
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            when (task.status) {
                ReplyHistoryTaskStatus.PAUSED, ReplyHistoryTaskStatus.ERROR -> TextButton(onClick = onResume) { Text("继续") }
                ReplyHistoryTaskStatus.IN_PROCESS, ReplyHistoryTaskStatus.WAITING -> TextButton(onClick = onPause) { Text("暂停") }
                ReplyHistoryTaskStatus.COMPLETED -> Unit
            }
            TextButton(onClick = onLogs) { Text("日志") }
            TextButton(onClick = onEdit) { Text("编辑") }
            IconButton(onClick = onDelete) { Icon(HistoryDeleteIcon, contentDescription = "删除任务") }
        }
    }
}

// ---------------------------------------------------------------------------
// 观察分组（主题与用户合并展示）
// ---------------------------------------------------------------------------

@Composable
private fun ObservationsPanel(
    observations: List<ReplyHistoryObservationEntry>,
    onRemove: (ReplyHistoryObservationKind, Long) -> Unit,
) {
    if (observations.isEmpty()) {
        EmptyBlock("还没有观察对象", "请在主题详情页添加观察主题，或在用户中心添加观察用户")
        return
    }
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(observations, key = { "${it.kind.name}_${it.targetId}" }) { observation ->
            val isTopic = observation.kind == ReplyHistoryObservationKind.TOPIC
            ObservationRow(
                title = "${if (isTopic) "主题" else "用户"} · " +
                    observation.targetName.ifBlank {
                        if (isTopic) "主题 #${observation.targetId}" else "用户 #${observation.targetId}"
                    },
                subtitle = "${if (isTopic) "tid" else "uid"} ${observation.targetId} · ${observation.count} 条回复",
                onRemove = { onRemove(observation.kind, observation.targetId) },
            )
            HorizontalDivider()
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
    initial: ReplyHistoryTaskEntry? = null,
    onDismiss: () -> Unit,
    onSubmit: (topicId: Long, title: String, remark: String, type: ReplyHistoryTaskType, startPage: Int, endPage: Int) -> Unit,
) {
    val editing = initial != null
    val editMaxPage = initial?.totalPage?.takeIf { it > 0 }
    var topicId by remember(initial?.id) { mutableStateOf(initial?.topicId?.toString() ?: "") }
    var title by remember(initial?.id) { mutableStateOf(initial?.title ?: "") }
    var remark by remember(initial?.id) { mutableStateOf(initial?.remark ?: "") }
    var type by remember(initial?.id) { mutableStateOf(initial?.type ?: ReplyHistoryTaskType.SCANNER) }
    var startPage by remember(initial?.id) {
        val raw = initial?.startPage?.takeIf { it > 0 } ?: 1
        mutableStateOf(raw.coerceAtMost(editMaxPage ?: Int.MAX_VALUE).toString())
    }
    var endPage by remember(initial?.id) {
        val raw = initial?.endPage?.takeIf { it > 0 } ?: initial?.startPage?.takeIf { it > 0 } ?: 1
        mutableStateOf(raw.coerceAtMost(editMaxPage ?: Int.MAX_VALUE).toString())
    }

    val topicIdLong = topicId.trim().toLongOrNull()
    val rawStart = startPage.trim().toIntOrNull()?.coerceAtLeast(1) ?: 1
    val start = if (editMaxPage != null) rawStart.coerceAtMost(editMaxPage) else rawStart
    val rawEnd = endPage.trim().toIntOrNull()?.coerceAtLeast(start) ?: start
    val end = if (editMaxPage != null) rawEnd.coerceAtMost(editMaxPage) else rawEnd

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (editing) "编辑任务" else "新增任务") },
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
                    label = { Text("主题标题（留空将自动填入查询到的主题标题）") },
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
                if (editing) {
                    Text(
                        text = "当前页：第 ${(initial?.currentPage ?: 0).coerceAtLeast(1)} 页" +
                            (editMaxPage?.let { " / 共 $it 页" } ?: ""),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (type == ReplyHistoryTaskType.SCANNER) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = startPage,
                            onValueChange = { raw ->
                                sanitizeTaskPageInput(raw, editMaxPage)?.let { startPage = it }
                            },
                            label = { Text("起始页") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = endPage,
                            onValueChange = { raw ->
                                sanitizeTaskPageInput(raw, editMaxPage)?.let { endPage = it }
                            },
                            label = { Text("结束页") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (editMaxPage != null) {
                        Text(
                            text = "结束页最多为任务已记录的 $editMaxPage 页，超过将自动改为该页",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                if (editing) {
                    Text(
                        text = "保存后将重置任务状态为排队中并清空当前进度",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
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
                        if (type == ReplyHistoryTaskType.SCANNER) start else 0,
                        if (type == ReplyHistoryTaskType.SCANNER) end else 0,
                    )
                },
            ) { Text(if (editing) "保存" else "添加") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LogsDialog(
    taskTitle: String,
    logs: List<ReplyHistoryLogEntry>,
    filter: ReplyHistoryLogFilter,
    onApplyFilter: (ReplyHistoryLogFilter) -> Unit,
    onDismiss: () -> Unit,
) {
    var result by remember(filter.result) { mutableStateOf(filter.result) }
    var page by remember(filter.page) { mutableStateOf(filter.page) }
    var keyword by remember(filter.keyword) { mutableStateOf(filter.keyword) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("任务日志 · $taskTitle") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    listOf(
                        "" to "全部",
                        ReplyHistoryLogResult.SUCCESS.name to "成功",
                        ReplyHistoryLogResult.RETRY.name to "重试",
                        ReplyHistoryLogResult.FAILED.name to "失败",
                        ReplyHistoryLogResult.INFO.name to "信息",
                    ).forEach { (value, label) ->
                        FilterChip(
                            selected = result == value,
                            onClick = { result = value },
                            label = { Text(label) },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = page,
                        onValueChange = { page = it.filter { ch -> ch.isDigit() } },
                        label = { Text("页码") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = keyword,
                        onValueChange = { keyword = it },
                        label = { Text("关键词") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { onApplyFilter(ReplyHistoryLogFilter(result, page, keyword)) }) {
                        Text("筛选")
                    }
                    TextButton(
                        onClick = {
                            result = ""
                            page = ""
                            keyword = ""
                            onApplyFilter(ReplyHistoryLogFilter())
                        },
                    ) { Text("重置") }
                }
                HorizontalDivider()
                if (logs.isEmpty()) {
                    Text("暂无日志")
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(logs, key = { it.id }) { log ->
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "${resultLabel(log.result)} · ${logPageLabel(log.page)}" +
                                        if (log.attempt > 0) " · 尝试 ${log.attempt}" else "",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = logResultColor(log.result),
                                )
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
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

internal fun resultLabel(result: String): String = when (result) {
    ReplyHistoryLogResult.SUCCESS.name -> "成功"
    ReplyHistoryLogResult.RETRY.name -> "重试"
    ReplyHistoryLogResult.FAILED.name -> "失败"
    ReplyHistoryLogResult.INFO.name -> "信息"
    else -> result
}

internal fun logPageLabel(page: Int): String = if (page > 0) "第 $page 页" else "末页"

@Composable
internal fun logResultColor(result: String): Color = when (result) {
    ReplyHistoryLogResult.SUCCESS.name -> MaterialTheme.colorScheme.primary
    ReplyHistoryLogResult.FAILED.name -> MaterialTheme.colorScheme.error
    else -> MaterialTheme.colorScheme.onSurfaceVariant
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