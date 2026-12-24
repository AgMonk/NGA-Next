package com.nga.next.ui.forum

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import com.nga.next.ui.bbcode.BbCodeContent
import com.nga.next.ui.bbcode.BbCodeContext
import com.nga.next.ui.bbcode.ReplyTemplate
import com.nga.next.ui.bbcode.markdownCompatEnabled
import com.nga.next.ui.bbcode.parseBbCode
import com.nga.webapi.model.TopicSummary

/**
 * 主题行尾部的「命中回复块」（`TopicSummary.hitReply` / `__P`，回复搜索与楼层收藏共用）。
 *
 * - 用户「TA 的回复」列表、收藏夹里的楼层收藏行，以及搜索页搜贴「回复」档都复用本块；
 * - 头部一行 `回复 #pid` + 相对时间 + 「跳转到该回复」（宿主提供 [onOpenReply] 时）；
 * - 正文按完整 BBCode 渲染（`ReplyTemplate.normalize` + [BbCodeContent]），链接能力由 [bbCodeContext] 注入；
 * - `hitContent` 为空时不渲染（不占位造数据）。
 */
@Composable
internal fun TopicHitReplyBlock(
    topic: TopicSummary,
    onOpenReply: (Long) -> Unit = {},
    bbCodeContext: BbCodeContext = BbCodeContext.None,
) {
    val replyContent = topic.hitContent
    if (replyContent.isNullOrBlank()) return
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