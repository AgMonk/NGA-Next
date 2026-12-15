package com.nga.next.routes

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.data.DefaultMessageRepository
import com.nga.next.data.DefaultSearchRepository
import com.nga.next.data.displayTitle
import com.nga.next.data.isSystemThread
import com.nga.next.viewmodel.MessageBlacklistUiState
import com.nga.next.viewmodel.MessageBlacklistViewModel
import com.nga.next.viewmodel.MessageListUiState
import com.nga.next.viewmodel.MessageListViewModel
import com.nga.next.viewmodel.MessageThreadUiState
import com.nga.next.viewmodel.MessageThreadViewModel
import com.nga.webapi.api.MessageApi
import com.nga.webapi.model.MessageThread
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * /messages（9.5–9.8 / 2.6）：私信会话列表 + 阅读页 + 黑名单管理，**单入口自包含导航**——
 * 三级视图用内部状态切换（BackHandler 逐级返回），只占一条路由，
 * HomeScreen 挂载时与 UserScreen 模式一致（VM 工厂自建，AppContainer 无新字段）。
 *
 * - 列表（9.5）：last_modify 倒序；「下一页空 = 到底」；新建入口（9.6，每日 1 对话配额）+ 黑名单入口（9.8）；
 * - 阅读：消息时间正序；回复框（9.6，系统会话禁用）；「⋯」菜单退出会话/删除会话（9.7，
 *   del_topic 普通账号报「权限不够」透传）；
 * - 黑名单（9.8 / 2.6）：全量列表 + UID/用户名加入（用户名经 9.4 反查）+ 移出。
 */
@Composable
fun MessagesScreen(
    container: AppContainer,
    onBack: () -> Unit,
) {
    var viewCode by rememberSaveable { mutableStateOf(VIEW_LIST) }
    var currentMid by rememberSaveable { mutableStateOf(0L) }
    BackHandler(enabled = viewCode != VIEW_LIST) { viewCode = VIEW_LIST }

    when (viewCode) {
        VIEW_THREAD -> MessageThreadContent(
            container = container,
            mid = currentMid,
            selfUid = container.accountRepository.cachedUid,
            onBackToList = { viewCode = VIEW_LIST },
        )

        VIEW_BLACKLIST -> MessageBlacklistContent(
            container = container,
            onBackToList = { viewCode = VIEW_LIST },
        )

        else -> MessageListContent(
            container = container,
            onBack = onBack,
            onOpenThread = {
                currentMid = it
                viewCode = VIEW_THREAD
            },
            onOpenBlacklist = { viewCode = VIEW_BLACKLIST },
        )
    }
}

private const val VIEW_LIST = "list"
private const val VIEW_THREAD = "thread"
private const val VIEW_BLACKLIST = "blacklist"

// ---------- 列表（9.5 + 9.6 新建 + 9.8 入口） ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MessageListContent(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenThread: (Long) -> Unit,
    onOpenBlacklist: () -> Unit,
) {
    val vm: MessageListViewModel = viewModel(key = "messages") {
        MessageListViewModel(DefaultMessageRepository(MessageApi(container.ngaClient)))
    }
    val state by vm.uiState.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    var createOpen by remember { mutableStateOf(false) }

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
                title = { Text("私信") },
                navigationIcon = { TextButton(onClick = onBack) { Text("返回") } },
                actions = {
                    TextButton(onClick = onOpenBlacklist) { Text("黑名单") }
                    TextButton(onClick = { createOpen = true }) { Text("新建") }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize().padding(horizontal = 16.dp)) {
            when (val s = state) {
                MessageListUiState.Loading -> Column(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) { CircularProgressIndicator() }

                is MessageListUiState.Error -> Text(
                    text = if (s.needLogin) "${s.message}（请先登录）" else s.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (s.needLogin) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                )

                is MessageListUiState.Loaded -> LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    if (s.threads.isEmpty()) {
                        item { EmptyHint("还没有私信会话") }
                    }
                    items(s.threads, key = { it.mid }) { thread ->
                        ThreadRow(thread = thread, onClick = { onOpenThread(thread.mid) })
                        HorizontalDivider()
                    }
                    if (s.threads.isNotEmpty()) item {
                        PagerRow(
                            label = "第 ${s.page} 页",
                            hasPrev = s.hasPrev,
                            hasNext = true, // 服务端不回总页数，下一页空即到底（点了会提示）
                            nextText = if (s.loadingMore) "加载中…" else "下一页",
                            onPrev = { vm.gotoPage(s.page - 1) },
                            onNext = { vm.nextPage() },
                        )
                    }
                }
            }
        }
    }

    if (createOpen) {
        NewMessageDialog(onDismiss = { createOpen = false }, onSend = { sub, content, to ->
            createOpen = false
            vm.create(sub, content, to)
        })
    }
}

@Composable
private fun ThreadRow(thread: MessageThread, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = thread.displayTitle(),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (thread.isSystemThread()) {
                Text(
                    text = "系统",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row {
            Text(
                text = thread.lastFromUsername.ifBlank { thread.fromUsername },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${thread.posts} 条 · ${formatTime(thread.lastModify)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun NewMessageDialog(onDismiss: () -> Unit, onSend: (String, String, String) -> Unit) {
    var subject by remember { mutableStateOf("") }
    var to by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新建私信") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = to,
                    onValueChange = { to = it },
                    label = { Text("收件人（UID 或用户名，多个用逗号分隔）") },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = subject,
                    onValueChange = { subject = it },
                    label = { Text("标题（1–65 字符）") },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    label = { Text("正文") },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSend(subject, content, to) }) { Text("发送") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

// ---------- 阅读页（9.5 阅读 + 9.6 回复 + 9.7 退出/删除） ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MessageThreadContent(
    container: AppContainer,
    mid: Long,
    selfUid: Long?,
    onBackToList: () -> Unit,
) {
    val vm: MessageThreadViewModel = viewModel(key = "thread-$mid") {
        MessageThreadViewModel(
            repo = DefaultMessageRepository(MessageApi(container.ngaClient)),
            mid = mid,
            selfUidProvider = { selfUid },
            onLeft = onBackToList,
        )
    }
    val state by vm.uiState.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val snackbar = remember { SnackbarHostState() }
    var menuOpen by remember { mutableStateOf(false) }
    var replyText by remember { mutableStateOf("") }

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            vm.consumeMessage()
        }
    }
    // 新消息追加后停到列表末尾（阅读页按时间正序，最新在最下）
    LaunchedEffect((state as? MessageThreadUiState.Loaded)?.messages?.size) {
        val n = (state as? MessageThreadUiState.Loaded)?.messages?.size ?: 0
        if (n > 0) listState.animateScrollToItem(n - 1)
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(threadTitle(state, mid)) },
                navigationIcon = { TextButton(onClick = onBackToList) { Text("返回") } },
                actions = {
                    IconButton(onClick = { menuOpen = true }) { Text("⋯") }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("退出会话") },
                            onClick = { menuOpen = false; vm.leave() },
                        )
                        DropdownMenuItem(
                            text = { Text("删除会话（普通账号受限）") },
                            onClick = { menuOpen = false; vm.delete() },
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize().padding(horizontal = 16.dp)) {
            when (val s = state) {
                MessageThreadUiState.Loading -> Column(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) { CircularProgressIndicator() }

                is MessageThreadUiState.Error -> Text(
                    text = if (s.needLogin) "${s.message}（请先登录）" else s.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (s.needLogin) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                )

                is MessageThreadUiState.Loaded -> {
                    LazyColumn(state = listState, modifier = Modifier.weight(1f)) {
                        if (s.hasPrev) item {
                            TextButton(onClick = { vm.gotoPage(s.page - 1) }) { Text("加载更早") }
                        }
                        if (s.messages.isEmpty()) {
                            item { EmptyHint("会话没有消息") }
                        }
                        items(s.messages, key = { it.id }) { m ->
                            MessageRow(
                                sender = s.users[m.from.toString()]?.username
                                    .orEmpty()
                                    .ifBlank { if (m.from <= 0) "系统" else "UID ${m.from}" },
                                content = m.content,
                                time = m.time,
                            )
                        }
                        if (s.nextPage.isNotBlank()) item {
                            TextButton(onClick = { vm.nextPage() }) { Text("加载更晚") }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (s.isSystemSession) {
                            Text(
                                text = "系统会话不支持回复",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                        } else {
                            OutlinedTextField(
                                value = replyText,
                                onValueChange = { replyText = it },
                                placeholder = { Text("回复…") },
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedButton(
                                enabled = replyText.isNotBlank(),
                                onClick = {
                                    vm.reply(replyText)
                                    replyText = ""
                                },
                            ) { Text("发送") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageRow(sender: String, content: String, time: Long) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row {
            Text(
                text = sender,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = formatTime(time),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        Text(text = content, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun threadTitle(state: MessageThreadUiState, mid: Long): String =
    (state as? MessageThreadUiState.Loaded)?.messages?.firstOrNull()?.subject?.takeIf { it.isNotBlank() }
        ?: "会话 $mid"

@Composable
private fun EmptyHint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(24.dp),
    )
}

@Composable
private fun PagerRow(label: String, hasPrev: Boolean, hasNext: Boolean, nextText: String, onPrev: () -> Unit, onNext: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedButton(onClick = onPrev, enabled = hasPrev) { Text("上一页") }
        Text(label, modifier = Modifier.padding(horizontal = 12.dp))
        OutlinedButton(onClick = onNext, enabled = hasNext) { Text(nextText) }
    }
}

// ---------- 黑名单（9.8 / 2.6） ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MessageBlacklistContent(
    container: AppContainer,
    onBackToList: () -> Unit,
) {
    val vm: MessageBlacklistViewModel = viewModel(key = "message-blacklist") {
        MessageBlacklistViewModel(
            repo = DefaultMessageRepository(MessageApi(container.ngaClient)),
            resolveUidByUsername = { name ->
                DefaultSearchRepository(com.nga.webapi.api.SearchApi(container.ngaClient))
                    .resolveUidByUsername(name)
            },
        )
    }
    val state by vm.uiState.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var input by remember { mutableStateOf("") }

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
                title = { Text("私信黑名单") },
                navigationIcon = { TextButton(onClick = onBackToList) { Text("返回") } },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize().padding(horizontal = 16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("UID 或用户名") },
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(
                    enabled = input.isNotBlank(),
                    onClick = {
                        vm.add(input)
                        input = ""
                    },
                ) { Text("加入") }
            }

            when (val s = state) {
                MessageBlacklistUiState.Loading -> Column(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) { CircularProgressIndicator() }

                is MessageBlacklistUiState.Error -> Text(
                    text = if (s.needLogin) "${s.message}（请先登录）" else s.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (s.needLogin) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                )

                is MessageBlacklistUiState.Loaded -> LazyColumn(modifier = Modifier.fillMaxSize()) {
                    if (s.users.isEmpty()) {
                        item { EmptyHint("黑名单为空（§7：无黑名单时服务端返回空对象，不是错误）") }
                    }
                    items(s.users, key = { it.uid }) { u ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = u.username.ifBlank { "UID ${u.uid}" },
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    text = "UID ${u.uid}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(onClick = { vm.remove(u.uid) }) {
                                Text("移出", color = MaterialTheme.colorScheme.error)
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

private val TIME_FMT = DateTimeFormatter.ofPattern("MM-dd HH:mm")

private fun formatTime(epochSeconds: Long): String {
    if (epochSeconds <= 0) return ""
    return Instant.ofEpochSecond(epochSeconds).atZone(ZoneId.systemDefault()).format(TIME_FMT)
}
