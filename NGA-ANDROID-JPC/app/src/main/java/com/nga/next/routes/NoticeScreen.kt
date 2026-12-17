package com.nga.next.routes

import com.nga.next.ui.common.NgaBackButton

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.data.DefaultNoticeRepository
import com.nga.next.mmkv.MmkvNoticeWatermark
import com.nga.next.ui.components.NgaIcons
import com.nga.next.ui.notice.NoticeRow
import com.nga.next.viewmodel.NoticeUiState
import com.nga.next.viewmodel.NoticeViewModel
import com.nga.webapi.api.NoticeApi
import com.nga.webapi.model.NOTICE_MISSING_TOPIC_MESSAGE
import com.nga.webapi.model.NoticeBox
import kotlinx.coroutines.launch

/**
 * /notices（9.1–9.4）：对齐 nga-kot `NoticeActivity`——**单列表、无 tab**，
 * 三分类信箱在展示层合并并按时间倒序；下拉刷新重新拉取。
 *
 * - 链接跳转口径对齐 web-vite `NoticesDrawer.vue`：楼层按钮走 [onOpenTopicAtPid]
 *   （tid+pid，`to=1` 定位）；「查看主题」走 [onOpenTopic]；「查看私信」走
 *   [onOpenMessage]（mid=field 6，mid=0 进列表）；缺 tid 的楼层按钮弹出同口径提示；
 * - 行内「更多」菜单：9.4 关闭/开启该主题回复提醒（无读状态接口，两项由用户选）；
 * - 右上菜单：清空（二次确认），分本地水位推进 / 远程 `__act=del` 两档；
 * - 依赖在 VM 工厂自建（AppContainer 未加字段，导航挂载由 HomeScreen 统一合并）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoticeScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenTopic: (Long) -> Unit = {},
    onOpenMessage: (Long) -> Unit = {},
    onOpenTopicAtPid: (Long, Long) -> Unit = { _, _ -> },
) {
    val vm: NoticeViewModel = viewModel(key = "notices") {
        NoticeViewModel(
            repo = DefaultNoticeRepository(NoticeApi(container.ngaClient)),
            watermark = MmkvNoticeWatermark,
            selfUidProvider = { container.accountRepository.cachedUid },
        )
    }
    val state by vm.uiState.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var menuOpen by remember { mutableStateOf(false) }
    // 待二次确认的清空档位：null=未选中；false=只清本地；true=连远程一起清
    var pendingClear by remember { mutableStateOf<Boolean?>(null) }

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            vm.consumeMessage()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("提醒") },
                navigationIcon = { NgaBackButton(onClick = onBack) },
                actions = {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(NgaIcons.MoreVert, contentDescription = "更多")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("只清本地（保留服务端）") },
                            onClick = { menuOpen = false; pendingClear = false },
                        )
                        DropdownMenuItem(
                            text = { Text("清空远程（不可逆）") },
                            onClick = { menuOpen = false; pendingClear = true },
                        )
                        // 边界结论（全部已读）：服务端 `noti get_all` 没有单条 / 全部已读接口，
                        // 拉取即把 unread 归零（§9.21.1）；本地也没有提醒缓存表可读。本端「全部已读」
                        // 在能力上等价于「只清本地」（推进本地水位，见上方两档清空），不造已读接口、
                        // 也不新增已读缓存表（那是 B1.6 规模，留遗留），故这里不加菜单项。
                    }
                },
            )
        },
    ) { padding ->
        // 下拉刷新：对齐基准 SwipeRefreshLayout；刷新期间沿用 Loading 三态，错误态给重试入口。
        PullToRefreshBox(
            isRefreshing = state is NoticeUiState.Loading,
            onRefresh = { vm.reload() },
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            when (val s = state) {
                NoticeUiState.Loading -> Column(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) { CircularProgressIndicator() }

                is NoticeUiState.Error -> Column(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = if (s.needLogin) "${s.message}（请先登录）" else s.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (s.needLogin) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.error,
                    )
                    TextButton(onClick = { vm.reload() }) { Text("重试") }
                }

                is NoticeUiState.Loaded -> {
                    val items = (s.box.reply + s.box.message + s.box.system)
                        .sortedByDescending { it.time }
                    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                        if (items.isEmpty()) {
                            item { EmptyHint(emptyText(s.box)) }
                        }
                        items(items, key = { "${it.type}-${it.time}-${it.tid}-${it.pid}" }) { item ->
                            NoticeRow(
                                item = item,
                                onOpenTopic = onOpenTopic,
                                onOpenMessage = onOpenMessage,
                                onOpenTopicAtPid = onOpenTopicAtPid,
                                onMissingTopic = {
                                    scope.launch { snackbar.showSnackbar(NOTICE_MISSING_TOPIC_MESSAGE) }
                                },
                                onToggleNotice = vm::togglePostNotice,
                            )
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }

    pendingClear?.let { remote ->
        AlertDialog(
            onDismissRequest = { pendingClear = null },
            title = { Text("清空提醒") },
            text = {
                Text(
                    if (remote) "将清空服务端提醒且不可恢复；本地旧提醒也会一并隐藏。"
                    else "仅从本地列表隐藏提醒，服务端数据保留。",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingClear = null
                    vm.clearAll(remote = remote)
                }) { Text("清空") }
            },
            dismissButton = { TextButton(onClick = { pendingClear = null }) { Text("取消") } },
        )
    }
}

@Composable
private fun EmptyHint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(24.dp),
    )
}

/** 空态区分「确实没有」与「被本地水位清空」（§9.24.1）。 */
private fun emptyText(box: NoticeBox): String =
    if (box.isEmpty) "暂无提醒" else "已被本地清空（水位之后的提醒会显示在这里）"
