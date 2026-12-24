package com.nga.next.ui.user

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nga.next.ui.bbcode.BbCodeContext
import com.nga.next.ui.forum.TopicHitReplyBlock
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
        // 命中回复块抽到 `ui/forum/TopicHitReplyBlock.kt`，搜贴回复档与收藏夹楼层收藏共用同一实现。
        if (showReplyBlock) {
            TopicHitReplyBlock(topic = topic, onOpenReply = onOpenReply, bbCodeContext = bbCodeContext)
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
