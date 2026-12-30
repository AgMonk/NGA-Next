package com.nga.next.routes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.data.DefaultUserRepository
import com.nga.next.ui.bbcode.BbCodeContext
import com.nga.next.ui.common.NgaSectionTopBar
import com.nga.next.ui.common.PagerRow
import com.nga.next.ui.components.NgaIcons
import com.nga.next.ui.forum.TopicHitReplyBlock
import com.nga.next.ui.forum.TopicRow
import com.nga.next.viewmodel.UserPostListViewModel
import com.nga.next.viewmodel.UserPostTab
import com.nga.webapi.api.UserApi
import kotlinx.coroutines.launch

/**
 * TA 的主题 / 回复（8.9 / 8.17）——**独立列表页**。
 *
 * 2026-12-15 用户口径：「不要在用户中心查用户发布的主题/回复，用专门路由查询」。
 * 列表从用户中心基础信息页搬到本页后，用户中心只留两个入口（点进来带各自的 [initialTab]），
 * 好处有两个：① 用户中心只打 `ucp` 概要，不再被列表请求占限流窗口；
 * ② 列表有了自己的页面，翻页 / 切 tab / 错误重试都不必和概要共享一个状态机。
 *
 * 结构参照同目录的列表页（[UserFavorScreen] / [FollowScreen]）：
 * 顶栏用 [NgaSectionTopBar]（左箭头返回 + 标题按 tab 变），下面 TabRow + 显式翻页列表；
 * 行渲染直接复用主题列表 / 搜索页那一个 [TopicRow]（同一个 `TopicSummary` 行模型 + 斑马色 +
 * 「合集·xxx」角标 + 状态角标 + 超一个月时间高亮），命中回复块（`__P`）走 [TopicHitReplyBlock]
 * 作 [TopicRow] 的 footer（与搜索页回复档同款）；不另写一套简化行。
 *
 * 数据侧同构依据（2026-12-30 只读实测，5 个端点同信封 `__CU/__GLOBAL/__ROWS/__T/__T__ROWS/
 * __T__ROWS_PAGE/__R__ROWS_PAGE/__F`，行是同一个对象，只多不少地缺可选字段）：
 * `thread.php?authorid=` / `searchpost=1&authorid=`（本页）与 `thread.php?fid=`（主题列表）、
 * `thread.php?key=`（搜贴）都反序列化成 [com.nga.webapi.model.TopicSummary]；authorid 行只是
 * 少 `icon` / `topic_misc_var` / `__TJ`（模型有默认值，字体位回落解 `topic_misc`），
 * `searchpost=1` 与搜贴回复档都带 `__P` 命中回复（字段同为 tid/pid/authorid/subject/content/
 * postdate/type，搜贴多 content_length）。所以展示层不该有第二套行组件。
 *
 * 依赖在 VM 工厂自建（AppContainer 未加字段，导航挂载由 HomeScreen 统一合并），
 * 与 [UserScreen] 里建 `UserViewModel` 的写法保持一致。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserPostListScreen(
    container: AppContainer,
    uid: Long,
    initialTab: UserPostTab = UserPostTab.TOPICS,
    onBack: () -> Unit,
    onOpenTopic: (Long) -> Unit = {},
    /** 「跳转到该回复」：带命中回复 pid 进正文定位（无该回调时退回打开主题首页）。 */
    onOpenTopicAtPid: (Long, Long) -> Unit = { tid, _ -> onOpenTopic(tid) },
    /** 命中回复正文里的 `[uid]` 链接跳用户中心。 */
    onOpenUser: (Long) -> Unit = {},
    /**
     * 7.17 限定版面号：null = 全站发言（TA 的主题 / 回复）；
     * 非空即「本版回复 / 本版主题 / 本版精华」入口，只查当前版面内的发言。
     */
    forumId: Long? = null,
    /** 与 [forumId] 合用时只查本版精华（「查看」菜单「本版精华」入口）。 */
    digest: Boolean = false,
) {
    val vm: UserPostListViewModel = viewModel(key = "user-post-$uid-${initialTab.name}-${forumId ?: 0}-$digest") {
        UserPostListViewModel(
            repo = DefaultUserRepository(UserApi(container.ngaClient)),
            uid = uid,
            initialTab = initialTab,
            forumId = forumId,
            digest = digest,
        )
    }
    val state by vm.uiState.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val bbCodeContext = remember(onOpenTopic, onOpenUser) {
        BbCodeContext(
            onOpenTopic = onOpenTopic,
            onOpenUser = onOpenUser,
        )
    }

    LaunchedEffect(uid, initialTab, forumId, digest) { vm.enter(uid, initialTab, forumId, digest) }

    val tabs = listOf(UserPostTab.TOPICS, UserPostTab.REPLIES)
    // 本版入口只看「当前版面内的回复」，不挂全站切换 tab（对齐 nga-kot UserSearchFragment 无 tab 形态）
    val scoped = forumId != null

    Scaffold(
        topBar = {
            NgaSectionTopBar(
                title = titleOf(state.tab, state.forumId, state.digest),
                onBack = onBack,
                actions = {
                    // 列表页唯一动作：重取当前 tab 的当前页（翻页/切 tab 之外的兜底刷新）
                    IconButton(onClick = { vm.retry() }) {
                        Icon(NgaIcons.Refresh, contentDescription = "刷新")
                    }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            if (!scoped) {
                TabRow(selectedTabIndex = state.tab.ordinal) {
                    tabs.forEach { tab ->
                        Tab(
                            selected = state.tab == tab,
                            onClick = {
                                if (state.tab != tab) {
                                    vm.switchTab(tab)
                                    // 换 tab 是整份替换，回到列表顶部
                                    scope.launch { listState.scrollToItem(0) }
                                }
                            },
                            text = { Text(labelOf(tab), maxLines = 1) },
                        )
                    }
                }
            }

            LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (state.loading) {
                    item {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) { CircularProgressIndicator() }
                    }
                }
                // 错误态：文案 + 重试（未登录时弱化红色，提示先去登录）
                state.error?.let { err ->
                    item {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = if (state.needLogin) "$err（请先登录）" else err,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (state.needLogin) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                                textAlign = TextAlign.Center,
                            )
                            TextButton(onClick = { vm.retry() }) { Text("重试") }
                        }
                    }
                }
                // 空态：只有「没有错误、不在加载」时才给，否则会和 spinner / 错误文案打架
                if (!state.loading && state.error == null && state.items.isEmpty()) {
                    item {
                        Text(
                            text = emptyTextOf(state.tab, state.forumId, state.digest),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                // 行本体复用主题列表 / 搜索页的 TopicRow：斑马色、状态角标、「合集·xxx」角标、
                // 作者｜最后回复者(回复数)、发帖/最后回复时间（超一个月高亮）、HTML 实体解码都在里面，
                // 所以这里不再自己铺 Box 底色、也不再走简化的 UserTopicRow。
                itemsIndexed(state.items, key = { _, it -> "${it.tid}-${it.hitPid ?: 0}" }) { index, topic ->
                    // 命中回复块（__P）仅「回复」视角展示；与搜索页回复档、楼层收藏共用 TopicHitReplyBlock
                    val hitReplyFooter: (@Composable () -> Unit)? =
                        if (state.tab == UserPostTab.REPLIES && topic.hitPid != null) {
                            {
                                TopicHitReplyBlock(
                                    topic = topic,
                                    onOpenReply = { pid -> onOpenTopicAtPid(topic.tid, pid) },
                                    bbCodeContext = bbCodeContext,
                                )
                            }
                        } else {
                            null
                        }
                    TopicRow(
                        topic = topic,
                        zebra = index % 2 == 1,
                        // 镜像行（quote_from > 0）进原帖，与主题列表行同一口径
                        onClick = { onOpenTopic(topic.openTid) },
                        footer = hitReplyFooter,
                    )
                    HorizontalDivider()
                }
                if (state.items.isNotEmpty()) {
                    item {
                        PagerRow(
                            page = state.page,
                            hasPrev = state.hasPrev,
                            hasNext = state.hasNext,
                            onPrev = {
                                vm.load(uid, state.tab, (state.page - 1).coerceAtLeast(1))
                                scope.launch { listState.scrollToItem(0) }
                            },
                            onNext = {
                                vm.load(uid, state.tab, state.page + 1)
                                scope.launch { listState.scrollToItem(0) }
                            },
                        )
                    }
                }
            }
        }
    }
}

/** 顶栏标题按 tab 区分，让「从哪个入口进来」一眼可辨；本版入口按回复 / 主题 / 精华命名。 */
private fun titleOf(tab: UserPostTab, forumId: Long?, digest: Boolean): String {
    if (forumId != null) {
        if (digest) return "本版精华"
        return if (tab == UserPostTab.TOPICS) "本版主题" else "本版回复"
    }
    return when (tab) {
        UserPostTab.TOPICS -> "TA的主题"
        UserPostTab.REPLIES -> "TA的回复"
    }
}

/** TabRow 文案（与用户中心入口文案对齐）。 */
private fun labelOf(tab: UserPostTab): String = when (tab) {
    UserPostTab.TOPICS -> "主题"
    UserPostTab.REPLIES -> "回复"
}

/** 空态文案按 tab 给，避免「该用户什么都发过」这种对口不到题的提示；本版入口换成本版口径。 */
private fun emptyTextOf(tab: UserPostTab, forumId: Long?, digest: Boolean): String = when {
    forumId != null && digest -> "该用户在本版还没有精华主题"
    forumId != null && tab == UserPostTab.TOPICS -> "该用户在本版还没有发布主题"
    forumId != null -> "该用户在本版还没有回复过主题"
    tab == UserPostTab.TOPICS -> "该用户还没有发布主题"
    else -> "该用户还没有回复过主题"
}