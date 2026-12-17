package com.nga.next.ui.post

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nga.next.ui.bbcode.BbCodeContent
import com.nga.next.ui.bbcode.BbCodeContext
import com.nga.next.ui.bbcode.ReplyTemplate
import com.nga.next.ui.bbcode.markdownCompatEnabled
import com.nga.next.ui.bbcode.parseBbCode
import com.nga.next.ui.floor.floorAuthorName
import com.nga.next.ui.floor.floorShowsGroupAndReputation
import com.nga.next.ui.image.LocalAttachBase
import com.nga.next.viewmodel.QuickReplyKind
import com.nga.webapi.model.NgaUser
import com.nga.webapi.model.TopicPage
import com.nga.webapi.model.TopicPost
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 回复发布页顶栏「目标」按钮弹窗：查询并展示被回复 / 引用 / 评论的目标楼层内容。
 *
 * 只读渲染：作者、时间、楼层信息、标题与 BBCode 正文；加载失败可重试。
 */
@Composable
fun ReplyTargetDialog(
    kind: QuickReplyKind,
    pid: Long,
    loading: Boolean,
    post: TopicPost?,
    user: NgaUser?,
    groupName: String?,
    attachBase: String?,
    error: String?,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(replyTargetDialogTitle(kind)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                when {
                    loading -> Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp))
                        Text(
                            text = "  正在查询目标楼层…",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    error != null -> {
                        Text(
                            text = error,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        TextButton(onClick = onRetry) { Text("重试") }
                    }

                    post != null -> {
                        val author = floorAuthorName(post.authorid, user?.username)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = author,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            if (floorShowsGroupAndReputation(post.authorid)) {
                                groupName?.takeIf { it.isNotBlank() }?.let { group ->
                                    Text(
                                        text = "[$group]",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Text(
                                text = replyTargetFloorLabel(post),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = formatTargetTime(post.postdate),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (post.subject.isNotBlank()) {
                            Text(
                                text = post.subject,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                        )
                        if (post.content.isBlank()) {
                            Text(
                                text = "（该楼层没有正文）",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            val md = markdownCompatEnabled()
                            val ast = remember(post.content, md) {
                                parseBbCode(ReplyTemplate.normalize(post.content), md).children
                            }
                            SelectionContainer {
                                CompositionLocalProvider(LocalAttachBase provides attachBase) {
                                    BbCodeContent(
                                        nodes = ast,
                                        context = BbCodeContext.None.copy(attaches = post.attachs),
                                    )
                                }
                            }
                        }
                    }

                    else -> Text(
                        text = if (pid > 0L) "未找到 pid=$pid 的目标楼层" else "未找到目标楼层",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
}

/** 弹窗标题：按回复类型区分。 */
internal fun replyTargetDialogTitle(kind: QuickReplyKind): String = when (kind) {
    QuickReplyKind.REPLY -> "回复目标"
    QuickReplyKind.QUOTE -> "引用目标"
    QuickReplyKind.COMMENT -> "评论目标"
}

/**
 * 从一页数据中挑出被回复的目标楼层：
 * - [pid] > 0：按 pid 精确匹配；
 * - [pid] <= 0（主楼 / 右下角回复按钮）：取主楼（lou=0），缺主楼行时回退首楼。
 */
internal fun pickReplyTargetPost(page: TopicPage, pid: Long): TopicPost? =
    if (pid > 0L) {
        page.posts.firstOrNull { it.pid == pid }
    } else {
        page.posts.firstOrNull { it.lou == 0 } ?: page.posts.firstOrNull()
    }

/** 目标楼层角标：普通楼层显示 pid（单楼接口的 lou 恒为 0，不能当楼层号），主楼显示「主楼」。 */
internal fun replyTargetFloorLabel(post: TopicPost): String =
    if (post.pid > 0L) "pid ${post.pid}" else "主楼"

private val TARGET_TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

private fun formatTargetTime(epochSeconds: Long): String {
    if (epochSeconds <= 0) return ""
    return Instant.ofEpochSecond(epochSeconds).atZone(ZoneId.systemDefault()).format(TARGET_TIME_FMT)
}