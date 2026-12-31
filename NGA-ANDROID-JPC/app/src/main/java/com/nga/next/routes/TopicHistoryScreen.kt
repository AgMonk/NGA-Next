package com.nga.next.routes

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import com.nga.next.data.TopicHistoryEntry
import com.nga.next.data.historySubtitleOf
import com.nga.next.data.historyTitleOf
import com.nga.next.ui.common.NgaSectionTopBar
import com.nga.next.viewmodel.TopicHistoryUiState

/**
 * 主题浏览历史页（B1.5 / A11）：本地记录的主题列表，点一条回到上次读到的页码 / 楼层。
 *
 * 纯展示组件：VM 由主控在路由层装配，状态经 [state] 传入，写操作回调给主控接 VM 方法。
 * 顶栏复用 [NgaSectionTopBar]（左箭头返回 + 标题 + 右侧动作），不另写一套顶栏。
 *
 * @param onOpen 点列表行：交给主控按 [TopicHistoryEntry.lastPage] / [TopicHistoryEntry.lastFloor] 打开正文
 * @param onRemove 单条删除（行尾删除图标触发）
 * @param onClearAll 清空全部历史（顶栏「清空」二次确认后触发）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopicHistoryScreen(
    state: TopicHistoryUiState,
    onBack: () -> Unit,
    onOpen: (TopicHistoryEntry) -> Unit,
    onRemove: (Long) -> Unit,
    onClearAll: () -> Unit,
) {
    // 清空整份历史的二次确认弹窗状态；null = 未弹出
    var pendingClear by remember { mutableStateOf(false) }
    // 滚动状态提到 `when` 外层：loading / error / 空态 任何一次替换分支都会把 LazyColumn
    // 连同它内部 remember 的 LazyListState 一起移出组合，再挂回来就回顶了。
    // 放在这里，配合路由层 SaveableStateHolder（routeKey "topic-history"），
    // 「点一条主题 → 返回」能停在原来的滚动位置。
    val listState = rememberLazyListState()

    Scaffold(
        topBar = {
            NgaSectionTopBar(
                title = "主题历史",
                onBack = onBack,
                actions = {
                    TextButton(onClick = { pendingClear = true }) { Text("清空") }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            when {
                state.loading -> LoadingBlock()

                state.error != null -> Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = state.error,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                    )
                }

                state.empty -> EmptyHistoryBlock()

                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(state.entries, key = { it.tid }) { entry ->
                        HistoryRow(
                            entry = entry,
                            onClick = { onOpen(entry) },
                            onRemove = { onRemove(entry.tid) },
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
            title = { Text("清空浏览历史") },
            text = { Text("确定清空全部浏览记录吗？此操作不可恢复。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingClear = false
                        onClearAll()
                    },
                ) { Text("清空", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { pendingClear = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun HistoryRow(
    entry: TopicHistoryEntry,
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
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = historyTitleOf(entry.title),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = historySubtitleOf(entry, now = System.currentTimeMillis()),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // 单条删除：不再二次确认（只有「清空整份」走上方确认弹窗）；
        // 误删后再次浏览该主题即可重新记录，代价可控。
        IconButton(onClick = onRemove) {
            Icon(HistoryDeleteIcon, contentDescription = "删除该记录")
        }
    }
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
private fun EmptyHistoryBlock() {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "还没有浏览记录",
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            text = "看过的主题会出现在这里，点一条回到上次读到的页码",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * 行尾删除图标（Outlined.Delete，material-icons 1.7.8 矢量路径）。
 * 项目未引 `material-icons-extended`，缺的图标按 `NgaIcons` 的方式就地落一份；
 * 这里只在历史页用，故挂在本文件私有作用域内。
 */
private val HistoryDeleteIcon: ImageVector = ImageVector.Builder(
    name = "TopicHistoryDelete",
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
