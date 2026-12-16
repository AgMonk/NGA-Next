package com.nga.next.routes

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.nga.next.data.DefaultTopicListRepository
import com.nga.next.viewmodel.SearchContent
import com.nga.next.viewmodel.TopicSearchState
import com.nga.next.viewmodel.userMessage
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.mmkv.SettingsStore
import com.nga.next.ui.common.NgaSectionTopBar
import com.nga.next.ui.common.ShareLinks
import com.nga.next.ui.forum.TopicTitleStyle
import com.nga.next.ui.common.PageJumpDialog
import com.nga.next.ui.common.rememberFloatActionsVisible
import com.nga.next.ui.components.NgaCommonMenuButton
import com.nga.next.ui.components.NgaIcons
import com.nga.next.ui.bbcode.BbCodeLite
import com.nga.next.ui.bbcode.BbCodeContext
import com.nga.next.ui.forum.ForumHeaderCard
import com.nga.next.ui.forum.TopicListFloatActions
import com.nga.next.ui.forum.isStaleTopicTime
import com.nga.next.ui.forum.topicTimeLabel
import com.nga.next.viewmodel.PrivilegeUiState
import com.nga.next.viewmodel.TopicListUiState
import com.nga.next.viewmodel.TopicListViewModel
// B2.7 / B3.5 屏蔽体系（本机规则，只影响显示）
import com.nga.next.data.BlockEntry
import com.nga.next.data.BlockMode
import com.nga.next.data.matchForum
import com.nga.next.data.matchTopic
import com.nga.next.ui.block.BlockedTopicPlaceholderRow
import com.nga.next.ui.block.BlockedTopicsBanner
import com.nga.next.viewmodel.BlockListViewModel
import com.nga.webapi.api.TopicOrder
import com.nga.webapi.model.SubForum
import com.nga.webapi.model.TopicSummary
import kotlinx.coroutines.launch

/**
 * 版面主题列表页（`routes/topic/list`）。
 *
 * 顶栏三个右侧控件：提醒（外露图标）→ 搜索（图标）→ 唯一「更多」菜单（通用条目 + 排序 / 精华区 /
 * 复制链接 / 复制代码 / 收藏版面）。列表行按 nga-kot `item_topic.xml` 五段式：标题＋父版面名、状态标签、
 * 作者｜最后回复者(回复数)、发帖时间｜最后回复时间；第五行「主题内回复预览」本端无数据源，缺口不渲染。
 * 行尾不挂收藏按钮（4.13 行内收藏已按用户口径整体移除），收藏主题只在正文页做。
 * 合集行标出合集名，字体位含 32 的子主题加粗。点条目暂时只回调，正文页在下一步接。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopicListScreen(
    container: AppContainer,
    fid: Long,
    stid: Long? = null,
    /** 入口格上的显示名，顶栏在服务端还没回版面名时先用它（合集 fid=0 必传，否则显示「版面 0」）。 */
    titleHint: String? = null,
    onBack: () -> Unit,
    onNeedLogin: () -> Unit,
    onOpenTopic: (Long) -> Unit = {},
    /**
     * 4.5 合集 / 版面入口：`(fid, stid, name)`。合集走 `stid`（`fid` 可能为 0 / 父版面号），
     * 普通版面走 `fid`；`name` 是入口显示名，合集必传（顶栏 titleHint）。
     *
     * 本屏有三处会产生这种跳转：①列表行的合集/版面入口行（`isEntryRow`）②行内「合集·xxx」角标
     * ③面包屑里的父版面与子版面 chip。宿主统一挂 `Screen.TopicList(fid, stid, from=本屏, name)`，
     * 这样从合集再进合集也能一路返回。
     */
    onOpenForum: (Long, Long?, String?) -> Unit = { _, _, _ -> },
    onNotices: () -> Unit = {},
    /** 12.1 发新帖：宿主挂 `Screen.Post(fid)`（合集页不发新帖，按钮隐藏）。 */
    onComposeTopic: (Long) -> Unit = {},
    /** B1.5：通用菜单里的「主题历史」入口（宿主挂 `Screen.TopicHistory`）。 */
    onTopicHistory: () -> Unit = {},
    /** 6.18 版头正文里的外链（宿主挂统一 URL 分流，与楼层正文同一套）。 */
    onOpenUrl: (String) -> Unit = {},
    /** B3.5：顶部「已屏蔽 N 个主题」提示条的「点击管理」入口（宿主挂 `Screen.BlockList`）。 */
    onOpenBlockList: () -> Unit = {},
) {
    val vm: TopicListViewModel = viewModel(key = "topic-list-$fid-$stid") {
        TopicListViewModel(
            repo = DefaultTopicListRepository(container.topicListApi),
            // 6.18 版头：列表只给 `__F.topped_topic`，标题/正文再取一次 `read.php?tid=`
            headerRepo = com.nga.next.data.DefaultForumHeaderRepository(container.topicReadApi),
            headerCollapsedByDefault = { com.nga.next.mmkv.SettingsStore.forumHeaderCollapsed },
        )
    }
    val state by vm.uiState.collectAsStateWithLifecycle()
    // B2.7 / B3.5 屏蔽规则：纯本机 MMKV，只影响显示（HIDE 不渲染 / COLLAPSE 置灰 / BANNER 占位行）
    val blockVm: BlockListViewModel = viewModel(key = "topic-block-$fid-$stid") {
        BlockListViewModel(container.blockStore)
    }
    val blockState by blockVm.uiState.collectAsStateWithLifecycle()
    // 屏蔽规则是在「屏蔽管理」页改的，而本屏 VM 是 Activity 级复用的（`viewModel(key=…)` 不随返回销毁）：
    // 不重读就会一直按进屏那一刻的旧规则渲染。模拟器实测（2026-12-16）：把关键词规则从「完全隐藏」改成
    // 「折叠灰显」后返回列表仍整条不显示，只有冷启动才对——就是这条漏了 reload。
    LaunchedEffect(Unit) { blockVm.reload() }
    // 3.6 版面权限弹窗（`view_privilege`，只读）
    val privileges by vm.privileges.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    // 右下浮动按钮组：向下滚动（内容上移）时自动隐藏、向上滚动或有新位置时恢复。
    // 判定抽在 `ui/common/FloatActionsVisibility.kt`，正文页挂的是同一套（2026-12-15 用户口径：
    // 别复制粘贴两份实现）；列表底部 96dp 安全区仍保留，隐藏期间最后一行也不会被遮挡。
    val floatActionsVisible = rememberFloatActionsVisible(listState)
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    // 4.4 / 4.6 列表内搜索弹窗
    var showSearchDialog by remember { mutableStateOf(false) }
    // 右下角页码 chip：跳页弹窗（复用现有 PageJumpDialog）
    var showJumpDialog by remember { mutableStateOf(false) }
    // A01 长按列表行：直接弹跳页框（含「直达末页」按钮），不用先滚到右下角点 chip
    var rowJumpDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current
    // 4.13 行内收藏已整体移除（2026-12-15 用户口径：列表行不要收藏按钮，收藏走正文页/收藏夹）。
    // 10.7 版面收藏：fid 与合集（stid）分开收藏，键就是当前视图的那个 id
    val favorKey = stid ?: fid
    var forumFavored by remember(favorKey) { mutableStateOf(false) }
    var forumFavorBusy by remember { mutableStateOf(false) }
    // 收藏态查询依赖登录态：冷启动时 Cookie 还没落到 NgaClient 就会返回未登录，
    // 用 activeUid 当 key，登录态一到就重查一次（否则游客态看过一次后永远显示 ☆）
    val activeUid by container.accountRepository.activeUid.collectAsState(
        initial = container.accountRepository.cachedUid,
    )
    LaunchedEffect(favorKey, activeUid) {
        // 未登录时 favorList 会抛 NotLoggedIn，静默保持 ☆（避免首页游客态弹错）
        forumFavored = runCatching { container.forumApi.favorList() }.getOrNull()
            ?.any { group -> group.forums.any { it.fid == favorKey || it.id == favorKey } } == true
    }

    // 10.7 版面收藏：未登录先去登录，写操作进行中禁用防止连点；
    // 入口从原顶栏文字按钮挪进「更多」下拉（对齐旧 App `follow.xml` 已关注/未关注）。
    val toggleForumFavor: () -> Unit = {
        if (container.accountRepository.cachedUid == null) {
            onNeedLogin()
        } else {
            forumFavorBusy = true
            scope.launch {
                val target = !forumFavored
                val msg = runCatching {
                    if (target) {
                        container.forumApi.favorAdd(fid = favorKey, stid = stid)
                    } else {
                        container.forumApi.favorDel(fid = favorKey, stid = stid)
                    }
                }.getOrElse { it.userMessage("操作失败") }
                if (!msg.contains("失败")) forumFavored = target
                forumFavorBusy = false
                snackbar.showSnackbar(msg)
            }
        }
    }

    // 复制到剪贴板 + 轻提示（与正文页楼层复制同一套系统 ClipboardManager 写法）
    val copy: (String, String) -> Unit = { text, toast ->
        val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
        clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("NGA-Next", text))
        android.widget.Toast.makeText(context, toast, android.widget.Toast.LENGTH_SHORT).show()
    }
    // 合集视图 vs 版面视图：后面权限入口与分享都要按这个分支走，只在一处判定
    val collectionView = stid != null
    // 版面/合集站内链与 BBCode 统一走 `ui/common/ShareLinks.kt`（2026-12-15 用户口径）：
    // 版面/合集 BBCode 必须是 `[url=…]名称[/url]`——**官方 APP 不支持 `[fid=]`/`[stid=]` 这类 id 标签**，
    // 只能按链接引用；名称用当前列表标题（合集标题来自 `set_topic_subject`，版面标题来自 `__F.name`）。
    val forumLink = if (collectionView) {
        ShareLinks.collectionLink(stid)
    } else {
        ShareLinks.forumLink(fid)
    }
    val forumCode = if (collectionView) {
        ShareLinks.collectionBbCode(stid, state.title)
    } else {
        ShareLinks.forumBbCode(fid, state.title)
    }

    // 刷新/切排序都会整页重载，必须回到顶部，否则用户看到的是「内容变了但还在第 40 屏」。
    fun reloadTop(action: () -> Unit) {
        action()
        scope.launch { listState.scrollToItem(0) }
    }

    /**
     * 4.5 列表行点击：合集/版面入口行**不能**再打开主题正文（qa 两次打回的就是这条）。
     * 目标由 [topicEntryTargetOf] 纯函数算出，列表态与搜索结果态共用。
     */
    val openRow: (TopicSummary) -> Unit = { topic ->
        when (val target = topicEntryTargetOf(topic)) {
            is TopicEntryTarget.Collection -> onOpenForum(target.fid, target.stid, target.name)
            is TopicEntryTarget.Forum -> onOpenForum(target.fid, null, target.name)
            is TopicEntryTarget.Topic -> onOpenTopic(target.tid)
        }
    }
    // 行内「合集·xxx」角标：进该行所属的合集 / 版面（见 [parentEntryOf]）
    val openCollectionOfRow: (TopicSummary) -> Unit = { topic ->
        when (val target = parentEntryOf(topic)) {
            is TopicEntryTarget.Collection -> onOpenForum(target.fid, target.stid, target.name)
            is TopicEntryTarget.Forum -> onOpenForum(target.fid, null, target.name)
            // parentEntryOf 不会给 Topic，但 sealed 分支要写全
            is TopicEntryTarget.Topic, null -> Unit
        }
    }

    LaunchedEffect(fid, stid) {
        // 只判 `page == 0` 不够：本屏是同一个调用点复用，`viewModel(key=…)` 在进程内可能命中
        // 一个**别的版面留下的** VM（state.fid 与本次目标不一致、page 已经不是 0），
        // 这时守卫会直接跳过 open()，页面就永远停在「版面 0 / 这个版面没有可显示的主题」。
        // 2026-12-15 模拟器实测：从列表点「子版面 chip」「行内合集角标」进版面必现。
        // 正确判据是「当前 VM 的状态是不是就是这次要看的版面」。
        if (state.fid != fid || state.page == 0) {
            vm.open(fid = fid, stid = stid, fallbackTitle = titleHint)
        }
    }

    // 翻页/刷新/切排序都是整页替换，一律回到列表顶部
    fun goPage(action: () -> Unit) {
        action()
        scope.launch { listState.scrollToItem(0) }
    }

    // 4.13 行内收藏已移除：本屏不再有行内收藏行为，收藏主题走正文页右滑抽屉/收藏夹。

    Scaffold(
        topBar = {
            // 与正文页同一套顶栏（`ui/common/NgaSectionTopBar.kt`）：左箭头返回 + 标题缩字号两行 + 右侧图标组
            NgaSectionTopBar(
                title = state.title,
                onBack = onBack,
                actions = {
                    // 旧 App `common_menu.xml`：提醒入口提到顶栏直接可见；菜单内不再重复「提醒」行。
                    IconButton(onClick = onNotices) {
                        Icon(NgaIcons.Notifications, contentDescription = "提醒")
                    }
                    // 旧 App `search.xml`：搜索入口，打开现有列表内搜索弹窗（语义保持不变）
                    IconButton(onClick = { showSearchDialog = true }) {
                        Icon(NgaIcons.Search, contentDescription = "搜索")
                    }
                    // 旧 App `common_menu.xml`：私信/历史/举报/收藏夹/找人本屏无回调，全传 null 显示「待接入」，
                    // 仅自带的 Base64 转换器可用；排序、精华区、复制链接/代码、收藏版面作为页面条目追加进同一个下拉。
                    NgaCommonMenuButton(
                        showNotices = false,
                        // B1.5：主题浏览历史已落地，本屏菜单不再显示「待接入」
                        onTopicHistory = onTopicHistory,
                        trailing = { dismiss ->
                            DropdownMenuItem(
                                text = { Text(orderLabel(state.order)) },
                                onClick = { dismiss(); reloadTop { vm.cycleOrder() } },
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(if (state.digestOnly) "✓ 精华区（已开）" else "精华区")
                                },
                                onClick = { dismiss(); reloadTop { vm.toggleDigest(stid = stid) } },
                            )
// 分享组（2026-12-15 用户口径：按所在页面给复制 BBCode / 官方链接 + 系统分享）
                            // 合集页同样有这三项——分享项挂在**页面级**，不是只挂 fid 分支。
                            DropdownMenuItem(
                                text = { Text(if (collectionView) "分享合集" else "分享版面") },
                                onClick = {
                                    dismiss()
                                    ShareLinks.share(context, forumLink, if (collectionView) "分享合集" else "分享版面")
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("复制官方链接") },
                                onClick = { dismiss(); copy(forumLink, "已复制官方链接") },
                            )
                            DropdownMenuItem(
                                text = { Text("复制 BBCode") },
                                onClick = { dismiss(); copy(forumCode, "已复制 BBCode") },
                            )
                            // 3.6 版面权限信息（`view_privilege`，只读）。
                            // 合集视图没有自己的权限页：`__F.fid` 在合集里指的是**父版面**
                            // （`__F.name` 是父版面名、合集名在 `set_topic_subject`），所以合集下
                            // 查的是父版面权限，文案也明说「父版面」，别让用户以为查的是合集自己。
                            val privilegeFid: Long? =
                                if (collectionView) state.parentForumFid else fid.takeIf { it != 0L }
                            DropdownMenuItem(
                                text = { Text(if (collectionView) "父版面权限" else "版面权限") },
                                enabled = privilegeFid != null && privileges?.loading != true,
                                onClick = { dismiss(); vm.openPrivileges(isCollection = collectionView) },
                            )
                            DropdownMenuItem(
                                text = { Text(if (forumFavored) "已收藏" else "收藏版面") },
                                enabled = !forumFavorBusy,
                                onClick = { dismiss(); toggleForumFavor() },
                            )
                        },
                    )
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            // 搜索结果态下不挂浮动按钮组：搜索翻页走结果块自带的 Pager，避免两套页码并存。
            if (state.search == null && state.items.isNotEmpty()) {
                AnimatedVisibility(
                    visible = floatActionsVisible,
                    enter = fadeIn() + slideInVertically(initialOffsetY = { it / 2 }),
                    exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 2 }),
                ) {
                    TopicListFloatActions(
                        page = state.page.coerceAtLeast(1),
                        totalPages = state.totalPages,
                        refreshing = state.loading,
                        onPagerClick = { showJumpDialog = true },
                        onRefresh = { reloadTop { vm.refresh(stid = stid) } },
                        // 12.1 发新帖：只有版面视图（有 fid 且非合集）能发，合集页按契约没有发帖入口。
                        // 注意不能写 `fid > 0`：网事杂谈等主版面号是负数（-7），正数口径会把发帖钮吞掉。
                        onPost = if (stid == null && fid != 0L) {
                            {
                                if (container.accountRepository.cachedUid == null) {
                                    onNeedLogin()
                                } else {
                                    onComposeTopic(fid)
                                }
                            }
                        } else {
                            null
                        },
                    )
                }
            }
        },
    ) { padding ->
        if (showSearchDialog) {
            TopicSearchDialog(
                isCollection = stid != null,
                onDismiss = { showSearchDialog = false },
                onSubmit = { keyword, content ->
                    showSearchDialog = false
                    reloadTop { vm.search(keyword = keyword, content = content, stid = stid) }
                },
            )
        }
        if (showJumpDialog) {
            PageJumpDialog(
                current = state.page.coerceAtLeast(1),
                total = state.totalPages,
                onDismiss = { showJumpDialog = false },
                onJump = { page ->
                    showJumpDialog = false
                    goPage { vm.goto(page, stid = stid) }
                },
            )
        }
        // A01 长按列表行：同一个跳页框，「末页」由 PageJumpDialog 自带入口覆盖
        if (rowJumpDialog) {
            PageJumpDialog(
                current = state.page.coerceAtLeast(1),
                total = state.totalPages,
                onDismiss = { rowJumpDialog = false },
                onJump = { page ->
                    rowJumpDialog = false
                    goPage { vm.goto(page, stid = stid) }
                },
            )
        }
        // 3.6 版面权限（`view_privilege`）：来源 `nuke.php?__lib=view_privilege&__act=view&fid=`
        privileges?.let { p ->
            PrivilegeDialog(state = p, onDismiss = vm::dismissPrivileges)
        }
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            // B3.5 被屏蔽主题提示条：只统计当前页命中数（不查全站），点击进管理页
            val blockedHere = state.items.count { blockState.entries.matchTopic(it) != null }
            if (blockedHere > 0) {
                BlockedTopicsBanner(count = blockedHere, onOpenManage = onOpenBlockList)
            }
            val search = state.search

            if (search != null) {
                SearchResultBlock(
                    search = search,
                    listState = listState,
                    onExit = { vm.exitSearch() },
                    onNeedLogin = onNeedLogin,
                    onRetry = { vm.search(search.keyword, search.content, stid = stid) },
                    onPrev = { goPage { vm.searchPrev(stid = stid) } },
                    onNext = { goPage { vm.searchNext(stid = stid) } },
                    onOpenRow = openRow,
                    onOpenParent = openCollectionOfRow,
                )
            } else {
                state.error?.let { msg ->
                    Surface(color = MaterialTheme.colorScheme.errorContainer) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = msg,
                                modifier = Modifier.weight(1f),
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            if (state.needLogin) {
                                TextButton(onClick = onNeedLogin) { Text("去登录") }
                            } else {
                                TextButton(onClick = { vm.refresh(stid = stid) }) { Text("重试") }
                            }
                        }
                    }
                }

                // 3.7 版面内「子版面 / 合集」面包屑 + 3.3 子版面列表（只读展示）：
                // 合集页显示「父版面 › 合集名」，父版面可点回版面列表；普通版面只挂子版面 chip 行。
                ForumCrumbs(
                    parentName = state.forumName,
                    collectionName = state.collectionName,
                    parentFid = state.parentForumFid,
                    subForums = state.subForums,
                    onOpenForum = onOpenForum,
                    blockEntries = blockState.entries,
                )

                // 6.18 版头：`__F.topped_topic` → 再取一次主楼，折叠框渲染完整 BBCode。
                // 取不到时整块不出现（版头是附加信息，不占高度、不报错）。
                state.forumHeader?.let { header ->
                    ForumHeaderCard(
                        header = header,
                        expanded = state.forumHeaderExpanded,
                        onToggle = vm::toggleForumHeader,
                        onOpenTopic = onOpenTopic,
                        bbContext = BbCodeContext(
                            onOpenUrl = { url -> onOpenUrl(url) },
                            onOpenTopic = { tid -> onOpenTopic(tid) },
                            // 版头里 `[fid=]` 只带 fid，没有合集 stid 与名称：按「纯版面」跳
                            onOpenForum = { fid -> onOpenForum(fid, null, null) },
                        ),
                    )
                }

                when {
                    state.loading && state.items.isEmpty() -> LoadingBlock()
                    state.isEmpty -> EmptyBlock(onRetry = { vm.refresh(stid = stid) })
                    else -> LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        // R5：右下浮动按钮组实测高 ≈108dp（发帖钮 48 + 间距 12 + 刷新/页码行 48）再叠 16dp 边距，
                        // 原来只留 96dp 会压住末行（列表自带的页码行）文字与 chip。按 124dp + 余量取 144dp。
                        contentPadding = PaddingValues(bottom = 144.dp),
                    ) {
                        // 斑马色：奇数行铺一层 surfaceVariant（2026-12-15 验收口径）
                        itemsIndexed(state.items, key = { _, it -> "${it.tid}-${it.louKey()}" }) { index, topic ->
                            // B2.7 三种屏蔽方式：HIDE 不渲染 / COLLAPSE 置灰不可点 / BANNER 只留占位行
                            val blockMode = blockState.entries.matchTopic(topic)?.mode
                            if (blockMode != BlockMode.HIDE) {
                                when (blockMode) {
                                    BlockMode.HIDE -> Unit
                                    BlockMode.COLLAPSE -> TopicRow(
                                        topic = topic,
                                        zebra = index % 2 == 1,
                                        onClick = {},
                                        onLongClick = null,
                                        onOpenParent = null,
                                        dimmed = true,
                                    )
                                    BlockMode.BANNER -> BlockedTopicPlaceholderRow(
                                        title = BbCodeLite.unescapeHtml(topic.subject),
                                    )
                                    null -> TopicRow(
                                        topic = topic,
                                        zebra = index % 2 == 1,
                                        onClick = { openRow(topic) },
                                        // 行内「合集·xxx」角标：点它进所属合集（合集 id 可靠来源是 topic_misc 字段 2）
                                        onOpenParent = openCollectionOfRow,
                                        // A01 长按直达末页 / 跳页：只有多页时才有意义；
                                        // 开关继承旧 App `GlobalProperty.showPagerDialog`（设置 → 显示与渲染）
                                        onLongClick = if (state.totalPages > 1 && SettingsStore.showPagerDialog) {
                                            { rowJumpDialog = true }
                                        } else {
                                            null
                                        },
                                    )
                                }
                                HorizontalDivider()
                            }
                        }
                        if (state.items.isNotEmpty()) {
                            item {
                                Pager(
                                    page = state.page,
                                    hasPrev = state.hasPrev,
                                    hasNext = state.hasNext,
                                    onPrev = { goPage { vm.prev(stid = stid) } },
                                    onNext = { goPage { vm.next(stid = stid) } },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 4.4 / 4.6 列表内搜索：关键词 + 命中范围三档，范围由当前视图决定（版面/合集）。 */
@Composable
private fun TopicSearchDialog(
    isCollection: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (String, SearchContent) -> Unit,
) {
    var keyword by remember { mutableStateOf("") }
    var content by remember { mutableStateOf(SearchContent.TITLE) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isCollection) "合集内搜索" else "版面内搜索") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = keyword,
                    onValueChange = { keyword = it },
                    label = { Text("关键词") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SearchContent.entries.forEach { c ->
                        FilterChip(
                            selected = content == c,
                            onClick = { content = c },
                            label = { Text(c.label) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = keyword.isNotBlank(), onClick = { onSubmit(keyword, content) }) {
                Text("搜索")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/** 搜索结果态：横幅（关键词/范围/退出）+ 错误条 + 结果行 + 翻页。 */
@Composable
private fun SearchResultBlock(
    search: TopicSearchState,
    listState: LazyListState,
    onExit: () -> Unit,
    onNeedLogin: () -> Unit,
    onRetry: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onOpenRow: (TopicSummary) -> Unit,
    onOpenParent: ((TopicSummary) -> Unit)? = null,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "搜索「${search.keyword}」· ${search.content.label}",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            TextButton(onClick = onExit) { Text("退出搜索") }
        }
    }
    search.error?.let { msg ->
        Surface(color = MaterialTheme.colorScheme.errorContainer) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = msg,
                    modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.bodySmall,
                )
                if (search.needLogin) {
                    TextButton(onClick = onNeedLogin) { Text("去登录") }
                } else {
                    TextButton(onClick = onRetry) { Text("重试") }
                }
            }
        }
    }
    when {
        search.loading && search.items.isEmpty() -> LoadingBlock()
        search.noResult -> Text(
            text = "没有符合条件的结果",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(24.dp),
        )
        search.items.isEmpty() && !search.loading -> Text(
            text = "没有匹配的主题",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(24.dp),
        )
        else -> LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            itemsIndexed(search.items, key = { _, it -> "${it.tid}-${it.hitPid ?: 0}" }) { index, topic ->
                TopicRow(
                    topic = topic,
                    zebra = index % 2 == 1,
                    onClick = { onOpenRow(topic) },
                    onOpenParent = onOpenParent,
                )
                HorizontalDivider()
            }
            item {
                Pager(
                    page = search.page,
                    hasPrev = search.hasPrev,
                    hasNext = search.hasNext,
                    onPrev = onPrev,
                    onNext = onNext,
                )
            }
        }
    }
}

/** 列表行。合集镜像帖的 `tid` 可能与普通帖重复，key 里带上合集名兜底。 */
private fun TopicSummary.louKey(): String = parentName ?: ""

/**
 * 列表行（对齐 nga-kot `item_topic.xml` 五段式）：
 * 1. 标题（maxLines=3、ellipsis，字体位 32 加粗）＋ 右侧父版面名；回复数不再挤在标题行；
 * 2. 状态标签 `[标签]` 紧排（warn=error、info=primary、其余 onSurfaceVariant）；无标签整行不出现；
 * 3. 左作者（Person 小图标）｜ 右 `最后回复者(回复数)`；作者名为空时只显示 `(回复数)`；
 * 4. 左发帖时间 ｜ 右最后回复时间（同一套短格式，见 `topicTimeLabel`）；行尾不再有收藏按钮
 *   （2026-12-15 用户口径：行内收藏整体移除，收藏主题只在正文页做）；
 * 5. 主题内回复预览：本端 `TopicSummary` 无回复预览对象（仅搜索态 `hitReply`），缺口，不渲染、不造数据。
 *
 * @param zebra 奇数行铺 `surfaceVariant` 淡底（斑马色，2026-12-15 验收口径）；偶数行保持透明，
 *   底色画在整行上（`background` 在 `padding` 之前），左右不留白边。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TopicRow(
    topic: TopicSummary,
    zebra: Boolean,
    onClick: () -> Unit,
    /** A01 长按楼层行：弹「跳页 / 直达末页」选择器（`totalPages <= 1` 时宿主不传，避免弹一个只有一页的框）。 */
    onLongClick: (() -> Unit)? = null,
    /**
     * 4.5 行内「合集·xxx」角标点击：进该行所属合集。`topic.stid <= 0` 时宿主也可传，
     * 这里自己按 `topic.stid` 判断是否可点（不可点就退化成纯文本，不弹错误）。
     */
    onOpenParent: ((TopicSummary) -> Unit)? = null,
    /** B2.7 折叠灰显：命中 `COLLAPSE` 屏蔽方式的主题行不可点、标题降为次级色。 */
    dimmed: Boolean = false,
) {
    // 标题自定义样式（`topic_misc` 的 `_BIT1`：红/蓝/绿/橙/银 + B/I/U→加粗），
    // 口径同 web-vite `titleStyleFromBit1`；解不出时返回无样式，标题走默认色
    val titleStyle = remember(topic.topicMisc) { TopicTitleStyle.of(topic.topicMisc) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            // 斑马色（2026-12-15 用户口径：原来 0.45 太淡看不见）：奇数行铺更实的 surfaceVariant
            .background(
                if (zebra) {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.9f)
                } else {
                    Color.Transparent
                },
            )
            .combinedClickable(enabled = !dimmed, onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // 第一行：标题 ＋ 父版面名（`parentName` 实测形如 `[股市]技术分析`，已带括号）
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                // 标题是纯文本场景：服务端会夹多层 HTML 实体（`&amp;` / `&#10;` / `&nbsp;`），
                // 复用正文那套「解到不动点」的解码（只解实体、不碰 BBCode 标签），见 `BbCodeLite.unescapeHtml`。
                text = BbCodeLite.unescapeHtml(topic.subject).ifBlank { "(无标题)" },
                modifier = Modifier.weight(1f),
maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                color = if (dimmed) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    titleStyle.color ?: MaterialTheme.colorScheme.onSurface
                },
                fontWeight = if (titleStyle.bold || topic.fontBits and 32 != 0) {
                    FontWeight.Bold
                } else {
                    FontWeight.Normal
                },
                style = MaterialTheme.typography.bodyLarge,
            )
            topic.parentName?.let {
                // 4.5 合集子主题行的「合集·xxx」角标可点：能进合集（有 stid）就进合集，
                // 否则进它所属的版面（列表 JSON 里跨版引用只有 parent[0]）。qa 打回原状：点下去进的是主题正文。
                val openParent = onOpenParent
                val canOpen = openParent != null && parentEntryOf(topic) != null
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = if (canOpen && openParent != null) {
                        Modifier.clickable { openParent.invoke(topic) }
                    } else {
                        Modifier
                    },
                )
            }
        }
        // 第二行：状态标签
        if (topic.statusBadges.isNotEmpty()) {
            Row {
                topic.statusBadges.forEach { badge ->
                    Text(
                        text = "[${badge.label}]",
                        style = MaterialTheme.typography.labelSmall,
                        color = when (badge.kind) {
                            "warn" -> MaterialTheme.colorScheme.error
                            "info" -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }
        // 第三行：作者 ｜ 最后回复者(回复数)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                NgaIcons.Person,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = topic.displayAuthor.ifBlank { "未知" },
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val lastPoster = topic.lastposter
            Text(
                text = if (lastPoster.isBlank()) "(${topic.replies})" else "$lastPoster(${topic.replies})",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // 第四行：发帖时间 ｜ 最后回复时间（行尾不再挂任何收藏按钮/占位）
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.weight(1f)) {
                TopicTimeLabel(text = topicTimeLabel(topic.postdate), stale = isStaleTopicTime(topic.postdate))
            }
            TopicTimeLabel(text = topicTimeLabel(topic.lastpost), stale = isStaleTopicTime(topic.lastpost))
        }
    }
}

@Composable
private fun Pager(
    page: Int,
    hasPrev: Boolean,
    hasNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onPrev, enabled = hasPrev) { Text("上一页") }
            Text("第 $page 页", style = MaterialTheme.typography.labelLarge)
            OutlinedButton(onClick = onNext, enabled = hasNext) { Text("下一页") }
        }
        if (!hasNext) {
            Text(
                "已到最后一页",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

/** 顶栏排序按钮文案：直接显示当前生效的排序，比「按回复」这种按钮名更好读。 */
private fun orderLabel(order: TopicOrder?): String = when (order) {
    null -> "排序：默认"
    TopicOrder.LAST_POST_DESC -> "排序：回复"
    TopicOrder.POST_DATE_DESC -> "排序：发帖"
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
private fun EmptyBlock(onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("这个版面没有可显示的主题", style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = onRetry) { Text("重新加载") }
    }
}

/**
 * 列表行第四行的时间文本。
 *
 * 文本由 [topicTimeLabel] 给出（分钟前 / hh:mm / 昨天·前天 / MM-dd / yyyy-MM-dd 五档）；
 * [stale]（超过一个月）时额外加一层 error 淡底 + error 文字，让「多久以前的帖子」一眼可辨
 * （2026-12-15 验收口径：超过一个月的背景高亮）。
 */
@Composable
private fun TopicTimeLabel(
    text: String,
    stale: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!stale) {
        Text(
            text = text,
            modifier = modifier,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    Text(
        text = text,
        modifier = modifier
            .clip(RoundedCornerShape(3.dp))
            .background(MaterialTheme.colorScheme.error.copy(alpha = 0.16f))
            .padding(horizontal = 4.dp, vertical = 1.dp),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.error,
    )
}

// ==================== 4.5 入口行路由 ====================

/**
 * 列表行的点击目标（4.5）。
 *
 * 背景：`thread.php` 的 `__T` 里有两种**非主题行**——`type` 位 15「合集入口」与位 21「版面镜像」。
 * 它们没有可读正文，点进去只会看到空主题（qa 两次打回「合集列表从 UI 走不进去」就是这么来的），
 * 正确行为是进合集列表或对应版面列表。
 */
internal sealed interface TopicEntryTarget {
    /** 合集列表：`stid` 是合集 id，`fid` 只是入口所在的父版面（可能没有，给 0）。 */
    data class Collection(val stid: Long, val fid: Long, val name: String?) : TopicEntryTarget

    /** 版面列表：`fid` 是版面 id（`fid` 可能是负数，如网事杂谈 -7，别用 `> 0` 判存在）。 */
    data class Forum(val fid: Long, val name: String?) : TopicEntryTarget

    /** 普通主题：打开正文。 */
    data class Topic(val tid: Long) : TopicEntryTarget
}

/**
 * 行 → 点击目标。
 *
 * 实测（2026-12-15，`thread.php?fid=-7&__output=11`）三条硬事实：
 * 1. **合集入口行的 `tid` 就是合集号**：`[股市]技术分析` 入口行 `tid=47206901 / type=33792`，
 *    而 `thread.php?stid=47206901` 正是这个合集的列表（`__F.set_topic_subject=[股市]技术分析`）。
 *    这类行的 `topic_misc` 是空的，所以 `topic.stid` 拿不到，必须退回用 `tid`。
 * 2. 合集子主题行（`type` 位 16、`topic_misc` 非空）的合集号在 `topic_misc` 字段 2 / `parent[1]`。
 * 3. 位 21「版面镜像」行的 `tid` 是**真主题**，只有 `fid` 指向被镜像的版面。
 */
internal fun topicEntryTargetOf(topic: TopicSummary): TopicEntryTarget {
    if (!topic.isEntryRow) return TopicEntryTarget.Topic(topic.tid)
    // 位 15「合集入口」：tid 即合集号（见上），合集名用这一行的标题（父版面名是 `parent[2]`，不能当合集名）
    if (topic.type and COLLECTION_ENTRY_BIT != 0) {
        val stid = topic.stid.takeIf { it > 0L } ?: topic.tid
        return TopicEntryTarget.Collection(stid = stid, fid = topic.parentFid ?: 0L, name = topic.subject)
    }
    if (topic.stid > 0L) {
        return TopicEntryTarget.Collection(
            stid = topic.stid,
            fid = topic.parentFid ?: 0L,
            name = topic.parentName ?: topic.subject,
        )
    }
    if (topic.fid != 0L) return TopicEntryTarget.Forum(topic.fid, topic.subject)
    // 既没有合集 id 也没有版面 id：退回原行为，至少能点开看看
    return TopicEntryTarget.Topic(topic.tid)
}

/** `type` 位 15：合集入口行（`1 shl 15`）。 */
private const val COLLECTION_ENTRY_BIT = 1 shl 15

/**
 * 行内「合集·xxx」角标 / `parent` 字段的点击目标；没有可去之处时返回 null（角标退化成纯文本）。
 *
 * 实测（2026-12-15，`thread.php?fid=-7&__output=11`）：跨版引用的帖子只有
 * `parent:{"0":-1459709,"2":"职场人生"}` 且 `topic_misc` 为 null —— 也就是说**列表 JSON 里没有合集 id**，
 * 这时角标只能进「所属版面」（`parent[0]`），不能假装能进合集。
 */
internal fun parentEntryOf(topic: TopicSummary): TopicEntryTarget? {
    val name = topic.parentName
    if (topic.stid > 0L) {
        return TopicEntryTarget.Collection(stid = topic.stid, fid = topic.parentFid ?: 0L, name = name ?: topic.subject)
    }
    val fid = topic.parentFid ?: 0L
    if (fid != 0L) return TopicEntryTarget.Forum(fid = fid, name = name ?: topic.subject)
    return null
}

// ==================== 3.7 面包屑 + 3.3 子版面 ====================

/**
 * 版面内「子版面 / 合集」面包屑与子版面列表（只读展示）。
 *
 * - 合集页：`__F.name` 是**父版面名**、`__F.set_topic_subject` 才是合集名
 *   （`TopicListApi.md` §4.2，用 `__F.name` 当合集名会把面包屑写成「游戏专版/合集 › 游戏专版/合集」）；
 * - 子版面：`__F.sub_forums`（`[id,name,?,mirrorId,bit]`，`bit & 16` 表示它本身是合集）；
 * - 两者都没有时**整块不出现**，不占列表高度。
 */
@Composable
private fun ForumCrumbs(
    parentName: String?,
    collectionName: String?,
    parentFid: Long?,
    subForums: List<SubForum>,
    onOpenForum: (Long, Long?, String) -> Unit,
    /** B2.7：子版面 chip 也按屏蔽规则三态处理（HIDE 不渲染 / COLLAPSE 置灰不可点 / BANNER 显示「已屏蔽」）。 */
    blockEntries: List<BlockEntry> = emptyList(),
) {
    if (collectionName == null && subForums.isEmpty()) return
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (collectionName != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
                if (!parentName.isNullOrBlank()) {
                    Text(
                        text = parentName,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        modifier = Modifier.clickable(enabled = parentFid != null && parentFid != 0L) {
                            if (parentFid != null && parentFid != 0L) {
                                onOpenForum(parentFid, null, parentName)
                            }
                        },
                    )
                    Text(
                        text = "›",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = collectionName,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }
        }
        if (subForums.isNotEmpty()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
                Text(
                    text = "子版面",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                subForums.forEach { sub ->
                    // B2.7 子版面 chip：合集用 stid 通道匹配，普通版面用 fid；三种方式分别处理
                    val mode = blockEntries.matchForum(
                        fid = if (sub.isCollection) null else sub.id,
                        stid = if (sub.isCollection) sub.id else null,
                        name = sub.name,
                    )?.mode
                    if (mode != BlockMode.HIDE) {
                        val dimmed = mode == BlockMode.COLLAPSE
                        Text(
                            text = if (mode == BlockMode.BANNER) "已屏蔽" else sub.name,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (dimmed || mode == BlockMode.BANNER) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            maxLines = 1,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .clickable(enabled = mode == null) {
                                    // 子版面自己可能是合集（bit & 16）：那种只能走 stid 通道
                                    if (sub.isCollection) {
                                        onOpenForum(0L, sub.id, sub.name)
                                    } else {
                                        onOpenForum(sub.id, null, sub.name)
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        }
    }
}

// ==================== 3.6 版面权限 ====================

/**
 * 版面权限对话框（`nuke.php?__lib=view_privilege&__act=view&fid=`，只读）。
 *
 * 服务端回的是**一小段 HTML**（`data` 为 HTML 字符串数组），契约层已按 `h4.til` 拆成
 * 「标题 + 正文」，这里只做纯文本展示：错态原样透出服务端文案（如「56:版面ID…不存在」），
 * 空态给一句可读提示，都不崩。
 */
@Composable
private fun PrivilegeDialog(state: PrivilegeUiState, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (state.parentOfCollection) "父版面权限" else "版面权限") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // 合集自身没有权限页：这里查的是 `__F.fid` 指向的父版面，必须明说，
                // 否则用户会以为查的是合集。
                if (state.parentOfCollection) {
                    Text(
                        text = "合集没有独立的权限页，这里显示它所属父版面的权限。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                when {
                    state.loading -> Text("正在读取版面权限…", style = MaterialTheme.typography.bodySmall)
                    state.error != null -> Text(
                        text = state.error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    state.empty -> Text(
                        text = "服务端没有返回权限说明",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    else -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        state.page?.sections?.forEach { section ->
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = section.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                if (section.body.isNotBlank()) {
                                    Text(
                                        text = section.body,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}
