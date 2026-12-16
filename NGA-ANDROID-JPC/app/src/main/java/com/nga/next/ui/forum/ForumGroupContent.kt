package com.nga.next.ui.forum

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nga.next.data.BlockEntry
import com.nga.next.data.BlockMode
import com.nga.next.data.matchForum
import com.nga.webapi.model.ForumGroup
import com.nga.webapi.model.ForumSubGroup

/**
 * 社区页一级 tab 里「某个 ForumGroup」分页的内容（旧 App `MainForumEntryGroupFragment`，
 * 布局 `fragment_main_community_forum_entry_group.xml`）。
 *
 * 对齐基准：nga-kot 该 Fragment 是一个竖直列表（外层 RecyclerView），列表里每块子组一个
 * `GridLayoutManager` **spanCount=3** 的内层网格（`item_forum_sub_group.xml` +
 * `item_forum_entry.xml`：TextView + drawableTopCompat + gravity=center + maxLines=2）。
 * 本端网格列数同样取 3，每格竖排「图标在上、名称在下」，名称居中、两行截断；合集条目带
 * `stid`，名称后直接拼「[合]」，点击进主题列表，`fid` 缺失传 0（合集语义只认 `stid`）。
 *
 * 有意偏离（D35）：nga-kot 这一层是「竖直列表里堆叠多个子组块」，**没有**二级 TabLayout；
 * 本端把每个子组块提升为一行二级 tab（`TabRow` / `ScrollableTabRow`），tab 页用
 * `HorizontalPager` 承载，切换后只显示该子组的入口网格。理由：分组内子组较多时，整组竖直
 * 滚动过长、命中目标要滑很久；二级 tab + 横向翻页能更快定位到目标子组。
 *
 * 分支：子组数 > 1 才挂二级 tab（2 个用 `TabRow` 均分，≥3 个用 `ScrollableTabRow`）；
 * 子组数 = 1 时不显示死 tab，直接渲染唯一子组网格；子组为空时给空态文案、不进 pager 分支，
 * 不会出现 `pageCount = 0`。二级选中态随一级分组 [ForumGroup.id] 变化自动复位到 0。
 *
 * 复位纪元 [groupEpoch]：一级 tab 切换（含切回收藏版面）时由宿主递增；纪元或分组 id 变化时，
 * 二级选中态与 pager 一起强制复位到子组 0，不保留上次停留的子组。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForumGroupList(
    group: ForumGroup,
    modifier: Modifier = Modifier,
    onOpenForum: (Long, Long?, String) -> Unit,
    /** B2.7 本地屏蔽规则；命中隐藏方式的版面不出现在网格里。 */
    rules: List<BlockEntry> = emptyList(),
    /** 15 重置纪元：变化即把二级选中态复位到子组 0。 */
    groupEpoch: Int = 0,
) {
    val subs = group.subGroups

    if (subs.isEmpty()) {
        Column(
            modifier = modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "该分组暂无版面",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    // 单子组：二级 tab 是死控件，直接渲染唯一子组的网格。
    if (subs.size == 1) {
        SubGroupGrid(
            sub = subs[0],
            groupName = group.name,
            total = group.forumCount,
            modifier = modifier,
            onOpenForum = onOpenForum,
            rules = rules,
        )
        return
    }

    // 二级 tab 选中态：group.id 与 groupEpoch 都是 remember 输入——换一级分组或复位纪元变化时
    // 丢弃保存态、回到子组 0；分组数变少则夹回合法区间。
    val selectedTab = rememberSaveable(group.id, groupEpoch) { mutableIntStateOf(0) }
    val safeIndex = clampTabIndex(selectedTab.intValue, subs.size)
    val pagerState = rememberPagerState(initialPage = safeIndex, pageCount = { subs.size })

    // 上一次的分组 id / 纪元，驱动复位判定（口径见 [shouldResetSecondary]）。
    var resetAnchor by remember { mutableStateOf(group.id to groupEpoch) }

    // 一级分组切换 / 纪元复位：二级选中态与 pager 一起归位到子组 0。
    // pagerState 跨一级切换保留（remember 不随 group 重建），必须显式 scrollToPage(0)，
    // 否则 pager 还留在旧组的页，与复位后的高亮错位。
    LaunchedEffect(group.id, groupEpoch) {
        if (shouldResetSecondary(group.id, groupEpoch, resetAnchor.first, resetAnchor.second)) {
            selectedTab.intValue = 0
            pagerState.scrollToPage(0)
        }
        resetAnchor = group.id to groupEpoch
    }

    // 滑动翻页 → 回写高亮；点 tab → 直接 snap 到目标页：非相邻也直达，不用动画，
    // 避免动画途中 currentPage 经过中间页被回写、反过来打断跳转（沿用 UserScreen /
    // MessagesScreen 的 snap 写法）。
    LaunchedEffect(pagerState.currentPage) { selectedTab.intValue = pagerState.currentPage }
    LaunchedEffect(selectedTab.intValue) {
        if (pagerState.currentPage != selectedTab.intValue) {
            pagerState.scrollToPage(selectedTab.intValue)
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // ≤4 个子组用均分 TabRow：真机 1440×3120 上「历史背景 资料整理」这类长名在
        // ScrollableTabRow 里会被屏幕右缘从词中间切断，看起来像渲染坏了；均分 + 单行省略
        // 至少是「历史背景 资料…」这种可读的截断。子组更多才退回可横向滚动的版本。
        if (subs.size <= 4) {
            TabRow(selectedTabIndex = safeIndex) {
                subs.forEachIndexed { index, sub ->
                    Tab(
                        selected = safeIndex == index,
                        onClick = { selectedTab.intValue = index },
                        text = {
                            Text(
                                sub.name.ifBlank { "子组 ${index + 1}" },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }
        } else {
            ScrollableTabRow(
                selectedTabIndex = safeIndex,
                edgePadding = 12.dp,
            ) {
                subs.forEachIndexed { index, sub ->
                    Tab(
                        selected = safeIndex == index,
                        onClick = { selectedTab.intValue = index },
                        text = {
                            Text(
                                sub.name.ifBlank { "子组 ${index + 1}" },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }
        }

        HorizontalPager(state = pagerState, modifier = Modifier.weight(1f)) { page ->
            SubGroupGrid(
                sub = subs[page],
                groupName = group.name,
                total = group.forumCount,
                onOpenForum = onOpenForum,
                rules = rules,
            )
        }
    }
}

/**
 * 单个子组的入口网格：3 列（列数与 nga-kot `spanCount=3` 一致），底部通栏 footer 保留
 * 组名与版面总量；子组内无入口时给空态文案，不留空白格。
 */
@Composable
private fun SubGroupGrid(
    sub: ForumSubGroup,
    groupName: String,
    total: Int,
    modifier: Modifier = Modifier,
    onOpenForum: (Long, Long?, String) -> Unit,
    rules: List<BlockEntry> = emptyList(),
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (sub.forums.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    text = "该分组暂无版面",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                )
            }
        } else {
            items(
                items = sub.forums,
                // key 用 fid/stid + name 组成稳定 key，避免切二级 tab 后复用错位。
                key = { entry -> "${entry.fid ?: 0L}:${entry.stid ?: 0L}:${entry.name}" },
            ) { entry ->
                val displayName = entry.name.ifBlank { entry.nameS ?: "未知版面" }
                val hit = rules.matchForum(entry.fid, entry.stid, displayName)
                when (hit?.mode) {
                    // 完全隐藏：条目不渲染
                    BlockMode.HIDE -> Unit
                    // 折叠灰显：置灰、不可点
                    BlockMode.COLLAPSE -> ForumEntryCell(
                        fid = entry.fid,
                        name = displayName,
                        isCollection = entry.isCollection,
                        onClick = {},
                        dimmed = true,
                    )
                    // 只显示提示条：占位格，告知已屏蔽
                    BlockMode.BANNER -> BlockedForumCell(name = displayName)
                    // 未命中：正常入口
                    null -> ForumEntryCell(
                        fid = entry.fid,
                        name = displayName,
                        isCollection = entry.isCollection,
                        onClick = { onOpenForum(entry.fid ?: 0L, entry.stid, displayName) },
                    )
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    text = "$groupName · $total 个版面",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }
        }
    }
}

/**
 * 入口格外观（图标在上、名称在下）已抽到 `ui/forum/ForumEntryCell.kt`，
 * 与「收藏版面」网格（`FavorForumContent`）共用同一套尺寸与截断规则。
 */

/** 被屏蔽版面（只显示提示条方式）的占位格：见 [BlockedForumCell]（与收藏版面网格共用）。 */
