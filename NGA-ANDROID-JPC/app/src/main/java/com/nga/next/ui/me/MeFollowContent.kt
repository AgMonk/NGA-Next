package com.nga.next.ui.me

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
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
 * 「我的 → 关注列表」嵌入块（对齐 nga-kot `FollowUserFragment`）。
 *
 * 复用 [FollowViewModel] 的列表档；行内可取关，点头像 / 用户名进用户页。
 * 与独立整页 [com.nga.next.routes.FollowScreen] 同一份仓库与状态机，只是这里作为 tab 内嵌。
 */
@Composable
fun MeFollowUserContent(
    vm: FollowViewModel,
    onOpenUser: (Long) -> Unit,
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    when (val s = state) {
        FollowUiState.Loading -> CenterLoading()

        is FollowUiState.Error -> ErrorText(s.message, s.needLogin)

        is FollowUiState.FollowList -> LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            if (s.items.isEmpty()) {
                item { EmptyHint("还没有关注任何人") }
            }
            items(s.items, key = { it.uid }) { user ->
                FollowUserRow(
                    user = user,
                    page = s.page,
                    onUnfollow = vm::unfollow,
                    onClick = { onOpenUser(user.uid) },
                )
                HorizontalDivider()
            }
            if (s.items.isNotEmpty()) {
                item {
                    PagerRow(
                        page = s.page,
                        hasPrev = s.hasPrev,
                        hasNext = s.hasMore,
                        onPrev = {
                            vm.gotoPage(FollowTab.LIST, s.page - 1)
                            scope.launch { listState.scrollToItem(0) }
                        },
                        onNext = {
                            vm.gotoPage(FollowTab.LIST, s.page + 1)
                            scope.launch { listState.scrollToItem(0) }
                        },
                    )
                }
            }
        }

        is FollowUiState.FollowDynamics -> Unit
    }
}

/**
 * 「我的 → 关注动态」嵌入块（对齐 nga-kot `FollowDynamicsFragment`）。
 * 复用 [FollowViewModel] 的动态档；点行进主题页。
 */
@Composable
fun MeFollowDynamicsContent(
    vm: FollowViewModel,
    onOpenTopic: (Long) -> Unit,
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    when (val s = state) {
        FollowUiState.Loading -> CenterLoading()

        is FollowUiState.Error -> ErrorText(s.message, s.needLogin)

        is FollowUiState.FollowDynamics -> LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            if (s.items.isEmpty()) {
                item { EmptyHint("暂无关注动态") }
            }
            items(s.items, key = { it.dynamicId }) { dynamic ->
                FollowDynamicRow(dynamic = dynamic, onClick = { onOpenTopic(dynamic.tid) })
                HorizontalDivider()
            }
            if (s.items.isNotEmpty()) {
                item {
                    PagerRow(
                        page = s.page,
                        hasPrev = s.hasPrev,
                        hasNext = s.hasNext,
                        onPrev = {
                            vm.gotoPage(FollowTab.DYNAMICS, s.page - 1)
                            scope.launch { listState.scrollToItem(0) }
                        },
                        onNext = {
                            vm.gotoPage(FollowTab.DYNAMICS, s.page + 1)
                            scope.launch { listState.scrollToItem(0) }
                        },
                    )
                }
            }
        }

        is FollowUiState.FollowList -> Unit
    }
}

@Composable
private fun CenterLoading() {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) { CircularProgressIndicator() }
}

@Composable
private fun ErrorText(message: String, needLogin: Boolean) {
    Text(
        text = if (needLogin) "$message（请先登录）" else message,
        style = MaterialTheme.typography.bodyMedium,
        color = if (needLogin) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
        modifier = Modifier.fillMaxWidth().padding(24.dp),
    )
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
private fun FollowUserRow(
    user: FollowUser,
    page: Int,
    onUnfollow: (Long, Int) -> Unit,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 16.dp),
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
            .padding(vertical = 10.dp, horizontal = 16.dp),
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
