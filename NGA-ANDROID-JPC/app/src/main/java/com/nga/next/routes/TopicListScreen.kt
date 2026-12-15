package com.nga.next.routes

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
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
import com.nga.next.ui.common.NgaSectionTopBar
import com.nga.next.ui.common.ShareLinks
import com.nga.next.ui.common.PageJumpDialog
import com.nga.next.ui.common.rememberFloatActionsVisible
import com.nga.next.ui.components.NgaCommonMenuButton
import com.nga.next.ui.components.NgaIcons
import com.nga.next.ui.bbcode.BbCodeLite
import com.nga.next.ui.forum.TopicListFloatActions
import com.nga.next.ui.forum.isStaleTopicTime
import com.nga.next.ui.forum.topicTimeLabel
import com.nga.next.viewmodel.TopicListUiState
import com.nga.next.viewmodel.TopicListViewModel
import com.nga.webapi.api.TopicOrder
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
    onNotices: () -> Unit = {},
    /** 12.1 发新帖：宿主挂 `Screen.Post(fid)`（合集页不发新帖，按钮隐藏）。 */
    onComposeTopic: (Long) -> Unit = {},
) {
    val vm: TopicListViewModel = viewModel(key = "topic-list-$fid-$stid") {
        TopicListViewModel(DefaultTopicListRepository(container.topicListApi))
    }
    val state by vm.uiState.collectAsStateWithLifecycle()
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
    // 版面/合集站内链与 BBCode（对齐旧 App `currentForum.obtainUrl / getBbsCode / getColBbsCode`）
    val forumLink = if (stid != null) {
        "https://bbs.nga.cn/thread.php?stid=$stid"
    } else {
        "https://bbs.nga.cn/thread.php?fid=$fid"
    }
    val forumCode = if (stid != null) "[stid=$stid]" else "[fid=$fid]"

    // 刷新/切排序都会整页重载，必须回到顶部，否则用户看到的是「内容变了但还在第 40 屏」。
    fun reloadTop(action: () -> Unit) {
        action()
        scope.launch { listState.scrollToItem(0) }
    }

    LaunchedEffect(fid, stid) {
        if (state.page == 0 && !state.loading) vm.open(fid = fid, stid = stid, fallbackTitle = titleHint)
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
                            DropdownMenuItem(
                                text = { Text("分享版面") },
                                onClick = {
                                    dismiss()
                                    ShareLinks.share(context, forumLink, "分享版面")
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
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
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
                    onOpenTopic = onOpenTopic,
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

                when {
                    state.loading && state.items.isEmpty() -> LoadingBlock()
                    state.isEmpty -> EmptyBlock(onRetry = { vm.refresh(stid = stid) })
                    else -> LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        // 底部留出 ≈96dp 安全区，最后一楼不被右下浮动按钮组遮挡
                        contentPadding = PaddingValues(bottom = 96.dp),
                    ) {
                        // 斑马色：奇数行铺一层 surfaceVariant（2026-12-15 验收口径）
                        itemsIndexed(state.items, key = { _, it -> "${it.tid}-${it.louKey()}" }) { index, topic ->
                            TopicRow(
                                topic = topic,
                                zebra = index % 2 == 1,
                                onClick = { onOpenTopic(topic.tid) },
                                // A01 长按直达末页 / 跳页：只有多页时才有意义
                                onLongClick = if (state.totalPages > 1) {
                                    { rowJumpDialog = true }
                                } else {
                                    null
                                },
                            )
                            HorizontalDivider()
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
    onOpenTopic: (Long) -> Unit,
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
                    onClick = { onOpenTopic(topic.tid) },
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
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (zebra) {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                } else {
                    Color.Transparent
                },
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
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
                fontWeight = if (topic.fontBits and 32 != 0) FontWeight.Bold else FontWeight.Normal,
                style = MaterialTheme.typography.bodyLarge,
            )
            topic.parentName?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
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
