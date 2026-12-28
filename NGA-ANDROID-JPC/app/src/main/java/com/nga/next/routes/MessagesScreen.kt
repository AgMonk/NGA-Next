package com.nga.next.routes

import com.nga.next.ui.common.NgaBackButton

import androidx.activity.compose.BackHandler
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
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
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.data.DefaultMessageRepository
import com.nga.next.data.DefaultSearchRepository
import com.nga.next.data.displayTitle
import com.nga.next.data.displayToken
import com.nga.next.data.isSystemThread
import com.nga.next.data.joinRecipients
import com.nga.next.data.normalizeRecipients
import com.nga.next.data.recipientKey
import com.nga.next.ui.bbcode.BbCodeContent
import com.nga.next.ui.bbcode.BbCodeContext
import com.nga.next.ui.bbcode.ReplyTemplate
import com.nga.next.ui.bbcode.markdownCompatEnabled
import com.nga.next.ui.bbcode.parseBbCode
import com.nga.next.ui.user.UserAvatar
import com.nga.next.viewmodel.MessageBlacklistUiState
import com.nga.next.viewmodel.MessageBlacklistViewModel
import com.nga.next.viewmodel.MessageListUiState
import com.nga.next.viewmodel.MessageListViewModel
import com.nga.next.viewmodel.MessageThreadUiState
import com.nga.next.viewmodel.MessageThreadViewModel
import com.nga.webapi.api.MessageApi
import com.nga.webapi.api.SearchApi
import com.nga.webapi.model.MessageParticipant
import com.nga.webapi.model.MessageThread
import com.nga.webapi.model.MessageUserCard
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * /messages（9.5–9.8 / 2.6）：对齐 nga-kot `PrivateMessageActivity`——
 * 外层 **TabRow 两页：会话列表 / 黑名单**（ViewPager2 的 Compose 对应），选中页 rememberSaveable。
 *
 * - 会话阅读仍是本屏内部视图（点会话进入，BackHandler 逐级退回两页容器）；
 *   黑名单从「列表里的二级入口」提升为同级 tab，不再是列表内跳转；
 * - [initialMid] > 0 时绕过 tab 直达阅读页（9.4 从私信类提醒跳转），此时阅读页的
 *   返回（系统返回键 / 顶栏箭头 / 退出或删除会话成功）直接回来源提醒页，不经过会话列表；
 * - 列表（9.5）：last_modify 倒序；「下一页空 = 到底」；新建入口（9.6，每日 1 对话配额）；
 * - 阅读：普通会话消息时间正序；系统会话（#SYSTEM# 通知类）时间降序（最新置顶）；回复框（9.6，系统会话禁用）；「⋯」菜单退出会话/删除会话（9.7，
 *   del_topic 普通账号报「权限不够」透传）；
 * - 黑名单（9.8 / 2.6）：全量列表 + UID/用户名加入（用户名经 9.4 反查）+ 移出。
 *
 * VM 工厂在本屏自建（AppContainer 无新字段），HomeScreen 挂载时与 UserScreen 模式一致。
 */
@Composable
fun MessagesScreen(
    container: AppContainer,
    onBack: () -> Unit,
    /** 9.4：从「私信类提醒」直达某条会话；0 表示只进两页容器。 */
    initialMid: Long = 0L,
) {
    // 从提醒直达会话：本屏只承载会话详情，返回直接交给宿主回到提醒页。
    val directThread = initialMid > 0L
    // 阅读页是覆盖在 tab 容器之上的内部视图；其余情况停留在两页容器
    var viewCode by rememberSaveable { mutableStateOf(if (directThread) VIEW_THREAD else VIEW_PAGER) }
    var currentMid by rememberSaveable { mutableStateOf(initialMid) }
    val leaveThread: () -> Unit = if (directThread) {
        onBack
    } else {
        { viewCode = VIEW_PAGER }
    }
    BackHandler(enabled = viewCode == VIEW_THREAD) { leaveThread() }

    when (viewCode) {
        VIEW_THREAD -> MessageThreadContent(
            container = container,
            mid = currentMid,
            selfUid = container.accountRepository.cachedUid,
            onBackToList = leaveThread,
        )

        else -> MessagesTabsContent(
            container = container,
            onBack = onBack,
            onOpenThread = {
                currentMid = it
                viewCode = VIEW_THREAD
            },
        )
    }
}

private const val VIEW_PAGER = "pager"
private const val VIEW_THREAD = "thread"

// ---------- 两页容器：会话列表 / 黑名单（对齐基准 TabLayout + ViewPager2） ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MessagesTabsContent(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenThread: (Long) -> Unit,
) {
    // 两个页面各自的 VM 提升到容器层：切 tab / 翻页不重建，状态各自保留
    val listVm: MessageListViewModel = viewModel(key = "messages") {
        MessageListViewModel(DefaultMessageRepository(MessageApi(container.ngaClient)))
    }
    val blacklistVm: MessageBlacklistViewModel = viewModel(key = "message-blacklist") {
        MessageBlacklistViewModel(
            repo = DefaultMessageRepository(MessageApi(container.ngaClient)),
            resolveUidByUsername = { name ->
                DefaultSearchRepository(SearchApi(container.ngaClient))
                    .resolveUidByUsername(name)
            },
        )
    }
    val listMessage by listVm.message.collectAsStateWithLifecycle()
    val listState by listVm.uiState.collectAsStateWithLifecycle()
    val blacklistMessage by blacklistVm.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(listMessage, blacklistMessage) {
        listMessage?.let {
            snackbar.showSnackbar(it)
            listVm.consumeMessage()
        }
        blacklistMessage?.let {
            snackbar.showSnackbar(it)
            blacklistVm.consumeMessage()
        }
    }

    val tabTitles = listOf("会话", "黑名单")
    // 选中页 rememberSaveable：页面重建 / 旋转后不丢当前 tab（与基准 ViewPager2 状态一致）
    val selectedTab = rememberSaveable { mutableIntStateOf(0) }
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { tabTitles.size })

    // TabRow 点击 ↔ 滑动翻页双向同步（沿用 UserScreen 既有写法）
    LaunchedEffect(pagerState.currentPage) { selectedTab.intValue = pagerState.currentPage }
    LaunchedEffect(selectedTab.intValue) {
        if (pagerState.currentPage != selectedTab.intValue) pagerState.scrollToPage(selectedTab.intValue)
    }

    var createOpen by remember { mutableStateOf(false) }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("私信") },
                navigationIcon = { NgaBackButton(onClick = onBack) },
                actions = {
                    // 对齐基准 private_message_list.xml：新建会话入口挂在活动级工具栏
                    TextButton(onClick = { createOpen = true }) { Text("新建") }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            TabRow(selectedTabIndex = selectedTab.intValue) {
                tabTitles.forEachIndexed { index, title ->
                    Tab(
                        selected = selectedTab.intValue == index,
                        onClick = { selectedTab.intValue = index },
                        text = { Text(title, maxLines = 1) },
                    )
                }
            }
            HorizontalPager(state = pagerState, modifier = Modifier.weight(1f)) { page ->
                if (page == 0) MessageListBody(vm = listVm, onOpenThread = onOpenThread)
                else MessageBlacklistBody(vm = blacklistVm)
            }
        }
    }

    if (createOpen) {
        NewMessageDialog(onDismiss = { createOpen = false }, onSend = { sub, content, to ->
            createOpen = false
            listVm.create(sub, content, to)
        })
    }
}

// ---------- 会话列表（9.5 + 9.6 新建） ----------

@Composable
private fun MessageListBody(
    vm: MessageListViewModel,
    onOpenThread: (Long) -> Unit,
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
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

@Composable
private fun ThreadRow(thread: MessageThread, onClick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 10.dp),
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
}

@Composable
private fun NewMessageDialog(onDismiss: () -> Unit, onSend: (String, String, String) -> Unit) {
    var subject by remember { mutableStateOf("") }
    var to by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }
    val recipients = normalizeRecipients(to)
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
                if (recipients.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        recipients.forEach { recipient ->
                            RecipientChip(
                                label = recipient.displayToken(),
                                onRemove = {
                                    to = recipients.filterNot { it.recipientKey() == recipient.recipientKey() }
                                        .joinRecipients()
                                },
                            )
                        }
                    }
                }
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

/** 收件人 chip：展示 token + 移除入口（新建对话框已选用户用）。 */
@Composable
private fun RecipientChip(label: String, onRemove: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        TextButton(onClick = onRemove, contentPadding = PaddingValues(horizontal = 4.dp)) {
            Text("移除", color = MaterialTheme.colorScheme.error)
        }
    }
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
    val appContext = LocalContext.current
    // 私信正文按主题正文同一套 BBCode 管线渲染：外链交系统浏览器，其余跳转无宿主回调不响应。
    val bbContext = remember(appContext) {
        BbCodeContext(
            onOpenUrl = { url ->
                try {
                    appContext.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                } catch (_: Exception) {
                    // 没有可处理外链的 Activity 时静默忽略
                }
            },
        )
    }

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
                title = { Text(threadTitle(state, mid)) },
                navigationIcon = { NgaBackButton(onClick = onBackToList) },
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
                    ParticipantPanel(
                        participants = s.participants,
                        users = s.users,
                        selfUid = selfUid,
                        systemSession = s.isSystemSession,
                        onInvite = { vm.invite(it) },
                        onRemove = { vm.removeParticipant(it) },
                    )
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
                                bbContext = bbContext,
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

/** 私信消息卡片：头部发件人 + 时间，正文走 BBCode 渲染管线（支持加粗、引用、链接、表情、图片等）。 */
@Composable
private fun MessageRow(
    sender: String,
    content: String,
    time: Long,
    bbContext: BbCodeContext,
) {
    val markdownCompat = markdownCompatEnabled()
    val nodes = remember(content, markdownCompat) {
        if (content.isBlank()) emptyList()
        else parseBbCode(ReplyTemplate.normalize(content), markdownCompat).children
    }
    Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = sender,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = formatTime(time),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            when {
                content.isBlank() -> Text(
                    text = "（无正文）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                nodes.isEmpty() -> Text(
                    text = content,
                    style = MaterialTheme.typography.bodyMedium,
                )
                else -> SelectionContainer {
                    BbCodeContent(nodes = nodes, context = bbContext)
                }
            }
        }
    }
}

/**
 * 会话参与者面板（9.6 邀请/移除）：展示当前参与用户（自己标注「我」），非自己可移除；
 * 底部邀请输入框（UID/用户名，逗号或空格分隔）。系统会话禁用邀请（VM 兜底拦截）。
 */
@Composable
private fun ParticipantPanel(
    participants: List<MessageParticipant>,
    users: Map<String, MessageUserCard>,
    selfUid: Long?,
    systemSession: Boolean,
    onInvite: (String) -> Unit,
    onRemove: (Long) -> Unit,
) {
    var inviteText by remember { mutableStateOf("") }
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(vertical = 8.dp),
    ) {
        if (participants.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                participants.forEach { p ->
                    val isSelf = selfUid != null && p.uid == selfUid
                    val avatar = users[p.uid.toString()]?.avatar
                    // 每个参与者固定行高 + 垂直居中，避免「移除」按钮撑高导致用户名上下错位
                    Row(
                        modifier = Modifier.height(40.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (!avatar.isNullOrBlank()) {
                            UserAvatar(
                                avatar = avatar,
                                size = 28.dp,
                                placeholderText = p.username.take(1),
                            )
                        }
                        Text(
                            text = if (isSelf) "${p.username}（我）" else p.username.ifBlank { "UID ${p.uid}" },
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!isSelf) {
                            Text(
                                text = "移除",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier
                                    .clickable { onRemove(p.uid) }
                                    .padding(horizontal = 4.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }
        }
        if (systemSession) {
            Text(
                text = "系统会话不支持邀请",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = inviteText,
                    onValueChange = { inviteText = it },
                    placeholder = { Text("邀请参与者（UID 或用户名）") },
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(
                    enabled = inviteText.isNotBlank(),
                    onClick = {
                        onInvite(inviteText)
                        inviteText = ""
                    },
                ) { Text("邀请") }
            }
        }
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

// ---------- 黑名单（9.8 / 2.6，tab 第二页） ----------

@Composable
private fun MessageBlacklistBody(vm: MessageBlacklistViewModel) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    var input by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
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

private val TIME_FMT = DateTimeFormatter.ofPattern("MM-dd HH:mm")

private fun formatTime(epochSeconds: Long): String {
    if (epochSeconds <= 0) return ""
    return Instant.ofEpochSecond(epochSeconds).atZone(ZoneId.systemDefault()).format(TIME_FMT)
}
