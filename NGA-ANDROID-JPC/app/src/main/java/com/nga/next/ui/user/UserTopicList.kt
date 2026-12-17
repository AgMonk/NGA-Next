package com.nga.next.ui.user

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nga.next.ui.bbcode.BbCodeContent
import com.nga.next.ui.bbcode.BbCodeContext
import com.nga.next.ui.bbcode.ReplyTemplate
import com.nga.next.ui.bbcode.markdownCompatEnabled
import com.nga.next.ui.bbcode.parseBbCode
import com.nga.next.ui.forum.topicTimeLabel
import com.nga.webapi.model.TopicSummary

/**
 * 用户主题 / 回复列表的行渲染（8.9 / 8.17）。
 *
 * 2026-12-15 用户口径：「不要在用户中心查用户发布的主题/回复，用专门路由查询」——
 * 列表搬进独立列表页 `routes/UserPostListScreen.kt` 后，本文件只留两件共用件：
 * 单行 [UserTopicRow] 与分页条 [PagerRow]（原用户中心里的 tab 条 `ListTabs` 随之删除）。
 */

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun UserTopicRow(
    topic: TopicSummary,
    onClick: () -> Unit,
    /** 回复视角：额外渲染 `__P` 命中回复块（回复 #pid、相对时间、跳转到该回复、BBCode 正文）。 */
    showReplyBlock: Boolean = false,
    onOpenReply: (Long) -> Unit = {},
    bbCodeContext: BbCodeContext = BbCodeContext.None,
    /** 可选长按（收藏夹楼层收藏复用本行时长按取消收藏）。 */
    onLongClick: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = topic.displaySubject.ifBlank { "(无标题)" },
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val author = topic.displayAuthor
            if (author.isNotBlank()) {
                Text(
                    text = author,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = "回复 ${topic.replies}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = formatTime(if (topic.lastpost > 0) topic.lastpost else topic.postdate),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val replyContent = topic.hitContent
        if (showReplyBlock && !replyContent.isNullOrBlank()) {
            val pid = topic.hitPid?.takeIf { it > 0 }
            val markdownCompat = markdownCompatEnabled()
            val nodes = remember(replyContent, markdownCompat) {
                parseBbCode(ReplyTemplate.normalize(replyContent), markdownCompat).children
            }
            val barColor = MaterialTheme.colorScheme.outlineVariant
            // 不要用 height(IntrinsicSize.Min) 撑左侧竖条：回复正文可能含 BoxWithConstraints /
            // HorizontalPager（表格、随机图块），在 LazyColumn 里查 intrinsic 会直接抛异常崩溃。
            // 改用 drawBehind 按实际测量高度画 2dp 竖条，无需 intrinsic 测量。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                    .drawBehind { drawRect(color = barColor, size = Size(2.dp.toPx(), size.height)) },
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(start = 10.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = if (pid != null) "回复 #$pid" else "回复",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val hitTime = topic.hitPostdate?.takeIf { it > 0 }
                        if (hitTime != null) {
                            Text(
                                text = topicTimeLabel(hitTime),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                            )
                        }
                        if (pid != null) {
                            Text(
                                text = "跳转到该回复",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.clickable { onOpenReply(pid) },
                            )
                        }
                    }
                    BbCodeContent(
                        nodes = nodes,
                        context = bbCodeContext.copy(
                            topicId = topic.tid,
                            postId = topic.hitPid ?: 0L,
                            onOpenFloor = { floorPid, otherTid ->
                                if (otherTid != null && otherTid > 0 && otherTid != topic.tid) {
                                    bbCodeContext.onOpenTopic?.invoke(otherTid)
                                } else {
                                    onOpenReply(floorPid)
                                }
                            },
                        ),
                    )
                }
            }
        }
    }
}

@Composable
internal fun PagerRow(
    page: Int,
    hasPrev: Boolean,
    hasNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        OutlinedButton(onClick = onPrev, enabled = hasPrev) { Text("上一页") }
        Text("第 $page 页", modifier = Modifier.padding(horizontal = 12.dp))
        OutlinedButton(onClick = onNext, enabled = hasNext) { Text("下一页") }
    }
}
