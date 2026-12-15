package com.nga.next.routes

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.ui.components.SelfAvatar
import com.nga.next.viewmodel.ForumFavorUiState
import com.nga.next.viewmodel.ForumFavorViewModel
import com.nga.next.viewmodel.ForumIndexUiState
import com.nga.next.viewmodel.ForumIndexViewModel
import com.nga.webapi.model.FavorForum
import com.nga.webapi.model.ForumEntry
import com.nga.webapi.model.ForumGroup
import com.nga.webapi.model.ForumSubGroup

/**
 * 社区页：版面索引（D21，`nuke.php?__lib=nga_index&__act=get_all_forums`）+ 收藏版面。
 *
 * 结构照旧 App `fragment_main_community.xml`（15.1）：
 * 顶栏（左头像、右搜索/收藏/更多）→ `TabLayout` 一格「收藏版面」+ 每个 `ForumGroup` 一格 → 内容。
 * 组内沿用三层铺法：子组名（灰色小字）→ 版面 chip；合集条目带 `stid`，点进去照样走
 * [Screen.TopicList]，只是 `fid` 可能没有（传 0）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForumIndexScreen(
    container: AppContainer,
    modifier: Modifier = Modifier,
    onOpenForum: (Long, Long?) -> Unit,
    onAccount: () -> Unit,
    /** 11.x 搜索入口（旧 App 放在 toolbar 菜单里，不占 tab）。 */
    onSearch: () -> Unit = {},
    /** 10.1/10.2 收藏夹入口。 */
    onFavorites: () -> Unit = {},
    /** 8.12 / 10.8 关注与关注动态入口。 */
    onFollows: () -> Unit = {},
    /** 9.1–9.4 提醒消息入口。 */
    onNotices: () -> Unit = {},
    /** 9.5–9.7 私信入口。 */
    onMessages: () -> Unit = {},
    /** 15.2 左上角头像：点自己进用户中心（替代旧 App 那个只 finish() 的返回键）。 */
    onOpenSelf: (Long) -> Unit = {},
) {
    val vm: ForumIndexViewModel = viewModel {
        ForumIndexViewModel(container.forumIndexRepository)
    }
    val state by vm.uiState.collectAsStateWithLifecycle()
    // 收藏版面 tab 的数据源是 3.4/10.7 的 forum_favor2，和版面索引各走各的
    val favorVm: ForumFavorViewModel = viewModel(key = "forum-favor") {
        ForumFavorViewModel { container.forumApi.favorList() }
    }
    val favorState by favorVm.uiState.collectAsStateWithLifecycle()
    var showMore by remember { mutableStateOf(false) }
    var tabIndex by remember { mutableIntStateOf(0) }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                // 旧 App 首屏那个返回键点了只 finish()，这里换成当前账号头像（15.2）
                navigationIcon = {
                    SelfAvatar(
                        container = container,
                        onOpenSelf = onOpenSelf,
                        onNeedLogin = onAccount,
                    )
                },
                title = { Text("社区") },
                actions = {
                    TextButton(onClick = onSearch) { Text("搜索") }
                    TextButton(onClick = onFavorites) { Text("收藏") }
                    // 提醒/私信/关注/刷新收进「更多」：440dp 宽度下三个以上文字按钮会和标题挤在一起
                    Box {
                        TextButton(onClick = { showMore = true }) { Text("更多") }
                        DropdownMenu(expanded = showMore, onDismissRequest = { showMore = false }) {
                            DropdownMenuItem(
                                text = { Text("刷新") },
                                onClick = {
                                    showMore = false
                                    vm.refresh()
                                    favorVm.load()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("提醒") },
                                onClick = {
                                    showMore = false
                                    onNotices()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("私信") },
                                onClick = {
                                    showMore = false
                                    onMessages()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("关注") },
                                onClick = {
                                    showMore = false
                                    onFollows()
                                },
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        when (val s = state) {
            ForumIndexUiState.Loading -> Column(
                modifier = Modifier.padding(padding).fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) { CircularProgressIndicator() }

            is ForumIndexUiState.Error -> Column(
                modifier = Modifier.padding(padding).fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(s.message, color = MaterialTheme.colorScheme.error)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextButton(onClick = { vm.refresh() }) { Text("重试") }
                    if (s.needLogin) TextButton(onClick = onAccount) { Text("去登录") }
                }
            }

            is ForumIndexUiState.Success -> {
                val groups = s.groups
                // 索引刷新后分组数可能变少，选中项要夹回合法区间
                val selected = tabIndex.coerceIn(0, groups.size)
                Column(modifier = Modifier.padding(padding).fillMaxSize()) {
                    ScrollableTabRow(
                        selectedTabIndex = selected,
                        edgePadding = 12.dp,
                        divider = {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                            )
                        },
                    ) {
                        Tab(
                            selected = selected == 0,
                            onClick = { tabIndex = 0 },
                            text = { Text("收藏版面") },
                        )
                        groups.forEachIndexed { index, group ->
                            Tab(
                                selected = selected == index + 1,
                                onClick = { tabIndex = index + 1 },
                                text = { Text(group.name, maxLines = 1) },
                            )
                        }
                    }
                    if (selected == 0) {
                        ForumFavorPanel(
                            state = favorState,
                            onOpenForum = onOpenForum,
                            onRetry = { favorVm.load() },
                            onNeedLogin = onAccount,
                        )
                    } else {
                        ForumGroupList(group = groups[selected - 1], onOpenForum = onOpenForum)
                    }
                }
            }
        }
    }
}

/** 单个分组的分页内容：子组名 + 版面 chip 网格。 */
@Composable
private fun ForumGroupList(
    group: ForumGroup,
    modifier: Modifier = Modifier,
    onOpenForum: (Long, Long?) -> Unit,
) {
    val total = group.subGroups.sumOf { it.forums.size }
    LazyColumn(modifier = modifier.fillMaxSize()) {
        group.subGroups.forEachIndexed { index, sub ->
            item(key = "s$index") { SubGroupBlock(sub = sub, onOpenForum = onOpenForum) }
        }
        item {
            Text(
                text = "${group.name} · $total 个版面",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(16.dp),
            )
        }
    }
}

/** 「收藏版面」tab（旧 App `MainFavorForumFragment`）：一行一个版面，只展示不分组。 */
@Composable
private fun ForumFavorPanel(
    state: ForumFavorUiState,
    onOpenForum: (Long, Long?) -> Unit,
    onRetry: () -> Unit,
    onNeedLogin: () -> Unit,
) {
    when (state) {
        ForumFavorUiState.Loading -> Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) { CircularProgressIndicator() }

        is ForumFavorUiState.Error -> Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(state.message, color = MaterialTheme.colorScheme.error)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(onClick = onRetry) { Text("重试") }
                if (state.needLogin) TextButton(onClick = onNeedLogin) { Text("去登录") }
            }
        }

        is ForumFavorUiState.Ready -> if (state.forums.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("还没有收藏版面")
                Text(
                    text = "在版面页点「☆ 本版」，收藏的版面会出现在这里",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = onRetry) { Text("刷新") }
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                state.forums.forEach { forum ->
                    item(key = "${forum.fid}-${forum.id}") {
                        ForumFavorRow(forum = forum, onOpenForum = onOpenForum)
                    }
                }
                item {
                    Text(
                        text = "共 ${state.forums.size} 个收藏版面",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ForumFavorRow(forum: FavorForum, onOpenForum: (Long, Long?) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpenForum(forum.fid, null) }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = forum.name.ifBlank { "未知版面" },
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (forum.isCollection) {
            Text(
                text = "合集",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubGroupBlock(sub: ForumSubGroup, onOpenForum: (Long, Long?) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        if (sub.name.isNotBlank()) {
            Text(
                text = sub.name,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            sub.forums.forEach { entry -> ForumChip(entry = entry, onOpenForum = onOpenForum) }
        }
    }
}

@Composable
private fun ForumChip(entry: ForumEntry, onOpenForum: (Long, Long?) -> Unit) {
    val isCollection = entry.isCollection
    val background = if (isCollection) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    Row(
        modifier = Modifier
            .widthIn(max = 220.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(background)
            .clickable { onOpenForum(entry.fid ?: 0L, entry.stid) }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isCollection) {
            Text(
                text = "合集 ",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f),
            )
        }
        Text(
            text = entry.name.ifBlank { entry.nameS ?: "未知版面" },
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
