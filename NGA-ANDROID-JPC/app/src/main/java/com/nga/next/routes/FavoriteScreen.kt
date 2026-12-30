package com.nga.next.routes

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.data.DefaultFavoriteRepository
import com.nga.next.data.FavorSyncManager
import com.nga.next.ui.bbcode.BbCodeContext
import com.nga.next.ui.common.NgaBackButton
import com.nga.next.ui.common.PageJumpDialog
import com.nga.next.ui.common.rememberFloatActionsVisible
import com.nga.next.ui.forum.TopicHitReplyBlock
import com.nga.next.ui.forum.TopicListFloatActions
import com.nga.next.ui.forum.TopicRow
import com.nga.next.viewmodel.FavoriteUiState
import com.nga.next.viewmodel.FavoriteViewModel
import com.nga.webapi.api.FavoriteApi
import com.nga.webapi.model.FavoriteFolder
import com.nga.webapi.model.TopicSummary
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 收藏夹（10.1/10.2 只读）：夹列表 ↔ 夹内分页，页内两态切换，不占新路由。
 *
 * 受限行（`denied`）按不可点行渲染；楼层收藏行与主楼收藏行在列表里无法区分
 * （`tpcurl` 的 fav 标记按 tid 生成，见 FavorApi.md #3 实测第 4 条），均按主题行跳转。
 *
 * 注意：导航挂载由 HomeScreen 统一合并（多会话分工，见任务纪律），
 * 依赖在 VM 工厂里自建（AppContainer 未加字段）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoriteScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenTopic: (Long) -> Unit = {},
    /** 楼层收藏行“跳转到该回复”与正文楼层链接：带 pid 打开主题。 */
    onOpenTopicAtPid: (Long, Long) -> Unit = { tid, _ -> onOpenTopic(tid) },
    /** 楼层收藏正文里的用户链接。 */
    onOpenUser: (Long) -> Unit = {},
    /** 未登录时引导去账号页（收藏夹全量需登录态）。 */
    onNeedLogin: () -> Unit = {},
) {
    val bbCodeContext = remember(onOpenTopic, onOpenUser) {
        BbCodeContext(onOpenTopic = onOpenTopic, onOpenUser = onOpenUser)
    }
    // key 里带当前账号：登录态/切号后重新进入就是新 VM（否则会看到上一个账号的空夹快照）
    val activeUid by container.accountRepository.activeUid.collectAsState(
        initial = container.accountRepository.cachedUid,
    )
    val vm: FavoriteViewModel = viewModel(key = "favorite-${activeUid ?: 0}") {
        FavoriteViewModel(
            DefaultFavoriteRepository(FavoriteApi(container.ngaClient)),
            favorSync = FavorSyncManager(container.forumApi).toSyncAction(),
        )
    }
    val state by vm.uiState.collectAsStateWithLifecycle()
    val syncing by vm.syncing.collectAsStateWithLifecycle()
    val syncMessage by vm.syncMessage.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    // 夹内翻页与主题列表页共用同一套：滚动隐藏右下浮动刷新/页码 chip + 跳页弹窗 + 回顶
    val floatActionsVisible = rememberFloatActionsVisible(listState)
    var showJumpDialog by remember { mutableStateOf(false) }
    // 夹内态按系统返回键先回夹列表：直接 pop 整个 Screen 会退出收藏页（真机踩过）
    BackHandler(enabled = state is FavoriteUiState.TopicList || state is FavoriteUiState.LoadingTopics) {
        vm.loadFolders()
    }
    val scope = rememberCoroutineScope()
    // 翻页/刷新整页替换，一律回到列表顶部（同 TopicListScreen.goPage）
    fun goPage(action: () -> Unit) {
        action()
        scope.launch { listState.scrollToItem(0) }
    }
    val snackbar = remember { SnackbarHostState() }
    val notify: (String) -> Unit = { msg -> scope.launch { snackbar.showSnackbar(msg) } }
    // 3.5：收藏同步一次性结果（成功 / 失败），展示后消费清空
    LaunchedEffect(syncMessage) {
        syncMessage?.let {
            snackbar.showSnackbar(it)
            vm.consumeSyncMessage()
        }
    }
    // 10.5/10.6：改夹 / 删夹的弹层状态
    var menuFolder by remember { mutableStateOf<FavoriteFolder?>(null) }
    var renameFolder by remember { mutableStateOf<FavoriteFolder?>(null) }
    var deleteFolder by remember { mutableStateOf<FavoriteFolder?>(null) }
    // 10.4：夹内取消收藏
    var removeTarget by remember { mutableStateOf<TopicSummary?>(null) }
    // 3.5：收藏同步确认弹窗
    var confirmSync by remember { mutableStateOf(false) }

    menuFolder?.let { folder ->
        FolderActionMenu(
            folder = folder,
            onDismiss = { menuFolder = null },
            onRename = { menuFolder = null; renameFolder = folder },
            onTogglePublic = {
                menuFolder = null
                vm.modifyFolder(folder, opt = folder.optValue xor 1, onDone = notify)
            },
            onSetDefault = {
                menuFolder = null
                vm.modifyFolder(folder, opt = folder.optValue or 2, onDone = notify)
            },
            onDelete = { menuFolder = null; deleteFolder = folder },
        )
    }
    renameFolder?.let { folder ->
        FolderRenameDialog(
            folder = folder,
            onDismiss = { renameFolder = null },
            onConfirm = { name ->
                renameFolder = null
                vm.modifyFolder(folder, name = name, onDone = notify)
            },
        )
    }
    deleteFolder?.let { folder ->
        ConfirmDeleteFolderDialog(
            folder = folder,
            onDismiss = { deleteFolder = null },
            onConfirm = {
                deleteFolder = null
                vm.deleteFolder(folder, onDone = notify)
            },
        )
    }
    removeTarget?.let { topic ->
        ConfirmRemoveFavoriteDialog(
            topic = topic,
            onDismiss = { removeTarget = null },
            onConfirm = {
                removeTarget = null
                val s = state as? FavoriteUiState.TopicList
                if (s != null) {
                    vm.removeFavorite(s.folder, topic.favorRowKey, s.page, onDone = notify)
                }
            },
        )
    }
    if (confirmSync) {
        ConfirmSyncFavoritesDialog(
            syncing = syncing,
            onDismiss = { confirmSync = false },
            onConfirm = {
                confirmSync = false
                vm.syncFavorites()
            },
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            val s = state as? FavoriteUiState.TopicList
            if (s != null && s.items.isNotEmpty()) {
                AnimatedVisibility(
                    visible = floatActionsVisible,
                    enter = fadeIn() + slideInVertically(initialOffsetY = { it / 2 }),
                    exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 2 }),
                ) {
                    TopicListFloatActions(
                        page = s.page.coerceAtLeast(1),
                        totalPages = s.totalPages,
                        refreshing = false,
                        onPagerClick = { showJumpDialog = true },
                        onRefresh = { goPage { vm.gotoPage(s.folder, s.page) } },
                    )
                }
            }
        },
        topBar = {
            val inFolder = state is FavoriteUiState.TopicList || state is FavoriteUiState.LoadingTopics
            TopAppBar(
                title = {
                    Text(
                        text = when (val s = state) {
                            is FavoriteUiState.TopicList -> s.folder.name
                            is FavoriteUiState.LoadingTopics -> s.folder.name
                            else -> "收藏夹"
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    NgaBackButton(onClick = {
                        if (inFolder) vm.loadFolders() else onBack()
                    })
                },
                actions = {
                    TextButton(onClick = { vm.loadFolders() }) { Text("刷新") }
                    TextButton(
                        onClick = { confirmSync = true },
                        enabled = !syncing,
                    ) {
                        if (syncing) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp))
                        } else {
                            Text("同步收藏")
                        }
                    }
                },
            )
        },
    ) { padding ->
        val jumpState = state as? FavoriteUiState.TopicList
        if (showJumpDialog && jumpState != null) {
            PageJumpDialog(
                current = jumpState.page.coerceAtLeast(1),
                total = jumpState.totalPages,
                onDismiss = { showJumpDialog = false },
                onJump = { page ->
                    showJumpDialog = false
                    goPage { vm.gotoPage(jumpState.folder, page) }
                },
            )
        }
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            when (val s = state) {
                FavoriteUiState.LoadingFolders, is FavoriteUiState.LoadingTopics -> LoadingBlock()

                is FavoriteUiState.Error -> ErrorBlock(
                    message = s.message,
                    needLogin = s.needLogin,
                    onRetry = { vm.loadFolders() },
                    onNeedLogin = onNeedLogin,
                )

                is FavoriteUiState.FolderList -> FolderListBlock(
                    folders = s.folders,
                    onOpen = { vm.openFolder(it) },
                    onLongPress = { menuFolder = it },
                )

                is FavoriteUiState.TopicList -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 144.dp),
                ) {
                    if (s.isEmptyPage) {
                        item { EmptyPageBlock() }
                    }
                    // key 带 favorRowKey：同一 tid 的主楼行与楼层行是两条不同收藏
                    items(s.items, key = { it.favorRowKey }) { topic ->
                        val hitPid = topic.hitPid?.takeIf { it > 0 }
                        if (hitPid != null && !topic.isDeniedRow) {
                            // 楼层收藏：行本体复用主题列表/搜索页的 TopicRow，`__P` 命中回复走 TopicHitReplyBlock
                            // 作 footer（与「TA 的回复」、搜索页回复档同款），长按仍是取消收藏。
                            TopicRow(
                                topic = topic,
                                zebra = false,
                                onClick = { onOpenTopic(topic.openTid) },
                                onLongClick = { removeTarget = topic },
                                footer = {
                                    TopicHitReplyBlock(
                                        topic = topic,
                                        onOpenReply = { pid -> onOpenTopicAtPid(topic.tid, pid) },
                                        bbCodeContext = bbCodeContext,
                                    )
                                },
                            )
                        } else {
                            FavoriteTopicRow(
                                topic = topic,
                                onClick = { if (!topic.isDeniedRow) onOpenTopic(topic.tid) },
                                onLongPress = { if (!topic.isDeniedRow) removeTarget = topic },
                            )
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

/** 收藏夹列表（不再按公开/默认/私密分组出 tab，直接展示全部夹）。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderListBlock(
    folders: List<FavoriteFolder>,
    onOpen: (FavoriteFolder) -> Unit,
    onLongPress: (FavoriteFolder) -> Unit = {},
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (folders.isEmpty()) {
            Text(
                text = "还没有收藏夹",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(24.dp),
            )
        }
        folders.forEach { folder ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        onClick = { onOpen(folder) },
                        onLongClick = { onLongPress(folder) },
                    ),
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = folder.name.ifBlank { "未命名的收藏夹" },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                        )
                        if (folder.isDefault) {
                            Text(
                                text = "默认",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    Text(
                        text = "${folder.length} 条收藏" + if (folder.isPublic) " · 公开" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FavoriteTopicRow(
    topic: TopicSummary,
    onClick: () -> Unit,
    onLongPress: () -> Unit = {},
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                enabled = !topic.isDeniedRow,
                onClick = onClick,
                onLongClick = onLongPress,
            )
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = topic.displaySubject.ifBlank { "(无标题)" },
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (topic.fontBits and 32 != 0) FontWeight.Bold else FontWeight.Normal,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (topic.isDeniedRow) {
                Text(
                    text = topic.error.ifBlank { "不可见" },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            } else {
                // 楼层收藏：同一 tid 的主楼行与楼层行标题一模一样，必须给个区分标志
                topic.hitPid?.takeIf { it > 0 }?.let {
                    Text(
                        text = "楼层收藏",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Text(
                    text = topic.displayAuthor.ifBlank { "未知" },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = formatTime(topic.lastpost),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (topic.isFavored) {
                    Text(
                        text = "★",
                        style = MaterialTheme.typography.labelSmall,
                        color = androidx.compose.ui.graphics.Color(0xFFF0A020),
                    )
                }
            }
        }
        // 被收藏的那层正文摘要（`__P.content`），便于在列表里认出收藏了哪一层
        topic.hitContent?.takeIf { it.isNotBlank() && !topic.isDeniedRow }?.let { content ->
            Text(
                text = content.replace('\n', ' '),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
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
private fun ErrorBlock(
    message: String,
    needLogin: Boolean,
    onRetry: () -> Unit,
    onNeedLogin: () -> Unit = {},
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(message, style = MaterialTheme.typography.bodyMedium)
        if (needLogin) {
            OutlinedButton(onClick = onNeedLogin) { Text("去登录") }
        } else {
            OutlinedButton(onClick = onRetry) { Text("重新加载") }
        }
    }
}

@Composable
private fun EmptyPageBlock() {
    Column(
        modifier = Modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("这一页没有内容", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private val TIME_FMT = DateTimeFormatter.ofPattern("HH:mm")
private val DATE_FMT = DateTimeFormatter.ofPattern("MM-dd")

private fun formatTime(epochSeconds: Long): String {
    if (epochSeconds <= 0) return ""
    val zone = ZoneId.systemDefault()
    val time = Instant.ofEpochSecond(epochSeconds).atZone(zone)
    val today = LocalDate.now(zone)
    return when {
        time.toLocalDate() == today -> time.format(TIME_FMT)
        time.year == today.year -> time.format(DATE_FMT)
        else -> time.format(DateTimeFormatter.ofPattern("yyyy-MM-dd"))
    }
}

// ---------------- 10.5 / 10.6：夹操作菜单与两个确认层 ----------------

/**
 * 夹卡片长按菜单（10.5/10.6）：重命名 / 公开切换 / 设默认 / 删除。
 *
 * 用 `DropdownMenu` 自带 popup 定位，`offset` 把锚点从左上角挪到窗口中部——
 * 本菜单位于 Scaffold 之前调用，没有可包裹的锚点控件，靠 offset 让弹层出现在手指附近。
 */
@Composable
private fun FolderActionMenu(
    folder: FavoriteFolder,
    onDismiss: () -> Unit,
    onRename: () -> Unit,
    onTogglePublic: () -> Unit,
    onSetDefault: () -> Unit,
    onDelete: () -> Unit,
) {
    DropdownMenu(expanded = true, onDismissRequest = onDismiss, offset = DpOffset(200.dp, 420.dp)) {
        DropdownMenuItem(text = { Text("重命名") }, onClick = onRename)
        DropdownMenuItem(
            text = { Text(if (folder.isPublic) "设为私密" else "设为公开") },
            onClick = onTogglePublic,
        )
        DropdownMenuItem(
            text = { Text(if (folder.isDefault) "已是默认收藏夹" else "设为默认") },
            onClick = onSetDefault,
            enabled = !folder.isDefault,
        )
        DropdownMenuItem(
            text = { Text("删除收藏夹", color = MaterialTheme.colorScheme.error) },
            onClick = onDelete,
        )
    }
}

@Composable
private fun FolderRenameDialog(
    folder: FavoriteFolder,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember(folder.id) { mutableStateOf(folder.name) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("重命名收藏夹") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text("名称") },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name.trim()) },
                enabled = name.isNotBlank() && name.trim() != folder.name,
            ) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun ConfirmDeleteFolderDialog(
    folder: FavoriteFolder,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("删除收藏夹") },
        text = {
            Text(
                "确定删除「${folder.name.ifBlank { "未命名的收藏夹" }}」？" +
                    "夹内 ${folder.length} 条收藏会一并移除，无法恢复。",
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("删除", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/** 10.4 夹内取消收藏确认：楼层行要显示 pid，避免和同 tid 的主楼行搞混。 */
@Composable
private fun ConfirmRemoveFavoriteDialog(
    topic: TopicSummary,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val floor = topic.hitPid?.takeIf { it > 0 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("取消收藏") },
        text = {
            Text(
                "确定取消「${topic.displaySubject.ifBlank { "(无标题)" }}」" +
                    (floor?.let { "的楼层（pid $it）" } ?: "的收藏") + "？",
            )
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("取消收藏") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("保留") } },
    )
}

/** 3.5 收藏同步确认：以服务端为准对齐收藏夹，提示覆盖语义后再提交。 */
@Composable
private fun ConfirmSyncFavoritesDialog(
    syncing: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("同步收藏夹") },
        text = {
            Text(
                "将以服务端为准对齐本地收藏夹，跨端未同步的收藏可能被覆盖或移除。" +
                    "确定现在同步吗？",
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = !syncing) { Text("同步") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}