package com.nga.next.ui.forum

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nga.next.data.BlockEntry
import com.nga.next.data.BlockMode
import com.nga.next.data.dropAfterHorizontally
import com.nga.next.data.favorForumKey
import com.nga.next.data.favorForumTarget
import com.nga.next.data.matchForum
import com.nga.next.data.moveItem
import com.nga.next.viewmodel.ForumFavorUiState
import com.nga.webapi.model.FavorForum

/**
 * 社区页第一个 tab「收藏版面」内容（旧 App `MainFavorForumFragment`，
 * 布局 `fragment_main_community_favor_forum.xml`）。
 *
 * 数据源是 3.4/10.7 的 `forum_favor2`：服务端按「数组的数组」返回分组，VM 侧按 `index`
 * 排序后铺平——旧 App 也只展示一层、不显分组名。合集收藏在名称后拼「[合]」，点击时普通版面走
 * `fid`、合集走 `stid`（服务端合集收藏条目 `fid` 缺失，见 [favorForumTarget]）。三态 Loading / Error / Ready；空列表走引导文案，不当错误。
 *
 * 布局：2026-12-15 验收口径起与「版面分组」共用 3 列网格（`ForumEntryCell`，图标在上、
 * 名称在下、两行截断），底部通栏给出收藏总数。
 *
 * 14：标题行挂「排序」入口，点开拖拽排序弹窗（长按卡片拖动，竖屏 3 列网格），松手即把最终
 * 顺序交 VM 写回本地顺序存储；弹窗内保留「重置默认顺序」与「完成」。弹窗内不套屏蔽规则折叠态，
 * 按收藏列表原貌排。
 */
@Composable
fun ForumFavorPanel(
    state: ForumFavorUiState,
    onOpenForum: (Long, Long?, String) -> Unit,
    onRetry: () -> Unit,
    onNeedLogin: () -> Unit,
    /** B2.7 本地屏蔽规则；命中隐藏方式的收藏版面不出现在网格里。 */
    rules: List<BlockEntry> = emptyList(),
    /** 14 本地排序：拖拽移动（按当前列表索引 from → to），松手后即时持久化。 */
    onMoveForum: (fromIndex: Int, toIndex: Int) -> Unit = { _, _ -> },
    /** 14 本地排序：恢复服务端默认顺序。 */
    onResetOrder: () -> Unit = {},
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
                // 未登录是确定态：只引导去登录页，不给无意义的「重试」
                if (state.needLogin) {
                    TextButton(onClick = onNeedLogin) { Text("去登录") }
                } else {
                    TextButton(onClick = onRetry) { Text("重试") }
                }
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
            var rankingOpen by remember { mutableStateOf(false) }
            Column(modifier = Modifier.fillMaxSize()) {
                // 14：标题行 + 排序入口；拖拽弹窗改动即时持久化，关闭后网格按新顺序呈现。
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "收藏版面",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    TextButton(onClick = { rankingOpen = true }) { Text("排序") }
                }
                // 2026-12-15 验收口径：收藏版面与「版面分组」用同一套 3 列网格（图标在上、名称在下），
                // 不再是一行一个版面的竖排列表。
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.weight(1f),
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
                                onClick = {
                                    val target = favorForumTarget(forum)
                                    onOpenForum(target.fid, target.stid, forum.name)
                                },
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

            if (rankingOpen) {
                FavorForumOrderDialog(
                    forums = state.forums,
                    onMoveForum = onMoveForum,
                    onResetOrder = onResetOrder,
                    onDismiss = { rankingOpen = false },
                )
            }
        }
    }
}

/**
 * 14 拖拽排序弹窗：竖屏 3 列网格展示收藏版面，长按卡片进入拖拽，拖动过程中被拖卡片弱化、
 * 落点槽位高亮，松手把最终顺序交 VM 写回本地存储；底部「重置默认顺序」回到服务端排列，
 * 「完成」关闭弹窗。弹窗内列表直接复用当前 `state.forums`，关闭后网格与之一致。
 */
@Composable
private fun FavorForumOrderDialog(
    forums: List<FavorForum>,
    onMoveForum: (fromIndex: Int, toIndex: Int) -> Unit,
    onResetOrder: () -> Unit,
    onDismiss: () -> Unit,
) {
    // 弹窗内的工作副本：拖拽中实时预览顺序；原始 `forums` 用于提交时换算起止索引。
    var working by remember(forums) { mutableStateOf(forums) }
    var draggingKey by remember { mutableStateOf<String?>(null) }
    var startIndex by remember { mutableIntStateOf(-1) }
    var hoverIndex by remember { mutableIntStateOf(-1) }
    var cardBounds by remember { mutableStateOf(mapOf<String, Rect>()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("排序收藏版面") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "长按卡片拖动调整顺序，松手后保存",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.heightIn(max = 360.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(
                        items = working,
                        key = { forum -> "${forum.fid}-${forum.id}" },
                    ) { forum ->
                        val key = favorForumKey(forum)
                        val index = working.indexOfFirst { favorForumKey(it) == key }
                        val isDragging = draggingKey == key
                        val isHoverTarget = hoverIndex == index && !isDragging
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .then(
                                    if (isHoverTarget) {
                                        Modifier.background(
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                                        )
                                    } else {
                                        Modifier
                                    },
                                )
                                .then(if (isDragging) Modifier.alpha(0.6f) else Modifier)
                                .onGloballyPositioned { coords ->
                                    cardBounds = cardBounds + (key to coords.boundsInRoot())
                                }
                                .pointerInput(key) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            startIndex = working.indexOfFirst { favorForumKey(it) == key }
                                            draggingKey = key
                                        },
                                        onDrag = { change, _ ->
                                            val origin = cardBounds[key]?.topLeft
                                            val pointer = origin?.let {
                                                Offset(it.x + change.position.x, it.y + change.position.y)
                                            } ?: return@detectDragGesturesAfterLongPress
                                            val anchor = cardBounds.entries.firstOrNull { (k, rect) ->
                                                k != key && rect.contains(pointer)
                                            }
                                            if (anchor != null) {
                                                val anchorIndex = working.indexOfFirst {
                                                    favorForumKey(it) == anchor.key
                                                }
                                                if (anchorIndex >= 0) {
                                                    val after = dropAfterHorizontally(
                                                        pointer.x,
                                                        anchor.value.left,
                                                        anchor.value.right,
                                                    )
                                                    val fromIndex = working.indexOfFirst {
                                                        favorForumKey(it) == key
                                                    }
                                                    var target = if (after) anchorIndex + 1 else anchorIndex
                                                    target = target.coerceIn(0, working.lastIndex)
                                                    val next = moveItem(working, fromIndex, target)
                                                    if (next != working) {
                                                        working = next
                                                        hoverIndex = working.indexOfFirst {
                                                            favorForumKey(it) == key
                                                        }
                                                    }
                                                }
                                            }
                                        },
                                        onDragEnd = {
                                            val from = startIndex
                                            val to = working.indexOfFirst {
                                                favorForumKey(it) == draggingKey
                                            }
                                            if (from in forums.indices &&
                                                to in forums.indices &&
                                                from != to
                                            ) {
                                                onMoveForum(from, to)
                                            }
                                            draggingKey = null
                                            startIndex = -1
                                            hoverIndex = -1
                                        },
                                        onDragCancel = {
                                            draggingKey = null
                                            startIndex = -1
                                            hoverIndex = -1
                                            working = forums
                                        },
                                    )
                                },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            ForumEntryCell(
                                fid = forum.fid,
                                name = forum.name,
                                isCollection = forum.isCollection,
                                onClick = {},
                            )
                            Text(
                                text = "⋮⋮",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("完成") } },
        dismissButton = { TextButton(onClick = onResetOrder) { Text("重置默认顺序") } },
    )
}
