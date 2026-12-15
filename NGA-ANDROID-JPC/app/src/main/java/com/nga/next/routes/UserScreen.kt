package com.nga.next.routes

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
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.data.DefaultUserRepository
import com.nga.next.ui.bbcode.BbCodeLite
import com.nga.next.ui.image.NgaImage
import com.nga.next.ui.user.BuffAvatar
import com.nga.next.ui.user.UserAvatar
import com.nga.next.ui.user.buffDetails
import com.nga.next.viewmodel.UserListTab
import com.nga.next.viewmodel.UserUiState
import com.nga.next.viewmodel.UserViewModel
import com.nga.webapi.api.UserApi
import com.nga.webapi.model.TopicSummary
import com.nga.webapi.model.UserDetail
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 用户中心（8.1–8.8 概要 + 8.9/8.17 主题与回复列表，页内 tab 切换）。
 *
 * 概要卡：头像（buff 换脸/隐藏由 [BuffAvatar] 处理）、用户名、账号状态、
 * UID/注册时间/发帖/威望/金钱（金银铜换算）/声望明细/勋章图标/IP 属地/曾用名/总赞/签名。
 * 签名 BBCode 用 [com.nga.next.ui.bbcode.BbCodeLite] 渲染（只读展示）。
 *
 * 依赖在 VM 工厂自建（AppContainer 未加字段，导航挂载由 HomeScreen 统一合并）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserScreen(
    container: AppContainer,
    uid: Long,
    onBack: () -> Unit,
    onOpenTopic: (Long) -> Unit = {},
    /** 8.10 用户收藏夹（只读）：从「更多」菜单进。 */
    onOpenFavorites: (Long) -> Unit = {},
) {
    val vm: UserViewModel = viewModel(key = "user-$uid") {
        UserViewModel(
            repo = DefaultUserRepository(
                UserApi(container.ngaClient),
                container.accountApi,
                com.nga.webapi.api.FollowApi(container.ngaClient),
            ),
            selfUidProvider = { container.accountRepository.cachedUid },
        )
    }
    val state by vm.uiState.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var showMoreMenu by remember { mutableStateOf(false) }

    LaunchedEffect(uid) { vm.load(uid) }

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
                title = {
                    val name = (state as? UserUiState.Ready)?.user?.username
                    Text(name ?: "用户中心", maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                navigationIcon = { TextButton(onClick = onBack) { Text("返回") } },
                actions = {
                    TextButton(onClick = { vm.load(uid, force = true) }) { Text("刷新") }
                    // 8.16 屏蔽入口：顶栏「更多」下拉（写操作，登录态 + 非 self 由 VM 校验）
                    TextButton(onClick = { showMoreMenu = true }) { Text("更多") }
                    DropdownMenu(expanded = showMoreMenu, onDismissRequest = { showMoreMenu = false }) {
                        // 8.10 用户收藏夹（只读，无写操作）
                        DropdownMenuItem(
                            text = { Text("TA 的收藏夹") },
                            onClick = {
                                showMoreMenu = false
                                onOpenFavorites(uid)
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("屏蔽该用户") },
                            onClick = {
                                showMoreMenu = false
                                vm.toggleBlock(uid, block = true)
                            },
                        )
                    }
                },
            )
        },
    ) { padding ->
        when (val s = state) {
            UserUiState.Loading -> Column(
                modifier = Modifier.padding(padding).fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) { CircularProgressIndicator() }

            is UserUiState.Error -> Column(
                modifier = Modifier.padding(padding).fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(s.message, color = if (s.needLogin) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error)
                TextButton(onClick = onBack) { Text("返回") }
            }

            is UserUiState.Ready -> LazyColumn(
                state = listState,
                modifier = Modifier.padding(padding).fillMaxSize(),
            ) {
                item { ProfileCard(s, selfUid = container.accountRepository.cachedUid, onToggleFollow = {
                    vm.toggleFollow(s.user.uid, !s.user.isFollowed)
                }) }
                item { ListTabs(s, onSwitch = { vm.switchTab(it) }) }
                if (s.list.loading) {
                    item {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) { CircularProgressIndicator() }
                    }
                }
                s.list.error?.let { err ->
                    item { Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(16.dp),
                    ) }
                }
                items(s.list.items, key = { "${it.tid}-${it.hitPid ?: 0}" }) { topic ->
                    UserTopicRow(topic, onClick = { onOpenTopic(topic.tid) })
                    HorizontalDivider()
                }
                // 8.11 最近主题整份返回，没有翻页
                if (s.list.tab != UserListTab.RECENT) {
                    item {
                        PagerRow(
                            page = s.list.page,
                            hasPrev = s.list.hasPrev,
                            hasNext = s.list.hasNext,
                            onPrev = { vm.gotoPage(s.list.page - 1); scope.launch { listState.scrollToItem(0) } },
                            onNext = { vm.gotoPage(s.list.page + 1); scope.launch { listState.scrollToItem(0) } },
                        )
                    }
                }
            }
        }
    }
}

// ==================== 概要卡（8.1–8.8） ====================

@Composable
private fun ProfileCard(s: UserUiState.Ready, selfUid: Long?, onToggleFollow: () -> Unit) {
    val u = s.user
    Card(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val portrait = BuffAvatar.resolvePortrait(
                    rawAvatar = u.avatar,
                    attachBase = "img.nga.cn/attachments",
                    buffs = BuffAvatar.normalize(u.buffs),
                )
                UserAvatar(
                    avatar = u.avatar,
                    size = 56.dp,
                    placeholderText = u.username.take(1),
                    hidden = portrait.hidden,
                )
                Column {
                    Text(
                        text = u.username.ifBlank { "UID ${u.uid}" },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = buildString {
                            append("UID ${u.uid}")
                            u.group.takeIf { it.isNotBlank() }?.let { append(" · $it") }
                            u.ipLoc.takeIf { it.isNotBlank() }?.let { append(" · $it") }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // 8.12 关注/已关注（判态 = ucp get 的 follow 字段，§9.41 ⑤；查看自己时缺失不显示）
                if (selfUid != null && selfUid != u.uid) {
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onToggleFollow) {
                        Text(
                            if (u.isFollowed) "已关注" else "关注",
                            color = if (u.isFollowed) MaterialTheme.colorScheme.onSurfaceVariant
                            else MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            // 基本信息（8.2）：金钱按官方 calc_money 换算；威望 rvrc/10
            InfoLine(
                label = "注册",
                value = formatDate(u.regdate),
            )
            InfoLine(label = "发帖", value = "${u.posts}")
            InfoLine(
                label = "威望",
                value = "%.1f".format(u.rvrc / 10f) + " · 声望 " + u.reputations.sumOf { it.value },
            )
            u.reputations.forEach { rep ->
                InfoLine(
                    label = "声望·${rep.name}",
                    value = "${rep.value}" + (rep.description?.let { " ($it)" } ?: ""),
                )
            }
            InfoLine(
                label = "金钱",
                value = "${u.moneyGold} 金币 ${u.moneySilver} 银币 ${u.moneyCopper} 铜币",
            )
            u.totalAgree?.let { InfoLine(label = "总赞", value = "$it") }
            u.totalGifts?.let { InfoLine(label = "年度礼物", value = "$it") }
            u.followNum.takeIf { it > 0 }?.let { InfoLine(label = "关注", value = "$it") }
            u.followByNum.takeIf { it > 0 }?.let { InfoLine(label = "粉丝", value = "$it") }
            u.personalForumName?.let { InfoLine(label = "个人版面", value = "$it（fid=${u.personalForumFid}）") }

            // 曾用名（8.5）：usernameChanged != 0 才加载
            if (s.oldNames.isNotEmpty()) {
                InfoLine(
                    label = "曾用名（${s.oldNames.size}）",
                    value = s.oldNames.joinToString("、") { n ->
                        n.username + "（至 " + formatTime(n.time) + "）"
                    },
                )
            }

            // 勋章图标（8.4）：medal id → img4 徽章图（名称需 item info，v1 只出图标）
            if (u.medalIds.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    u.medalIds.take(6).forEach { id ->
                        NgaImage(
                            url = "https://img4.nga.cn/ngabbs/medal/$id.gif",
                            contentDescription = "徽章 $id",
                            // 不给尺寸时 NgaImage 内部 fillMaxWidth 会把徽章撑成整行
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }

            // 签名（8.8）：BBCode 只读渲染
            if (u.sign.isNotBlank()) {
                HorizontalDivider()
                Text(
                    text = BbCodeLite.render(u.sign),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // BUFF 明细卡（8.7）：两形态已由 normalize 归一，未知 bid 降级「未知效果」
            val buffCards = buffDetails(BuffAvatar.normalize(u.buffs))
            if (buffCards.isNotEmpty()) {
                HorizontalDivider()
                Text(
                    text = "道具效果（${buffCards.size}）",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                buffCards.forEach { card ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = card.title,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Text(
                            text = card.effect,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = card.endText?.let { "至 $it" } ?: "永久",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    if (value.isBlank()) return
    Row {
        Text(
            text = "$label  ",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(text = value, style = MaterialTheme.typography.bodySmall)
    }
}

// ==================== 主题/回复列表（8.9/8.17） ====================

@Composable
private fun ListTabs(s: UserUiState.Ready, onSwitch: (UserListTab) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(horizontal = 16.dp)) {
        FilterChip(
            selected = s.list.tab == UserListTab.TOPICS,
            onClick = { onSwitch(UserListTab.TOPICS) },
            label = { Text("主题") },
        )
        FilterChip(
            selected = s.list.tab == UserListTab.REPLIES,
            onClick = { onSwitch(UserListTab.REPLIES) },
            label = { Text("回复") },
        )
        FilterChip(
            selected = s.list.tab == UserListTab.RECENT,
            onClick = { onSwitch(UserListTab.RECENT) },
            label = { Text("最近") },
        )
    }
}

@Composable
private fun UserTopicRow(topic: TopicSummary, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = topic.subject.ifBlank { "(无标题)" },
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // 8.11 最近主题端点只有 postdate（没有 lastpost），回落到发帖时间
            val author = topic.displayAuthor
            if (author.isNotBlank()) {
                Text(
                    text = author,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = "回复 ${topic.replies}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = formatTime(if (topic.lastpost > 0) topic.lastpost else topic.postdate),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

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

// ==================== 格式化 ====================

private val TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
private val DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd")

private fun formatTime(epochSeconds: Long): String {
    if (epochSeconds <= 0) return ""
    return Instant.ofEpochSecond(epochSeconds).atZone(ZoneId.systemDefault()).format(TIME_FMT)
}

private fun formatDate(epochSeconds: Long): String {
    if (epochSeconds <= 0) return ""
    return Instant.ofEpochSecond(epochSeconds).atZone(ZoneId.systemDefault()).format(DATE_FMT)
}
