package com.nga.next.ui.read

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathData
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nga.next.data.TopicBookmarkEntry
import com.nga.next.data.bookmarkSubtitleOf
import com.nga.next.data.bookmarkSummaryOf
import com.nga.next.data.bookmarkTitleOf
import com.nga.next.ui.bbcode.BbCodeLite
import com.nga.webapi.model.TopicPost

/**
 * 楼层书签抽屉（分包 B）：展示本地收藏的楼层列表，点条目回到对应楼层，
 * 行内删除 / 右上角清空；`currentPost` 非空时顶部出现「收藏当前楼层」入口。
 *
 * 视觉与 [TopicReadEndDrawer] 同口径：280dp 宽右侧面板 + 半透明遮罩 +
 * `AnimatedVisibility` 滑入滑出；本组件自带外壳，不改动既有 EndDrawer。
 *
 * 抽屉本身只发回调：清空是否二次确认由 VM / 宿主决定。
 *
 * @param open 抽屉是否展开
 * @param bookmarks 书签列表（按收藏时间倒序）
 * @param currentPost 宿主提供当前要收藏的楼层；null 时隐藏「加入当前楼层」按钮
 * @param onAdd 收藏当前楼层
 * @param onRemove 单条删除
 * @param onClear 清空全部书签（确认弹窗由宿主接）
 * @param onOpen 点条目：跳到对应楼层
 * @param onDismiss 点遮罩 / 跳楼层后关闭抽屉
 */
@Composable
fun TopicBookmarkDrawer(
    open: Boolean,
    bookmarks: List<TopicBookmarkEntry>,
    currentPost: TopicPost?,
    onAdd: (TopicPost) -> Unit,
    onRemove: (TopicBookmarkEntry) -> Unit,
    onClear: () -> Unit,
    onOpen: (TopicBookmarkEntry) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.fillMaxSize()) {
        // 半透明遮罩：点遮罩关闭抽屉
        AnimatedVisibility(visible = open, enter = fadeIn(), exit = fadeOut()) {
            Surface(
                color = Color.Black.copy(alpha = 0.32f),
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(onClick = onDismiss),
            ) {}
        }
        // 右侧面板：280dp 宽，从右滑入
        AnimatedVisibility(
            visible = open,
            enter = slideInHorizontally { it },
            exit = slideOutHorizontally { it },
            modifier = Modifier.align(Alignment.CenterEnd),
        ) {
            Surface(
                modifier = Modifier
                    .width(280.dp)
                    .fillMaxHeight(),
                tonalElevation = 2.dp,
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "主题书签",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = onClear,
                            enabled = bookmarks.isNotEmpty(),
                        ) { Text("清空") }
                    }
                    HorizontalDivider()

                    // 收藏当前楼层：宿主给得出当前楼层时才出现
                    if (currentPost != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onAdd(currentPost) }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "收藏当前楼层（${formatBookmarkFloor(currentPost.lou)}）",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        HorizontalDivider()
                    }

                    if (bookmarks.isEmpty()) {
                        Text(
                            text = "还没有收藏的楼层",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    } else {
                        LazyColumn(modifier = Modifier.fillMaxWidth()) {
                            items(
                                bookmarks,
                                key = { "${it.tid}:${it.pid}" },
                            ) { entry ->
                                BookmarkRow(
                                    entry = entry,
                                    onClick = {
                                        onOpen(entry)
                                        onDismiss()
                                    },
                                    onRemove = { onRemove(entry) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 抽屉里的一行书签：楼层号 + 标题 + 副标题（相对时间 / 页码 / 楼层）+ 两行摘要截断，行尾删除入口。 */
@Composable
private fun BookmarkRow(
    entry: TopicBookmarkEntry,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    val now = System.currentTimeMillis()
    val preview = remember(entry.summary) {
        BbCodeLite.render(bookmarkSummaryOf(entry.summary)).text.trim()
            .ifBlank { "（本楼没有正文）" }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = formatBookmarkFloor(entry.lou),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = bookmarkTitleOf(entry.title),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = bookmarkSubtitleOf(entry, now),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
            Text(
                text = preview,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        IconButton(onClick = onRemove) {
            Icon(BookmarkDeleteIcon, contentDescription = "删除该书签")
        }
    }
    HorizontalDivider()
}

/** 楼层号：主楼固定「楼主」，其余 `N楼`（与正文页 / EndDrawer 同口径）。 */
private fun formatBookmarkFloor(lou: Int): String = if (lou == 0) "楼主" else "${lou}楼"

/**
 * 行尾删除图标（Outlined.Delete，material-icons 矢量路径）。
 * 项目未引 `material-icons-extended`，缺的图标按 `NgaIcons` / 历史页的方式就地落一份。
 */
private val BookmarkDeleteIcon: ImageVector = ImageVector.Builder(
    name = "TopicBookmarkDelete",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    addPath(
        pathData = PathData {
            moveTo(6.0f, 19.0f)
            lineTo(19.0f, 19.0f)
            verticalLineTo(9.0f)
            horizontalLineTo(17.0f)
            verticalLineTo(19.0f)
            horizontalLineTo(8.0f)
            verticalLineTo(9.0f)
            horizontalLineTo(6.0f)
            close()
            moveTo(9.0f, 4.0f)
            lineTo(8.0f, 6.0f)
            horizontalLineTo(5.0f)
            verticalLineTo(8.0f)
            horizontalLineTo(19.0f)
            verticalLineTo(6.0f)
            horizontalLineTo(16.0f)
            lineTo(15.0f, 4.0f)
            close()
        },
        pathFillType = PathFillType.NonZero,
        fill = SolidColor(Color.Black),
    )
}.build()
