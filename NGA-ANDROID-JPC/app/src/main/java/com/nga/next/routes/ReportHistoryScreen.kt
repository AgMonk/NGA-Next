package com.nga.next.routes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.data.ReportHistoryRecord
import com.nga.next.data.reportHistoryContentOf
import com.nga.next.data.reportHistorySubtitleOf
import com.nga.next.data.reportHistoryTitleOf
import com.nga.next.ui.common.NgaSectionTopBar
import com.nga.next.viewmodel.ReportHistoryViewModel

/**
 * 举报记录页（A10 / B1.7）：本机留存的举报清单，按时间倒序，可按关键字过滤、单条删除、清空。
 *
 * **服务端未提供举报历史查询接口**（官方 JS `log_post` 仅有 `report` / `get_report_predef` /
 * `recommend`）：本页所有数据只保存在本机，卸载 / 清库 / 换账号后即丢失。副标题与空态都写明
 * 这一口径，不要让用户以为服务端会保留工单记录。
 *
 * VM 在本屏内装配（与 [BlockListScreen] 同口径）：`container.reportHistoryRepository` 由
 * Organizer 接线到 `DefaultReportHistoryRepository(database.reportHistoryDao())`。
 *
 * @param onBack 返回上一屏
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportHistoryScreen(
    container: AppContainer,
    onBack: () -> Unit,
) {
    val vm: ReportHistoryViewModel = viewModel(key = "report-history") {
        ReportHistoryViewModel(container.reportHistoryRepository)
    }
    val state by vm.uiState.collectAsStateWithLifecycle()

    // 清空整份记录的二次确认弹窗状态；null = 未弹出
    var pendingClear by remember { mutableStateOf(false) }
    // 查看全文弹窗；null = 未弹出
    var pendingDetail by remember { mutableStateOf<ReportHistoryRecord?>(null) }

    Scaffold(
        topBar = {
            NgaSectionTopBar(
                title = "举报记录",
                onBack = onBack,
                actions = {
                    TextButton(onClick = { pendingClear = true }) { Text("清空") }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            // 本机留存口径说明（空态文案重复一次，避免首屏被列表盖住时看不到）
            Text(
                text = "举报记录仅保存在本机；服务端未提供举报历史查询接口",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )

            OutlinedTextField(
                value = state.query,
                onValueChange = vm::setQuery,
                label = { Text("搜索被举报人 / 标题 / 正文 / 理由") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            )

            when {
                state.loading -> LoadingBlock()

                state.error != null -> Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = state.error.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                    )
                }

                state.empty -> EmptyReportBlock()

                else -> LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(state.filteredEntries, key = { it.id }) { record ->
                        ReportRow(
                            record = record,
                            onClick = { pendingDetail = record },
                            onRemove = { vm.remove(record.id) },
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
    }

    if (pendingClear) {
        AlertDialog(
            onDismissRequest = { pendingClear = false },
            title = { Text("清空举报记录") },
            text = { Text("确定清空全部本地举报记录吗？此操作不可恢复。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingClear = false
                        vm.clearAll()
                    },
                ) { Text("清空", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { pendingClear = false }) { Text("取消") } },
        )
    }

    pendingDetail?.let { record ->
        ReportDetailDialog(record = record, onDismiss = { pendingDetail = null })
    }
}

/** 单条举报记录行：标题 + 被举报人 / 时间 / 位置 + 理由 + 正文摘要，行尾删除。 */
@Composable
private fun ReportRow(
    record: ReportHistoryRecord,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = reportHistoryTitleOf(record.title),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "被举报人：${record.username} · ${reportHistorySubtitleOf(record, System.currentTimeMillis())}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (record.reason.isNotBlank()) {
                Text(
                    text = "理由：${record.reason}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = reportHistoryContentOf(record.content),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // 单条删除：不再二次确认（只有「清空整份」走上方确认弹窗）。
        IconButton(onClick = onRemove) {
            Icon(ReportDeleteIcon, contentDescription = "删除该记录")
        }
    }
}

/** 全文查看弹窗：标题 / 被举报人 / 位置 / 时间 / 理由 / 正文。 */
@Composable
private fun ReportDetailDialog(record: ReportHistoryRecord, onDismiss: () -> Unit) {
    val now = System.currentTimeMillis()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(reportHistoryTitleOf(record.title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "被举报人：${record.username}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = reportHistorySubtitleOf(record, now),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (record.reason.isNotBlank()) {
                    Text(
                        text = "理由：${record.reason}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Text(
                    text = reportHistoryContentOf(record.content),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

@Composable
private fun LoadingBlock() {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) { CircularProgressIndicator() }
}

@Composable
private fun EmptyReportBlock() {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "还没有举报记录",
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            text = "举报过的主题 / 楼层会出现在这里；记录仅保存在本机，服务端未提供举报历史查询接口",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * 行尾删除图标（Outlined.Delete，material-icons 1.7.8 矢量路径）。
 * 项目未引 `material-icons-extended`，缺的图标按 `NgaIcons` 的方式就地落一份；
 * 这里只在举报记录页用，故挂在本文件私有作用域内（与 `TopicHistoryScreen` 同口径）。
 */
private val ReportDeleteIcon: ImageVector = ImageVector.Builder(
    name = "ReportHistoryDelete",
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
