package com.nga.next.routes

import com.nga.next.ui.common.NgaBackButton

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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.data.DefaultNoticeRepository
import com.nga.next.data.noticeKey
import com.nga.next.mmkv.MmkvNoticeCache
import com.nga.next.mmkv.MmkvNoticeReadStore
import com.nga.next.data.NoticeUnreadCounter
import com.nga.next.mmkv.MmkvNoticeWatermark
import com.nga.next.mmkv.SettingsStore
import com.nga.next.ui.notice.NoticeRow
import com.nga.next.viewmodel.NoticeUiState
import com.nga.next.viewmodel.NoticeViewModel
import com.nga.next.worker.NoticeNotifier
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
 *   [onOpenMessage]（mid=field 6，含 `#SYSTEM#` 系统私信，实测即系统会话 id）；缺 tid 的楼层按钮弹出同口径提示；
 * - 本地未读（§9.21.1）：未读由本地已读表判定，未读条目显示「未读」角标 + 左侧红条；
 *   点击条目 / 「标为已读」/ 楼层与查看入口均标已读（跳转类点击同时进入目标页）；
 *   列表顶部提供「全部已读」；
 * - 9.4 的行内「更多 → 关闭/开启该主题回复提醒」入口已按用户要求取消（行内不再有更多按钮）；
 * - 清空提醒的方式在「设置 → 行为」选择（只清本地 / 清空远程），本页顶栏「清空」按选中方式
 *   二次确认后执行（默认只清本地，服务端数据保留）；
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
    val appContext = LocalContext.current.applicationContext
    val vm: NoticeViewModel = viewModel(key = "notices") {
        NoticeViewModel(
            repo = DefaultNoticeRepository(NoticeApi(container.ngaClient)),
            watermark = MmkvNoticeWatermark,
            cache = MmkvNoticeCache,
            readStore = MmkvNoticeReadStore,
            selfUidProvider = { container.accountRepository.cachedUid },
            onUnreadChanged = { uid -> NoticeUnreadCounter.refresh(uid) },
            onAllRead = { NoticeNotifier.cancel(appContext) },
        )
    }
    val state by vm.uiState.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()

    // 复用 activity 级 VM：每次重新打开提醒页都刷新一次（首次进入 Loading 不重复请求）。
    LaunchedEffect(Unit) { vm.onOpen() }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var pendingClear by remember { mutableStateOf(false) }
    val clearRemote = SettingsStore.noticeClearMode == SettingsStore.NOTICE_CLEAR_REMOTE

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
                    val loadedBox = (state as? NoticeUiState.Loaded)?.box
                    TextButton(
                        onClick = { pendingClear = true },
                        enabled = loadedBox != null && !loadedBox.isEmpty,
                    ) { Text("清空") }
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
                    val unreadCount = items.count { noticeKey(it) !in s.readKeys }
                    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                        if (items.isEmpty()) {
                            item { EmptyHint(emptyText(s.box)) }
                        } else {
                            // 本地未读摘要：未读 N 条 + 全部已读入口（对齐 web-vite 抽屉工具栏）。
                            item(key = "unread-header") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 16.dp, end = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = if (unreadCount > 0) "未读 $unreadCount 条" else "没有未读提醒",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (unreadCount > 0) MaterialTheme.colorScheme.error
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(
                                        onClick = { vm.markAllRead() },
                                        enabled = unreadCount > 0,
                                    ) { Text("全部已读") }
                                }
                                HorizontalDivider()
                            }
                        }
                        items(items, key = { "${it.type}-${it.time}-${it.tid}-${it.pid}" }) { item ->
                            NoticeRow(
                                item = item,
                                unread = noticeKey(item) !in s.readKeys,
                                onMarkRead = vm::markRead,
                                onOpenTopic = onOpenTopic,
                                onOpenMessage = onOpenMessage,
                                onOpenTopicAtPid = onOpenTopicAtPid,
                                onMissingTopic = {
                                    scope.launch { snackbar.showSnackbar(NOTICE_MISSING_TOPIC_MESSAGE) }
                                },
                            )
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }

    if (pendingClear) {
        AlertDialog(
            onDismissRequest = { pendingClear = false },
            title = { Text("清空提醒") },
            text = {
                Text(
                    (if (clearRemote) "当前方式：清空远程。将清空服务端提醒且不可恢复；本地旧提醒也会一并隐藏。"
                    else "当前方式：只清本地。仅从本地列表隐藏提醒，服务端数据保留。") +
                        "\n可在「设置 → 行为 → 清空提醒消息」中修改。",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingClear = false
                    vm.clearAll(remote = SettingsStore.noticeClearMode == SettingsStore.NOTICE_CLEAR_REMOTE)
                }) { Text("清空") }
            },
            dismissButton = { TextButton(onClick = { pendingClear = false }) { Text("取消") } },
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
