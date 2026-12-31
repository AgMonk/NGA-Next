package com.nga.next.routes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathData
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nga.next.data.TopicHistoryEntry
import com.nga.next.data.browseAtSeconds
import com.nga.next.data.historyLocationLabel
import com.nga.next.data.toTopicSummary
import com.nga.next.ui.common.NgaSectionTopBar
import com.nga.next.ui.components.NgaIcons
import com.nga.next.ui.forum.TopicRow
import com.nga.next.viewmodel.TopicHistoryUiState

/**
 * 主题浏览历史页（B1.5 / A11）：本地记录的主题列表，点一条回到上次读到的页码 / 楼层。
 *
 * 纯展示组件：VM 由主控在路由层装配，状态经 [state] 传入，写操作回调给主控接 VM 方法。
 * 顶栏复用 [NgaSectionTopBar]（左箭头返回 + 标题 + 右侧动作），不另写一套顶栏。
 *
 * 行内展示**直接复用主题列表页的行组件** [TopicRow]（2026-12-31 用户口径）：标题 / 版面名 /
 * 作者 / 最后回复者(回复数) / 发帖时间与主题列表一致，第四行右侧改为「浏览 · <我浏览该帖的时间>」；
 * 行尾小字补「上次读到第几页 / 第几楼」，行末保留单条删除入口。
 *
 * @param onOpen 点列表行：交给主控按 [TopicHistoryEntry.lastPage] / [TopicHistoryEntry.lastFloor] 打开正文
 * @param onRemove 单条删除（行尾删除图标触发）
 * @param onClearAll 清空全部历史（顶栏「清空」二次确认后触发）
 * @param onKeywordChange 关键字变化（顶栏放大镜展开的输入框）；空串 = 清除过滤
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopicHistoryScreen(
    state: TopicHistoryUiState,
    onBack: () -> Unit,
    onOpen: (TopicHistoryEntry) -> Unit,
    onRemove: (Long) -> Unit,
    onClearAll: () -> Unit,
    onKeywordChange: (String) -> Unit,
) {
    // 清空整份历史的二次确认弹窗状态；null = 未弹出
    var pendingClear by remember { mutableStateOf(false) }
    // 顶栏搜索开关：关键字非空时（从搜索态返回来）默认展开
    var searchOpen by remember { mutableStateOf(state.keyword.isNotBlank()) }
    // 滚动状态提到 `when` 外层：loading / error / 空态 任何一次替换分支都会把 LazyColumn
    // 连同它内部 remember 的 LazyListState 一起移出组合，再挂回来就回顶了。
    // 放在这里，配合路由层 SaveableStateHolder（routeKey "topic-history"），
    // 「点一条主题 → 返回」能停在原来的滚动位置。
    val listState = rememberLazyListState()

    // 关键字真的变了（用户重新输入 / 清除）才回列表顶部；首次进入组合不算变化，
    // 否则「点一条主题再返回」会被这里强制回顶，把位置恢复又破坏掉。
    var lastKeyword by remember { mutableStateOf(state.keyword) }
    LaunchedEffect(state.keyword) {
        if (state.keyword != lastKeyword) {
            lastKeyword = state.keyword
            if (state.visibleEntries.isNotEmpty()) listState.scrollToItem(0)
        }
    }

    Scaffold(
        topBar = {
            Column {
                NgaSectionTopBar(
                    title = "主题历史",
                    onBack = onBack,
                    actions = {
                        IconButton(
                            onClick = {
                                if (searchOpen) {
                                    // 收起搜索 = 退出搜索态，回到全量列表
                                    searchOpen = false
                                    onKeywordChange("")
                                } else {
                                    searchOpen = true
                                }
                            },
                        ) {
                            Icon(
                                NgaIcons.Search,
                                contentDescription = if (searchOpen) "收起搜索" else "搜索",
                            )
                        }
                        TextButton(onClick = { pendingClear = true }) { Text("清空") }
                    },
                )
                if (searchOpen) {
                    HistorySearchField(keyword = state.keyword, onKeywordChange = onKeywordChange)
                }
            }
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

                // 有记录但当前关键字没命中：与「还没有浏览记录」分开提示
                state.visibleEntries.isEmpty() -> NoMatchBlock(keyword = state.keyword)

                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    itemsIndexed(state.visibleEntries, key = { _, entry -> entry.tid }) { index, entry ->
                        HistoryTopicRow(
                            entry = entry,
                            zebra = index % 2 == 1,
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

/**
 * 一行历史记录：外层负责斑马底色与行尾删除，行主体沿用主题列表页的 [TopicRow]。
 *
 * `TopicRow` 自带 `fillMaxWidth` 与点击态，斑马色不能由它画（它按自身宽度铺，
 * 右侧删除按钮那一截会留白），所以这里 `zebra = false`，底色画在整行 [Row] 上。
 */
@Composable
private fun HistoryTopicRow(
    entry: TopicHistoryEntry,
    zebra: Boolean,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (zebra) {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.9f)
                } else {
                    Color.Transparent
                },
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.weight(1f)) {
            TopicRow(
                topic = entry.toTopicSummary(),
                zebra = false,
                onClick = onClick,
                // 第四行右侧改显「浏览 · <我浏览该帖的时间>」（需求口径）
                browseAtSeconds = entry.browseAtSeconds(),
                footer = {
                    Text(
                        text = historyLocationLabel(entry),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
            )
        }
        // 单条删除：不二次确认（只有「清空整份」走确认弹窗）；
        // 误删后再次浏览该主题即可重新记录，代价可控。
        IconButton(onClick = onRemove) {
            Icon(HistoryDeleteIcon, contentDescription = "删除该记录")
        }
    }
}

/**
 * 顶栏展开的关键字输入框：匹配主题标题或作者用户名（本地过滤，最多 100 条，输入即生效）。
 * 键盘「搜索」键只负责收起键盘，过滤已随输入实时完成。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HistorySearchField(
    keyword: String,
    onKeywordChange: (String) -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    OutlinedTextField(
        value = keyword,
        onValueChange = onKeywordChange,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .focusRequester(focusRequester),
        singleLine = true,
        placeholder = { Text("搜索主题标题或作者") },
        leadingIcon = { Icon(NgaIcons.Search, contentDescription = null) },
        trailingIcon = {
            if (keyword.isNotEmpty()) {
                IconButton(onClick = { onKeywordChange("") }) {
                    Icon(HistoryClearIcon, contentDescription = "清除关键字")
                }
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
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

@Composable
private fun NoMatchBlock(keyword: String) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "没有匹配的记录",
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            text = "没有标题或作者包含「${keyword.trim()}」的浏览记录，清除关键字可查看全部",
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

/** 输入框内的「清除关键字」图标（Outlined.Close 矢量路径，同 `NgaIcons` 的就地落法）。 */
private val HistoryClearIcon: ImageVector = ImageVector.Builder(
    name = "TopicHistoryClear",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    addPath(
        pathData = PathData {
            moveTo(19.0f, 6.41f)
            lineTo(17.59f, 5.0f)
            lineTo(12.0f, 10.59f)
            lineTo(6.41f, 5.0f)
            lineTo(5.0f, 6.41f)
            lineTo(10.59f, 12.0f)
            lineTo(5.0f, 17.59f)
            lineTo(6.41f, 19.0f)
            lineTo(12.0f, 13.41f)
            lineTo(17.59f, 19.0f)
            lineTo(19.0f, 17.59f)
            lineTo(13.41f, 12.0f)
            close()
        },
        pathFillType = PathFillType.NonZero,
        fill = SolidColor(Color.Black),
    )
}.build()
