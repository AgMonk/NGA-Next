package com.nga.next.routes

import com.nga.next.ui.common.NgaBackButton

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
import androidx.compose.runtime.rememberCoroutineScope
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
import kotlinx.coroutines.launch
import com.nga.next.app.AppContainer
import com.nga.next.data.AppIpLocations
import com.nga.next.data.DefaultSearchRepository
import com.nga.next.database.ReplyHistoryObservationKind
import com.nga.next.ui.bbcode.BbCodeContext
import com.nga.next.ui.bbcode.NgaRoute
import com.nga.next.ui.bbcode.NgaUrlRoutes
import com.nga.next.ui.common.ShareLinks
import com.nga.webapi.api.SearchApi
import com.nga.next.ui.components.NgaCommonMenuButton
import com.nga.next.ui.floor.floorLocationFailureText
import com.nga.next.ui.components.NgaIcons
import com.nga.next.ui.user.AvatarEditSection
import com.nga.next.ui.user.IpLocationPanel
import com.nga.next.ui.user.ProfileHeaderCard
import com.nga.next.ui.user.SignaturePanel
import com.nga.next.ui.user.formatVersion
import com.nga.next.viewmodel.UserUiState
import com.nga.next.viewmodel.UserViewModel

/**
 * 用户中心（B5.1 三分页骨架，对齐 nga-kot `UserCenterActivity`）：
 *
 * 顶栏标题 = 用户名，左上返回；actions = 刷新 + 通用菜单（收藏夹入口接回调；
 * 「复制用户主页链接 / 复制 BBCode」两条分享项由本页 `trailing` 追加）。
 * 主体三页：**基础信息**（概要卡 + TA 的主题/回复两个**入口**）、
 * **签名**（BBCode 展示；仅本人可进编辑页写回）、**IP 轨迹**（属地快照时间线）；
 * 页面底部居中显示「数据版本：<取回时间>」。
 *
 * 2026-12-15 用户口径：「不要在用户中心查用户发布的主题/回复，用专门路由查询」——
 * 8.9 / 8.17 的列表已搬到独立列表页 [UserPostListScreen]，本页只留入口
 * （[onOpenUserTopics] / [onOpenUserReplies]），不再内嵌列表、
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
    /** 带楼层定位打开主题（签名里 `[tid]`/`[pid]` 等跳转用）。 */
    onOpenTopicAtPid: (Long, Long) -> Unit = { tid, _ -> onOpenTopic(tid) },
    /** 签名 BBCode 里的 `[uid]` 跳用户中心。 */
    onOpenUser: (Long) -> Unit = {},
    /** 签名 BBCode 里的 `[fid]` 跳版面。 */
    onOpenForum: (Long) -> Unit = {},
    /** 签名 BBCode 里 `[pid]` 的「+」打开楼层讨论速览页。 */
    onOpenPidDiscussion: (Long, Long, String) -> Unit = { _, _, _ -> },
    /** 8.10 用户收藏夹（只读）：从通用菜单进。 */
    onOpenFavorites: (Long) -> Unit = {},
    /** 通用菜单「提醒」入口（宿主挂 `Screen.Notices`）。 */
    onNotices: (() -> Unit)? = null,
    /** 通用菜单「私信」入口（宿主挂 `Screen.Messages`）。 */
    onMessages: (() -> Unit)? = null,
    /** 通用菜单「主题历史」入口（宿主挂 `Screen.TopicHistory`）。 */
    onTopicHistory: (() -> Unit)? = null,
    /** 通用菜单「找人」入口（宿主挂 `Screen.Search(initialTab = 2)` 搜人页）。 */
    onFindUser: (() -> Unit)? = null,
    /** A09 / B1.6：通用菜单「回复历史」入口（宿主挂 `Screen.ReplyHistory`）。 */
    onReplyHistory: (() -> Unit)? = null,
    /** A10 / B1.7：通用菜单「举报记录」入口（宿主挂 `Screen.ReportHistory`）。 */
    onReportHistory: (() -> Unit)? = null,
    /** 通用菜单「Base64转换器」入口：宿主跳独立 Base64 路由页。 */
    onOpenBase64: (() -> Unit)? = null,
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
    /** A21 画像分析：更多菜单入口，传 uid 与当前用户名（宿主路由到 `ProfileAnalysisScreen`）。 */
    onOpenProfileAnalysis: (Long, String) -> Unit = { _, _ -> },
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
            // 8.16 拉黑写的是官方屏蔽名单第三行：写成功后让展示层立即按新名单过滤
            onBlockChanged = { container.officialBlockStore.invalidate() },
        )
    }
    val state by vm.uiState.collectAsStateWithLifecycle()
    // 官方屏蔽名单（展示层数据源）：读出来判断「拉黑 / 取消拉黑」状态；进页按当前账号 ensure 一次
    val officialRules by container.officialBlockStore.rules.collectAsStateWithLifecycle()
    val accountUid by container.accountRepository.activeUid
        .collectAsStateWithLifecycle(initialValue = container.accountRepository.cachedUid)
    LaunchedEffect(accountUid, uid) { container.officialBlockStore.ensure(accountUid) }
    val message by vm.message.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val searchRepository = remember(container) { DefaultSearchRepository(SearchApi(container.ngaClient)) }

    // 签名页 BBCode 交互（跳转 / 图片 / 表情），口径对齐主题正文 BbCodeContext
    val openExternal: (String) -> Unit = { url ->
        val opened = runCatching {
            context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
        }.isSuccess
        if (!opened) scope.launch { snackbar.showSnackbar("无法打开链接") }
    }
    val resolveTid: (Long, (Long) -> Unit) -> Unit = { pid, onResolved ->
        scope.launch {
            val page = runCatching { container.topicReadApi.readReplyByPid(pid) }.getOrNull()
            val post = page?.posts?.firstOrNull { it.pid == pid } ?: page?.posts?.firstOrNull()
            val tid = post?.tid?.takeIf { it > 0L } ?: page?.header?.tid?.takeIf { it > 0L }
            if (tid != null) {
                onResolved(tid)
            } else {
                val reason = runCatching {
                    container.replyDiagnosisApi.explain(pid)
                }.getOrNull()
                snackbar.showSnackbar(floorLocationFailureText(reason))
            }
        }
    }
    val bbContext = BbCodeContext(
        onOpenUrl = { url ->
            when (val route = NgaUrlRoutes.parse(url)) {
                is NgaRoute.Topic -> {
                    val pid = route.pid
                    if (pid != null && pid > 0L) onOpenTopicAtPid(route.tid, pid) else onOpenTopic(route.tid)
                }
                is NgaRoute.Floor -> resolveTid(route.pid) { tid -> onOpenTopicAtPid(tid, route.pid) }
                is NgaRoute.Forum -> onOpenForum(route.fid)
                is NgaRoute.User -> onOpenUser(route.uid)
                null -> openExternal(url)
            }
        },
        onOpenTopic = onOpenTopic,
        onOpenFloor = { pid, linkTid ->
            if (linkTid != null && linkTid > 0L) {
                onOpenTopicAtPid(linkTid, pid)
            } else {
                resolveTid(pid) { tid -> onOpenTopicAtPid(tid, pid) }
            }
        },
        onOpenUser = onOpenUser,
        onOpenUserByName = { name ->
            scope.launch {
                val uid = searchRepository.resolveUserByNameOrUid(name)
                if (uid != null) onOpenUser(uid) else snackbar.showSnackbar("找不到用户「$name」")
            }
        },
        onOpenForum = onOpenForum,
        onPidPlus = { pid -> resolveTid(pid) { tid -> onOpenPidDiscussion(tid, pid, "") } },
    )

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
    // 8.16 用户中心拉黑入口：登录且不是自己时可点；状态取官方屏蔽名单（uid / 用户名任一命中）
    val selfUid = container.accountRepository.cachedUid
    val canBlockUser = uid > 0L && (selfUid == null || selfUid != uid)
    val isUserBlocked = canBlockUser &&
        officialRules.matchAuthor(uid, username.ifBlank { null }) != null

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
                navigationIcon = { NgaBackButton(onClick = onBack) },
                actions = {
                    IconButton(onClick = { vm.load(uid, force = true) }) {
                        Icon(NgaIcons.Refresh, contentDescription = "刷新")
                    }
                    NgaCommonMenuButton(
                        onNotices = onNotices,
                        onMessages = onMessages,
                        onFavorites = { onOpenFavorites(uid) },
                        onTopicHistory = onTopicHistory,
                        onFindUser = onFindUser,
                        onReplyHistory = onReplyHistory,
                        onReportHistory = onReportHistory,
                        onOpenBase64 = onOpenBase64,
                        // 页面级分享项（2026-12-16 用户口径：只保留「复制 BBCode」「复制官方链接」，
                        // 不再吊起系统分享面板）
                        trailing = { dismiss ->
                            // 8.16 拉黑 / 取消拉黑：写官方屏蔽名单第三行（只写 uid，关键词行不受影响）
                            if (canBlockUser) {
                                DropdownMenuItem(
                                    text = { Text(if (isUserBlocked) "取消拉黑" else "拉黑") },
                                    onClick = {
                                        dismiss()
                                        vm.toggleBlock(uid, block = !isUserBlocked)
                                    },
                                )
                            }
                            // A09：观察用户入口放在用户中心菜单；浏览到 observed 用户回复时登记到回复历史
                            DropdownMenuItem(
                                text = { Text("观察此用户") },
                                onClick = {
                                    dismiss()
                                    if (uid <= 0L) return@DropdownMenuItem
                                    scope.launch {
                                        runCatching {
                                            container.replyHistoryRepository.addObservation(
                                                kind = ReplyHistoryObservationKind.USER,
                                                targetId = uid,
                                                targetName = username.ifBlank { "UID $uid" },
                                            )
                                        }.onSuccess {
                                            snackbar.showSnackbar("已加入观察用户")
                                        }.onFailure {
                                            snackbar.showSnackbar("添加观察用户失败")
                                        }
                                    }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("复制官方链接") },
                                onClick = { dismiss(); ShareLinks.copy(context, profileUrl, "已复制官方链接") },
                            )
                            DropdownMenuItem(
                                text = { Text("复制 BBCode") },
                                onClick = { dismiss(); ShareLinks.copy(context, profileBbCode, "已复制 BBCode") },
                            )
                            // A21 画像分析：本用户发言画像报告（独立页）
                            DropdownMenuItem(
                                text = { Text("画像分析") },
                                onClick = { dismiss(); onOpenProfileAnalysis(uid, username) },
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
                        )
                        1 -> SignaturePanel(
                            state = s,
                            selfUid = container.accountRepository.cachedUid,
                            signatureOverride = signatureOverride,
                            // 2.4 改版：编辑签名开独立页面（宿主路由），不再用弹窗。
                            // 把本页**已读到的 BBCode 原文**带过去，避免编辑页再发一次读请求
                            // （实测该读接口会概率性回 HTML 异常页，能省一次就省一次）
                            onEdit = { onEditSignature(uid, s.signature) },
                            bbContext = bbContext,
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

// ==================== 基础信息页（概要卡 + 主题/回复入口） ====================

/**
 * 基础信息页：概要卡在上，下面只放「TA 的主题 / TA 的回复」两个**入口**。
 *
 * 列表本体（8.9 / 8.17）已搬到独立列表页 [UserPostListScreen]，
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
        item {
            PostEntrySection(
                onOpenTopics = onOpenTopics,
                onOpenReplies = onOpenReplies,
            )
        }
    }
}

/**
 * 两个列表入口区（8.9 / 8.17）。
 *
 * 与收藏夹入口（通用菜单里的「收藏夹」）分开摆：这两个是「用户中心往下钻」的主路径，
 * 放在概要卡正下方比藏进溢出菜单更容易发现。
 */
@Composable
private fun PostEntrySection(
    onOpenTopics: () -> Unit,
    onOpenReplies: () -> Unit,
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
