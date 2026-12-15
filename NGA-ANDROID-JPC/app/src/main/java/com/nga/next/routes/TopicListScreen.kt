package com.nga.next.routes

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.ui.favorite.FavoritePickerDialog
import com.nga.next.ui.favorite.rememberFavoritePicker
import com.nga.next.viewmodel.TopicListUiState
import com.nga.next.viewmodel.TopicListViewModel
import com.nga.webapi.api.TopicOrder
import com.nga.webapi.model.TopicSummary
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 版面主题列表页（`routes/topic/list`）。
 *
 * 只做「看一眼列表」这一件事：标题 + 作者 + 回复数 + 最后回复时间，
 * 合集行标出合集名，字体位含 32 的子主题加粗。点条目暂时只回调，正文页在下一步接。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopicListScreen(
    container: AppContainer,
    fid: Long,
    stid: Long? = null,
    onBack: () -> Unit,
    onNeedLogin: () -> Unit,
    onOpenTopic: (Long) -> Unit = {},
) {
    val vm: TopicListViewModel = viewModel(key = "topic-list-$fid-$stid") {
        TopicListViewModel(DefaultTopicListRepository(container.topicListApi))
    }
    val state by vm.uiState.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    // 4.4 / 4.6 列表内搜索弹窗
    var showSearchDialog by remember { mutableStateOf(false) }
    // 4.13 行内收藏。契约限制：`tpcurl` 的 `fav=` 标记**只在收藏夹视角**下发，
    // 版面/搜索列表永远拿不到收藏态，所以这里额外用本地集合做乐观标记（本屏有效）。
    val locallyFavored = remember { mutableStateListOf<Long>() }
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
    val favoritePicker = rememberFavoritePicker(
        repository = container.favoriteRepository,
        onMessage = { msg -> scope.launch { snackbar.showSnackbar(msg) } },
        onAdded = { tid, _ -> if (!locallyFavored.contains(tid)) locallyFavored.add(tid) },
    )

    // 刷新/切排序都会整页重载，必须回到顶部，否则用户看到的是「内容变了但还在第 40 屏」。
    fun reloadTop(action: () -> Unit) {
        action()
        scope.launch { listState.scrollToItem(0) }
    }

    LaunchedEffect(fid, stid) {
        if (state.page == 0 && !state.loading) vm.open(fid = fid, stid = stid)
    }

    // 翻页/刷新/切排序都是整页替换，一律回到列表顶部
    fun goPage(action: () -> Unit) {
        action()
        scope.launch { listState.scrollToItem(0) }
    }

    // 4.13 行内收藏：列表行与搜索结果行共用一套行为
    val onFavorTopic: (TopicSummary) -> Unit = { topic ->
        when {
            topic.isFavored -> scope.launch { snackbar.showSnackbar("已收藏（在收藏夹里取消）") }
            container.accountRepository.cachedUid == null -> scope.launch {
                snackbar.showSnackbar("未登录，无法收藏")
            }
            else -> favoritePicker.open(topic.tid, 0, "收藏到")
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(state.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { TextButton(onClick = onBack) { Text("返回") } },
                actions = {
                    TextButton(onClick = { reloadTop { vm.cycleOrder() } }) {
                        Text(orderLabel(state.order))
                    }
                    // 10.7 版面收藏：未登录先去登录，写操作进行中禁用防止连点
                    TextButton(
                        enabled = !forumFavorBusy,
                        onClick = {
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
                        },
                    ) { Text(if (forumFavored) "★本版" else "☆本版") }
                    TextButton(onClick = { reloadTop { vm.refresh(stid = stid) } }) { Text("刷新") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        FavoritePickerDialog(state = favoritePicker)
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
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            val search = state.search
            if (search == null) {
                // 4.3 / 4.7 精华区入口 + 4.4 / 4.6 搜索入口
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(
                        selected = state.digestOnly,
                        onClick = { reloadTop { vm.toggleDigest(stid = stid) } },
                        label = { Text("精华区") },
                    )
                    TextButton(onClick = { showSearchDialog = true }) {
                        Text(if (stid != null) "搜索合集" else "搜索本版")
                    }
                }
            }

            if (search != null) {
                SearchResultBlock(
                    search = search,
                    listState = listState,
                    onExit = { vm.exitSearch() },
                    onNeedLogin = onNeedLogin,
                    onRetry = { vm.search(search.keyword, search.content, stid = stid) },
                    onPrev = { goPage { vm.searchPrev(stid = stid) } },
                    onNext = { goPage { vm.searchNext(stid = stid) } },
                    favoredOf = { topic -> topic.isFavored || locallyFavored.contains(topic.tid) },
                    onFavor = onFavorTopic,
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
                    else -> LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                        items(state.items, key = { "${it.tid}-${it.louKey()}" }) { topic ->
                            TopicRow(
                                topic = topic,
                                favored = topic.isFavored || locallyFavored.contains(topic.tid),
                                onClick = { onOpenTopic(topic.tid) },
                                onFavorClick = { onFavorTopic(topic) },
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
    favoredOf: (TopicSummary) -> Boolean,
    onFavor: (TopicSummary) -> Unit,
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
            items(search.items, key = { "${it.tid}-${it.hitPid ?: 0}" }) { topic ->
                TopicRow(
                    topic = topic,
                    favored = favoredOf(topic),
                    onClick = { onOpenTopic(topic.tid) },
                    onFavorClick = { onFavor(topic) },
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

@Composable
private fun TopicRow(
    topic: TopicSummary,
    favored: Boolean,
    onClick: () -> Unit,
    onFavorClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = topic.subject.ifBlank { "(无标题)" },
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                fontWeight = if (topic.fontBits and 32 != 0) FontWeight.Bold else FontWeight.Normal,
                style = MaterialTheme.typography.bodyLarge,
            )
            // 行内收藏星（4.13）：`favored` 由 tpcurl 的 fav= 标记或「本屏刚收藏」共同决定
            Text(
                text = if (favored) "★" else "☆",
                modifier = Modifier.clickable(onClick = onFavorClick).padding(start = 8.dp),
                style = MaterialTheme.typography.titleMedium,
                color = if (favored) Color(0xFFF0A020) else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "${topic.replies}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            topic.parentName?.let {
                Text(
                    text = "合集·$it",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
            Text(
                text = topic.displayAuthor.ifBlank { "未知" },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = formatTime(topic.lastpost),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            // 状态角标（4.11）：锁定/隐藏/审核/举报/编辑/合集入口/版面入口/精华
            topic.statusBadges.forEach { badge ->
                Text(
                    text = badge.label,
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

private val TIME_FMT = DateTimeFormatter.ofPattern("HH:mm")
private val DATE_FMT = DateTimeFormatter.ofPattern("MM-dd")

/** 今天只显示时分，今年显示月日，跨年带年份（列表里时间只是参考，不追求精确到秒）。 */
private fun formatTime(epochSeconds: Long): String {
    if (epochSeconds <= 0) return ""
    val zone = ZoneId.systemDefault()
    val time = Instant.ofEpochSecond(epochSeconds).atZone(zone)
    val today = LocalDate.now(zone)
    return when {
        time.toLocalDate() == today -> time.format(TIME_FMT)
        time.year == today.year -> time.format(DATE_FMT)
        else -> time.format(DateTimeFormatter.ofPattern("yyyy-MM-dd"))
    }
}
