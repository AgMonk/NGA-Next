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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import com.nga.next.data.DefaultNoticeRepository
import com.nga.next.mmkv.MmkvNoticeWatermark
import com.nga.next.viewmodel.NoticeTab
import com.nga.next.viewmodel.NoticeUiState
import com.nga.next.viewmodel.NoticeViewModel
import com.nga.webapi.api.NoticeApi
import com.nga.webapi.model.NoticeBox
import com.nga.webapi.model.NoticeItem
import com.nga.webapi.model.isPrivateMessageEvent
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * /notices（9.1–9.4）：提醒消息三 tab（回复 / 私信 / 系统）。
 *
 * - 行点击跳转：私信事件（type 10/11/12）走 [onOpenMessage]（mid=field 6），
 *   其余有 tid 的走 [onOpenTopic]（楼层定位 5.7 未做，v1 只到主题页）；
 * - 行内「更多」菜单：9.4 关闭/开启该主题回复提醒（无读状态接口，两项由用户选）；
 * - 右上「清空」菜单：9.2 两段式——只清本地（水位推进）/ 清空远程（追加 `__act=del`，不可逆）；
 * - 依赖在 VM 工厂自建（AppContainer 未加字段，导航挂载由 HomeScreen 统一合并）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoticeScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenTopic: (Long) -> Unit = {},
    onOpenMessage: (Long) -> Unit = {},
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
    var tab by rememberSaveable { mutableStateOf(NoticeTab.REPLY) }
    var clearMenuOpen by remember { mutableStateOf(false) }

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
                navigationIcon = { TextButton(onClick = onBack) { Text("返回") } },
                actions = {
                    IconButton(onClick = { clearMenuOpen = true }) { Text("清空") }
                    DropdownMenu(expanded = clearMenuOpen, onDismissRequest = { clearMenuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("只清本地（保留服务端）") },
                            onClick = { clearMenuOpen = false; vm.clearAll(remote = false) },
                        )
                        DropdownMenuItem(
                            text = { Text("清空远程（不可逆）") },
                            onClick = { clearMenuOpen = false; vm.clearAll(remote = true) },
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize().padding(horizontal = 16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NoticeTab.entries.forEach { t ->
                    FilterChip(selected = tab == t, onClick = { tab = t }, label = { Text(tabLabel(t)) })
                }
                Text(
                    text = "刷新",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clickable(enabled = state !is NoticeUiState.Loading) { vm.reload() }
                        .padding(vertical = 10.dp),
                )
            }

            when (val s = state) {
                NoticeUiState.Loading -> Column(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) { CircularProgressIndicator() }

                is NoticeUiState.Error -> Text(
                    text = if (s.needLogin) "${s.message}（请先登录）" else s.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (s.needLogin) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                )

                is NoticeUiState.Loaded -> {
                    val items = when (tab) {
                        NoticeTab.REPLY -> s.box.reply
                        NoticeTab.MESSAGE -> s.box.message
                        NoticeTab.SYSTEM -> s.box.system
                    }
                    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                        if (items.isEmpty()) {
                            item { EmptyHint(emptyText(s.box, tab)) }
                        }
                        items(items, key = { "${it.type}-${it.time}-${it.tid}-${it.pid}" }) { item ->
                            NoticeRow(
                                item = item,
                                onOpenTopic = onOpenTopic,
                                onOpenMessage = onOpenMessage,
                                onToggleNotice = vm::togglePostNotice,
                            )
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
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

/**
 * 行：「触发者 + 动作文案」+ 标题 + 时间；点击按类型跳转。
 * 「更多」菜单提供 9.4 的提醒开关（菜单两项由用户选——无读状态接口）。
 */
@Composable
private fun NoticeRow(
    item: NoticeItem,
    onOpenTopic: (Long) -> Unit,
    onOpenMessage: (Long) -> Unit,
    onToggleNotice: (NoticeItem, Boolean) -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val pm = item.isPrivateMessageEvent()
    val clickable = when {
        pm -> item.tid > 0
        else -> item.tid > 0 && item.type != 9 && item.type != 16
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = clickable) {
                if (pm) onOpenMessage(item.tid) else onOpenTopic(item.tid)
            }
            .padding(vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = actionLine(item),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = formatTime(item.time),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // 9.4 开关入口只对「有关联主题」的条目给出（type 9 IP 变化、type 16 fid 级监视没有）
            if (item.tid > 0 && item.type != 9 && item.type != 16) {
                IconButton(onClick = { menuOpen = true }) { Text("⋯") }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("关闭该主题的回复提醒") },
                        onClick = { menuOpen = false; onToggleNotice(item, true) },
                    )
                    DropdownMenuItem(
                        text = { Text("开启该主题的回复提醒") },
                        onClick = { menuOpen = false; onToggleNotice(item, false) },
                    )
                }
            }
        }
        if (item.subject.isNotBlank()) {
            Text(
                text = item.subject,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (item.reason.isNotBlank()) {
            Text(
                text = "理由：${item.reason}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (clickable) {
            Text(
                text = if (pm) "查看私信" else "查看主题",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/** 「触发者 + 动作」行文案；类型语义对齐官方模板（type 17 按 §9.21.2 呈现为累积 10 赞）。 */
private fun actionLine(item: NoticeItem): String {
    val actor = when {
        item.actorName.isBlank() -> "有人"
        item.actorName == "#SYSTEM#" -> "系统消息"
        else -> item.actorName
    }
    val action = when (item.type) {
        1 -> "回复了你的主题"
        2 -> "回复了你的回复"
        3 -> "评论了你的主题"
        4 -> "评论了你的回复"
        5, 6 -> "触发了关键词监视"
        7, 8 -> "提到了你"
        9 -> "你的帐号记录到新的 IP"
        10 -> "发起了新的私信"
        11 -> "回复了私信"
        12 -> "邀请了新用户加入私信"
        13 -> "举报了你的主题"
        14 -> "举报了你的回复"
        15 -> "送了你道具 / 评价了你"
        16 -> "触发了版面关键词监视"
        17 -> "的主题累积又获得了 10 个赞"
        else -> "发来一条提醒"
    }
    return if (item.type == 17) "$actor 的主题累积又获得了 10 个赞" else "$actor $action"
}

private fun tabLabel(tab: NoticeTab): String = when (tab) {
    NoticeTab.REPLY -> "回复"
    NoticeTab.MESSAGE -> "私信"
    NoticeTab.SYSTEM -> "系统"
}

/** 空态区分「确实没有」与「被本地水位清空」（§9.24.1）。 */
private fun emptyText(box: NoticeBox, tab: NoticeTab): String {
    val raw = when (tab) {
        NoticeTab.REPLY -> box.reply
        NoticeTab.MESSAGE -> box.message
        NoticeTab.SYSTEM -> box.system
    }
    return if (raw.isEmpty()) "暂无提醒" else "已被本地清空（水位之后的提醒会显示在这里）"
}

private val TIME_FMT = DateTimeFormatter.ofPattern("MM-dd HH:mm")

private fun formatTime(epochSeconds: Long): String {
    if (epochSeconds <= 0) return ""
    return Instant.ofEpochSecond(epochSeconds).atZone(ZoneId.systemDefault()).format(TIME_FMT)
}
