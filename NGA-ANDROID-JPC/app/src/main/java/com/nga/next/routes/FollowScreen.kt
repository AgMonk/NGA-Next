package com.nga.next.routes

import com.nga.next.ui.common.NgaBackButton

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.data.DefaultFollowRepository
import com.nga.next.ui.bbcode.BbCodeLite
import com.nga.next.ui.user.UserAvatar
import com.nga.next.viewmodel.FollowTab
import com.nga.next.viewmodel.FollowUiState
import com.nga.next.viewmodel.FollowViewModel
import com.nga.webapi.model.FollowDynamic
import com.nga.webapi.model.FollowUser
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * /follows（10.8）：关注列表（可取关）+ 关注动态，页内两 tab 显式翻页，**不做自动续页**。
 *
 * 关注列表行：头像（178 老域已由 FollowApi 换 img.nga.cn）+ 用户名 + 取关按钮；
 * 动态行：summary 兜底文案（服务端拼好含 [uid]/[tid]），点行进主题。
 * 依赖在 VM 工厂自建（AppContainer 未加字段，导航挂载由 HomeScreen 统一合并）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FollowScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenTopic: (Long) -> Unit = {},
    onOpenUser: (Long) -> Unit = {},
) {
    val vm: FollowViewModel = viewModel(key = "follows") {
        FollowViewModel(DefaultFollowRepository(com.nga.webapi.api.FollowApi(container.ngaClient)))
    }
    val state by vm.uiState.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var tab by androidx.compose.runtime.saveable.rememberSaveable {
        androidx.compose.runtime.mutableStateOf(FollowTab.LIST)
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
                title = { Text("关注") },
                navigationIcon = { NgaBackButton(onClick = onBack) },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize().padding(horizontal = 16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = tab == FollowTab.LIST, onClick = {
                    tab = FollowTab.LIST
                    vm.switchTab(FollowTab.LIST)
                }, label = { Text("关注列表") })
                FilterChip(selected = tab == FollowTab.DYNAMICS, onClick = {
                    tab = FollowTab.DYNAMICS
                    vm.switchTab(FollowTab.DYNAMICS)
                }, label = { Text("关注动态") })
            }

            when (val s = state) {
                FollowUiState.Loading -> Column(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) { CircularProgressIndicator() }

                is FollowUiState.Error -> Text(
                    text = if (s.needLogin) "${s.message}（请先登录）" else s.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (s.needLogin) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                )

                is FollowUiState.FollowList -> LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    if (s.items.isEmpty()) {
                        // 服务端空列表就是 `data[0] = {}`（§9.41 ②），不是错误——给空态而不是留白
                        item { EmptyHint("还没有关注任何人") }
                    }
                    items(s.items, key = { it.uid }) { user ->
                        FollowUserRow(user = user, page = s.page, onUnfollow = vm::unfollow, onClick = {
                            onOpenUser(user.uid)
                        })
                        HorizontalDivider()
                    }
                    if (s.items.isNotEmpty()) item {
                        PagerRow(
                            page = s.page,
                            hasPrev = s.hasPrev,
                            hasNext = s.hasMore,
                            onPrev = { vm.gotoPage(FollowTab.LIST, s.page - 1); scope.launch { listState.scrollToItem(0) } },
                            onNext = { vm.gotoPage(FollowTab.LIST, s.page + 1); scope.launch { listState.scrollToItem(0) } },
                        )
                    }
                }

                is FollowUiState.FollowDynamics -> LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    if (s.items.isEmpty()) {
                        item { EmptyHint("暂无关注动态") }
                    }
                    items(s.items, key = { it.dynamicId }) { dynamic ->
                        FollowDynamicRow(dynamic = dynamic, onClick = { onOpenTopic(dynamic.tid) })
                        HorizontalDivider()
                    }
                    if (s.items.isNotEmpty()) item {
                        PagerRow(
                            page = s.page,
                            hasPrev = s.hasPrev,
                            hasNext = s.hasNext,
                            onPrev = { vm.gotoPage(FollowTab.DYNAMICS, s.page - 1); scope.launch { listState.scrollToItem(0) } },
                            onNext = { vm.gotoPage(FollowTab.DYNAMICS, s.page + 1); scope.launch { listState.scrollToItem(0) } },
                        )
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

@Composable
private fun FollowUserRow(user: FollowUser, page: Int, onUnfollow: (Long, Int) -> Unit, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        UserAvatar(avatar = user.avatar, size = 44.dp, placeholderText = user.username.take(1))
        Text(
            text = user.username.ifBlank { "UID ${user.uid}" },
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = { onUnfollow(user.uid, page) }) {
            Text("取关", color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun FollowDynamicRow(dynamic: FollowDynamic, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = dynamic.tid > 0, onClick = onClick)
            .padding(vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // summary 是服务端拼好的 BBCode 文案；查表命中时用更干净的用户名/主题名组合。
        // 先解多层 HTML 实体（&amp; / &#10; / &nbsp;，乃至 &amp;amp;#10;），再剥残留
        // 标签——顺序不能反：被实体转义的标签要先解出实体才剥得掉。
        val text = when {
            dynamic.username != null && dynamic.subject != null ->
                cleanFollowText("${dynamic.username}：${dynamic.subject}")
            else -> cleanFollowText(dynamic.summary)
        }
        Text(text = text, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = formatTime(dynamic.time),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (dynamic.tid > 0) {
                Spacer(Modifier.weight(1f))
                Text(
                    text = "查看主题",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

/**
 * 关注动态纯文本清理：复用 [BbCodeLite.unescapeHtml] 解 HTML 实体（不解 BBCode 标签），
 * 再把残留的 [uid]/[tid]/[b] 标签剥掉，最终只留纯文本。
 */
private fun cleanFollowText(raw: String): String =
    BbCodeLite.unescapeHtml(raw)
        .replace(Regex("\\[/?uid=[^\\]]+]"), "")
        .replace(Regex("\\[/?tid=[^\\]]+]"), "")
        .replace(Regex("\\[/?b]"), "")

@Composable
private fun PagerRow(page: Int, hasPrev: Boolean, hasNext: Boolean, onPrev: () -> Unit, onNext: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedButton(onClick = onPrev, enabled = hasPrev) { Text("上一页") }
        Text("第 $page 页", modifier = Modifier.padding(horizontal = 12.dp))
        OutlinedButton(onClick = onNext, enabled = hasNext) { Text("下一页") }
    }
}

private val TIME_FMT = DateTimeFormatter.ofPattern("MM-dd HH:mm")

private fun formatTime(epochSeconds: Long): String {
    if (epochSeconds <= 0) return ""
    return Instant.ofEpochSecond(epochSeconds).atZone(ZoneId.systemDefault()).format(TIME_FMT)
}
