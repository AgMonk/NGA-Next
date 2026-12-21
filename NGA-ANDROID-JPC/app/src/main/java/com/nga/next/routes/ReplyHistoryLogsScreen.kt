package com.nga.next.routes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.database.ReplyHistoryLogResult
import com.nga.next.ui.common.NgaSectionTopBar
import com.nga.next.ui.forum.topicTimeLabel
import com.nga.next.viewmodel.ReplyHistoryLogFilter
import com.nga.next.viewmodel.ReplyHistoryLogsViewModel

/** 任务日志独立路由：实时日志列表 + 顶栏「筛选」按钮弹窗配置条件。 */
@Composable
fun ReplyHistoryLogsScreen(
    container: AppContainer,
    taskId: Long,
    onBack: () -> Unit,
) {
    val vm: ReplyHistoryLogsViewModel = viewModel(key = "reply-history-logs-$taskId") {
        ReplyHistoryLogsViewModel(container.replyHistoryRepository, taskId)
    }
    val state by vm.uiState.collectAsStateWithLifecycle()
    var showFilter by remember { mutableStateOf(false) }
    var autoScroll by rememberSaveable(taskId) { mutableStateOf(true) }
    val listState = rememberLazyListState()

    // 日志列表按 timestamp DESC，新日志出现在第 0 项；开启自动滚动时，列表更新后回到顶部。
    LaunchedEffect(state.logs, autoScroll) {
        if (autoScroll && state.logs.isNotEmpty()) {
            // 立即置顶，避免日志高频更新时动画被连续取消、始终到不了顶部。
            listState.scrollToItem(0)
        }
    }

    Scaffold(
        topBar = {
            NgaSectionTopBar(
                title = "任务日志",
                onBack = onBack,
                actions = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "自动滚动",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Switch(
                            checked = autoScroll,
                            onCheckedChange = { autoScroll = it },
                        )
                    }
                    TextButton(onClick = { showFilter = true }) { Text("筛选") }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            Text(
                text = state.taskTitle,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            Text(
                text = logFilterSummary(state.filter),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            HorizontalDivider(modifier = Modifier.padding(top = 8.dp))
            if (state.logs.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("暂无日志", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = "任务执行产生的新日志会自动出现在这里",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    items(state.logs, key = { it.id }) { log ->
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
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
                        HorizontalDivider()
                    }
                }
            }
        }
    }

    if (showFilter) {
        LogsFilterDialog(
            filter = state.filter,
            onApplyFilter = {
                vm.applyFilter(it)
                showFilter = false
            },
            onDismiss = { showFilter = false },
        )
    }
}

private fun logFilterSummary(filter: ReplyHistoryLogFilter): String {
    val parts = mutableListOf<String>()
    if (filter.result.isNotBlank()) parts += "结果:${resultLabel(filter.result)}"
    if (filter.page.isNotBlank()) parts += "页码:${filter.page.trim()}"
    if (filter.keyword.isNotBlank()) parts += "关键词:${filter.keyword.trim()}"
    return if (parts.isEmpty()) "当前未设置筛选条件" else "筛选条件：" + parts.joinToString(" · ")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LogsFilterDialog(
    filter: ReplyHistoryLogFilter,
    onApplyFilter: (ReplyHistoryLogFilter) -> Unit,
    onDismiss: () -> Unit,
) {
    var result by remember(filter.result) { mutableStateOf(filter.result) }
    var page by remember(filter.page) { mutableStateOf(filter.page) }
    var keyword by remember(filter.keyword) { mutableStateOf(filter.keyword) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("筛选条件") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
            }
        },
        confirmButton = {
            TextButton(onClick = { onApplyFilter(ReplyHistoryLogFilter(result, page, keyword)) }) {
                Text("筛选")
            }
        },
        dismissButton = {
            Row {
                TextButton(
                    onClick = {
                        result = ""
                        page = ""
                        keyword = ""
                        onApplyFilter(ReplyHistoryLogFilter())
                    },
                ) { Text("重置") }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        },
    )
}