package com.nga.next.routes

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.data.AppIpLocations
import com.nga.next.ui.common.ShareLinks
import com.nga.next.ui.components.NgaCommonMenuButton
import com.nga.next.ui.components.NgaIcons
import com.nga.next.ui.user.AvatarEditSection
import com.nga.next.ui.user.IpLocationPanel
import com.nga.next.ui.user.ProfileHeaderCard
import com.nga.next.ui.user.SignaturePanel
import com.nga.next.ui.user.UserRemarkSection
import com.nga.next.ui.user.formatVersion
import com.nga.next.viewmodel.UserUiState
import com.nga.next.viewmodel.UserViewModel

/**
 * 用户中心（B5.1 三分页骨架，对齐 nga-kot `UserCenterActivity`）：
 *
 * 顶栏标题 = 用户名，左上返回；actions = 刷新 + 通用菜单（收藏夹入口接回调；
 * 「复制用户主页链接 / 复制 BBCode」两条分享项由本页 `trailing` 追加）。
 * 主体三页：**基础信息**（概要卡 + TA 的主题/回复/最近主题三个**入口**）、
 * **签名**（BBCode 展示；仅本人可进编辑页写回）、**IP 轨迹**（属地快照时间线）；
 * 页面底部居中显示「数据版本：<取回时间>」。
 *
 * 2026-12-15 用户口径：「不要在用户中心查用户发布的主题/回复，用专门路由查询」——
 * 8.9 / 8.17 / 8.11 的列表已搬到独立列表页 [UserPostListScreen]，本页只留入口
 * （[onOpenUserTopics] / [onOpenUserReplies] / [onOpenUserRecent]），不再内嵌列表、
 * 也不再为列表占用 `ucp` 限流窗口。
 *
 * 概要失败给整页错误态 + 重试；曾用名 / 签名 / IP 轨迹各自独立加载，失败不阻塞主体。
 * 用户数据层复用容器装配的共享 `AppContainer.userRepository`（同一缓存语义与账号隔离口径），
 * 导航挂载由 HomeScreen 统一合并。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserScreen(
    container: AppContainer,
    uid: Long,
onBack: () -> Unit,
    /**
     * 保留参数：宿主既有调用仍在传（列表中已有独立页面 [UserPostListScreen]，
     * 本页基础信息里不再有可点的主题行，等宿主统一清理时可一并删除）。
     */
    onOpenTopic: (Long) -> Unit = {},
    /** 8.10 用户收藏夹（只读）：从通用菜单进。 */
    onOpenFavorites: (Long) -> Unit = {},
    /**
     * 2.4 编辑签名：开独立编辑页（`Screen.SignatureEdit`），只对本人可用。
     *
     * 第二个参数是本页已读到的 BBCode 原文（`null` = 本页还没读到），编辑页拿它当初始值，
     * 就省掉一次读请求；传 `null` 时编辑页自己读。
     */
    onEditSignature: (Long, String?) -> Unit = { _, _ -> },
    /** 8.9 TA 的主题：进独立列表页 [UserPostListScreen]（`initialTab = TOPICS`）。 */
    onOpenUserTopics: (Long) -> Unit = {},
    /** 8.17 TA 的回复：进独立列表页 [UserPostListScreen]（`initialTab = REPLIES`）。 */
    onOpenUserReplies: (Long) -> Unit = {},
    /** 8.11 TA 的最近主题：进独立列表页 [UserPostListScreen]（`initialTab = RECENT`）。 */
    onOpenUserRecent: (Long) -> Unit = {},
) {
    val vm: UserViewModel = viewModel(key = "user-$uid") {
        UserViewModel(
            // 复用容器装配的共享 UserRepository：资料 / 曾用名 / 签名 / IP 走同一套
            // `cache_entry`(scope=user) 缓存与账号隔离口径，不在页面里另建独立仓库。
            repo = container.userRepository,
            selfUidProvider = { container.accountRepository.cachedUid },
            accountApi = container.accountApi,
            ipLocation = AppIpLocations,
            // IP 面板读 `ip_trace` 的多条历史（同一 uid 多次查询各占一行）
            ipHistory = { uid -> AppIpLocations.records(uid) },
        )
    }
    val state by vm.uiState.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current

    // 签名编辑（2.4）：仅本人用户中心可进，点按钮走独立编辑页（宿主路由），不再用弹窗
    var signatureOverride by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(uid) {
        vm.load(uid)
        // 切到别人的资料时清掉上一份本地覆盖，避免串签名
        signatureOverride = null
    }

    // 7.7 / A23 IP 属地数据源装一次：持久表 `ip_trace` 是唯一事实源（3 小时内命中不发请求），
    // 与正文页共用同一个仓库实例；刚装机时重复调用不会覆盖。
    remember(container) {
        AppIpLocations.install(container.ipTraceRepository, container.ipTraceRepository)
    }

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            vm.consumeMessage()
        }
    }

    // ---- 复制（用户口径：右上角「更多」按所在页面给复制 bbcode / 官方链接，不吊系统分享）----
    // 链接与 BBCode 统一由 `ui/common/ShareLinks.kt` 拼（与主题页/版面页同一套：官方个人页
    // `nuke.php?func=ucp&uid=`）、复制走它的 `copy`（剪贴板 + Toast，不引新依赖）。
    // 用户名取概要里的 `username`，概要没回来时 ShareLinks 自己用「UID:x」兜底，不额外发请求。
    val username = (state as? UserUiState.Ready)?.user?.username.orEmpty()
    val profileUrl = ShareLinks.userLink(uid)
    val profileBbCode = ShareLinks.userBbCode(uid, username)

    // 三页选中态：rememberSaveable 保留（页面重建 / 旋转后不丢当前页）
    val tabTitles = listOf("基础信息", "签名", "IP轨迹")
    val selectedTab = rememberSaveable { mutableIntStateOf(0) }
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { tabTitles.size })

    // TabRow 点击 ↔ 滑动翻页双向同步
    LaunchedEffect(pagerState.currentPage) { selectedTab.intValue = pagerState.currentPage }
    LaunchedEffect(selectedTab.intValue) {
        if (pagerState.currentPage != selectedTab.intValue) pagerState.scrollToPage(selectedTab.intValue)
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    val name = (state as? UserUiState.Ready)?.user?.username
                    Text(
                        name?.takeIf { it.isNotBlank() } ?: "UID $uid",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = { TextButton(onClick = onBack) { Text("返回") } },
                actions = {
                    IconButton(onClick = { vm.load(uid, force = true) }) {
                        Icon(NgaIcons.Refresh, contentDescription = "刷新")
                    }
                    NgaCommonMenuButton(
                        onFavorites = { onOpenFavorites(uid) },
                        // 页面级分享项（2026-12-16 用户口径：只保留「复制 BBCode」「复制官方链接」，
                        // 不再吊起系统分享面板）
                        trailing = { dismiss ->
                            DropdownMenuItem(
                                text = { Text("复制官方链接") },
                                onClick = { dismiss(); ShareLinks.copy(context, profileUrl, "已复制官方链接") },
                            )
                            DropdownMenuItem(
                                text = { Text("复制 BBCode") },
                                onClick = { dismiss(); ShareLinks.copy(context, profileBbCode, "已复制 BBCode") },
                            )
                        },
                    )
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
                Text(
                    s.message,
                    color = if (s.needLogin) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.error,
                )
                TextButton(onClick = { vm.load(uid, force = true) }) { Text("重试") }
                TextButton(onClick = onBack) { Text("返回") }
            }

            is UserUiState.Ready -> Column(
                modifier = Modifier.padding(padding).fillMaxSize(),
            ) {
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
                    when (page) {
                        0 -> BaseInfoContent(
                            state = s,
                            selfUid = container.accountRepository.cachedUid,
                            container = container,
                            onToggleFollow = { vm.toggleFollow(s.user.uid, !s.user.isFollowed) },
                            onReload = { vm.load(uid, force = true) },
                            listState = listState,
                            onOpenTopics = { onOpenUserTopics(s.user.uid) },
                            onOpenReplies = { onOpenUserReplies(s.user.uid) },
                            onOpenRecent = { onOpenUserRecent(s.user.uid) },
                        )
                        1 -> SignaturePanel(
                            state = s,
                            selfUid = container.accountRepository.cachedUid,
                            signatureOverride = signatureOverride,
                            // 2.4 改版：编辑签名开独立页面（宿主路由），不再用弹窗。
                            // 把本页**已读到的 BBCode 原文**带过去，避免编辑页再发一次读请求
                            // （实测该读接口会概率性回 HTML 异常页，能省一次就省一次）
                            onEdit = { onEditSignature(uid, s.signature) },
                        )
                        else -> IpLocationPanel(s.ipRecords)
                    }
                }

                // 底部「数据版本」：取本次概要请求的本地取回时间（对齐 nga-kot tv_timestamp）
                Text(
                    text = "数据版本：${formatVersion(s.dataVersion)}",
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    // 签名编辑已改为独立页面（Screen.SignatureEdit）：本页只负责把入口抛给宿主
}

// ==================== 基础信息页（概要卡 + 主题/回复/最近主题入口） ====================

/**
 * 基础信息页：概要卡在上，下面只放「TA 的主题 / TA 的回复 / TA 的最近主题」三个**入口**。
 *
 * 列表本体（8.9 / 8.17 / 8.11）已搬到独立列表页 [UserPostListScreen]，
 * 这里点一下由宿主路由带对应 tab 打开；本页不再发列表请求，也不再有列表错误提示
 * （原「列表失败只写 list.error」的分支随内嵌列表一起删除，不留点了没反应的死按钮）。
 *
 * `UserScreen` 的 `onOpenTopic` 参数保留只为兼容既有宿主调用；基础信息页已无主题行可点。
 */
@Composable
private fun BaseInfoContent(
    state: UserUiState.Ready,
    selfUid: Long?,
    container: AppContainer,
    onToggleFollow: () -> Unit,
    onReload: () -> Unit,
    listState: LazyListState,
    onOpenTopics: () -> Unit,
    onOpenReplies: () -> Unit,
    onOpenRecent: () -> Unit,
) {
    val isSelf = selfUid != null && selfUid == state.user.uid
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
        item { ProfileHeaderCard(state, selfUid, onToggleFollow) }
        // 2.10 编辑头像：仅本人用户中心可见（入口按钮 + 弹窗；保存/清空后强刷概要）
        if (isSelf) {
            item {
                AvatarEditSection(
                    container = container,
                    uid = state.user.uid,
                    onChanged = onReload,
                )
            }
        }
        // 2.12 用户备注（版主/超管专属）：查看他人且已登录时展示，无权限时组件内降级提示
        if (selfUid != null && !isSelf) {
            item { UserRemarkSection(container = container, uid = state.user.uid) }
        }
        item {
            PostEntrySection(
                onOpenTopics = onOpenTopics,
                onOpenReplies = onOpenReplies,
                onOpenRecent = onOpenRecent,
            )
        }
    }
}

/**
 * 三个列表入口区（8.9 / 8.17 / 8.11）。
 *
 * 与收藏夹入口（通用菜单里的「收藏夹」）分开摆：这三个是「用户中心往下钻」的主路径，
 * 放在概要卡正下方比藏进溢出菜单更容易发现。
 */
@Composable
private fun PostEntrySection(
    onOpenTopics: () -> Unit,
    onOpenReplies: () -> Unit,
    onOpenRecent: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(
            text = "TA 的内容",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        PostEntryRow(title = "TA 的主题", subtitle = "TA 发布过的主题，可翻页", onClick = onOpenTopics)
        HorizontalDivider()
        PostEntryRow(title = "TA 的回复", subtitle = "TA 回复过的主题，可翻页", onClick = onOpenReplies)
        HorizontalDivider()
        PostEntryRow(title = "TA 的最近主题", subtitle = "最近发过的主题，整份展示", onClick = onOpenRecent)
    }
}

/** 一行入口：标题 + 说明，整行可点（样式对齐 `ui/user/UserTopicList.kt` 的行内边距）。 */
@Composable
private fun PostEntryRow(title: String, subtitle: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
