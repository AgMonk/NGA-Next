package com.nga.next.ui.forum

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nga.next.data.BlockEntry
import com.nga.next.data.BlockMode
import com.nga.next.data.matchForum
import com.nga.next.viewmodel.ForumFavorUiState

/**
 * 社区页第一个 tab「收藏版面」内容（旧 App `MainFavorForumFragment`，
 * 布局 `fragment_main_community_favor_forum.xml`）。
 *
 * 数据源是 3.4/10.7 的 `forum_favor2`：服务端按「数组的数组」返回分组，VM 侧按 `index`
 * 排序后铺平——旧 App 也只展示一层、不显分组名。合集收藏在名称后直接拼「[合]」，点击跳转以
 * `FavorForum.fid` 为准。三态 Loading / Error / Ready；空列表走引导文案，不当错误。
 *
 * 布局：2026-12-15 验收口径起与「版面分组」共用 3 列网格（`ForumEntryCell`，图标在上、
 * 名称在下、两行截断），底部通栏给出收藏总数；原先的一行一个版面竖排列表已移除。
 */
@Composable
fun ForumFavorPanel(
    state: ForumFavorUiState,
    onOpenForum: (Long, Long?, String) -> Unit,
    onRetry: () -> Unit,
    onNeedLogin: () -> Unit,
    /** B2.7 本地屏蔽规则；命中隐藏方式的收藏版面不出现在网格里。 */
    rules: List<BlockEntry> = emptyList(),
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
            // 2026-12-15 验收口径：收藏版面与「版面分组」用同一套 3 列网格（图标在上、名称在下），
            // 不再是一行一个版面的竖排列表。
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(
                    items = state.forums,
                    key = { forum -> "${forum.fid}-${forum.id}" },
                ) { forum ->
                    val hit = rules.matchForum(forum.fid, forum.id, forum.name)
                    when (hit?.mode) {
                        // 完全隐藏：条目不渲染
                        BlockMode.HIDE -> Unit
                        // 折叠灰显：置灰、不可点
                        BlockMode.COLLAPSE -> ForumEntryCell(
                            fid = forum.fid,
                            name = forum.name,
                            isCollection = forum.isCollection,
                            onClick = {},
                            dimmed = true,
                        )
                        // 只显示提示条：占位格，告知已屏蔽
                        BlockMode.BANNER -> BlockedForumCell(name = forum.name)
                        // 未命中：正常入口
                        null -> ForumEntryCell(
                            fid = forum.fid,
                            name = forum.name,
                            isCollection = forum.isCollection,
                            onClick = { onOpenForum(forum.fid, null, forum.name) },
                        )
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        text = "共 ${state.forums.size} 个收藏版面",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                }
            }
        }
    }
}