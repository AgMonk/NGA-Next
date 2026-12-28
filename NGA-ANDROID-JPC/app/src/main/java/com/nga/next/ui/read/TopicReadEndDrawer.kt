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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nga.next.ui.bbcode.BbCodeLite
import com.nga.webapi.model.NgaUser
import com.nga.webapi.model.TopicPost

/**
 * 主题正文页右侧抽屉（对齐 nga-kot `activity_reply_list.xml` 里 `layout_gravity=end`、
 * 宽 280dp 的书签抽屉）。
 *
 * 旧 App 抽屉 = 标题「主题书签」+ 删除图标（清空书签）+ 书签楼层列表（点条目跳楼层）。
 * 本项目**没有 topic_bookmark 本地表**（约束：不建表、不改 database 包），所以：
 * - 「本页楼层速览」：直接渲染当前页返回的楼层（作者 + 正文摘要），点条目滚到该楼层；
 *   跨页楼层仍走正文链接既有的单楼速览（独立路由页 `ReplyPeekScreen`），这里不重复拉接口。
 * - 「主题收藏夹」入口：打开现有收藏选夹弹窗（`FavoritePickerDialog`），收藏本帖。
 *
 * 未落地缺口（下一轮做）：**楼层书签**需要本地表持久化「tid → 收藏的楼层号/pid」，
 * 抽屉里的书签列表、清空书签图标都依赖这张表；本轮不建表、不碰 database，故暂不落地。
 *
 * 抽屉形态：`AnimatedVisibility` + 半透明遮罩（M3 `ModalNavigationDrawer` 默认从左滑出，
 * 右侧抽屉用遮罩 + 滑入更直接，避免套一层方向参数）。
 */
@Composable
fun TopicReadEndDrawer(
    /** 抽屉是否展开。 */
    open: Boolean,
    /** 当前页可见楼层（不含审核占位槽位）。 */
    posts: List<TopicPost>,
    /** 作者 uid → 用户资料（`TopicReadUiState.users`）。 */
    users: Map<Long, NgaUser>,
    /** 点楼层条目：滚到该楼层（本页内滚动；跨页由宿主走速览/跳转）。 */
    onOpenFloor: (Long) -> Unit,
    /** 点「收藏夹」：打开现有收藏选夹弹窗（收藏本帖）。 */
    onOpenFavorite: () -> Unit,
    /** B4.3 点「查找」：打开页内查找条（关抽屉由本组件负责）。 */
    onSearch: () -> Unit = {},
    /** 点遮罩 / 条目后关闭抽屉。 */
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.fillMaxSize()) {
        // 半透明遮罩：点遮罩关闭抽屉（旧 App 抽屉外区域不拦截阅读，这里同口径）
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
                        // 旧 App 右上角是「清空书签」删除图标；书签列表尚未落地（见文件头注释），
                        // 这里用「收藏夹」入口顶替：打开现有收藏选夹弹窗收藏本帖。
                        TextButton(onClick = onOpenFavorite) { Text("收藏夹") }
                        // B4.3 页内查找：长帖在本页内找关键词，比分页翻找快得多
                        TextButton(onClick = { onSearch(); onDismiss() }) { Text("查找") }
                    }
                    HorizontalDivider()
                    Text(
                        text = "本页楼层速览",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 16.dp, top = 10.dp, bottom = 4.dp),
                    )
                    if (posts.isEmpty()) {
                        Text(
                            text = "本页没有可速览的楼层",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    } else {
                        LazyColumn(modifier = Modifier.fillMaxWidth()) {
                            items(posts, key = { it.pid.takeIf { p -> p != 0L } ?: it.lou.toLong() }) { post ->
                                DrawerFloorRow(
                                    post = post,
                                    author = users[post.authorid]?.username
                                        ?.takeIf { it.isNotBlank() }
                                        ?: "UID:${post.authorid}",
                                    onClick = {
                                        onOpenFloor(post.pid)
                                        onDismiss()
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 抽屉里的一行楼层：楼层号 + 作者 + 正文摘要（BBCode 走轻量渲染，截断两行）。 */
@Composable
private fun DrawerFloorRow(
    post: TopicPost,
    author: String,
    onClick: () -> Unit,
) {
    val preview = remember(post.content) {
        BbCodeLite.render(post.content).text.trim().ifBlank { "（本楼没有正文）" }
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
                    text = formatDrawerFloor(post.lou),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = author,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = preview,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
    HorizontalDivider()
}

/** 楼层号：主楼固定「楼主」，其余 `N楼`（与正文页 `formatFloor` 同口径）。 */
private fun formatDrawerFloor(lou: Int): String = if (lou == 0) "楼主" else "${lou}楼"
