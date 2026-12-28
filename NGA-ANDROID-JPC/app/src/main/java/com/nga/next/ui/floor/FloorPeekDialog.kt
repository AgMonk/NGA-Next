package com.nga.next.ui.floor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nga.next.ui.bbcode.BbCodeContext
import com.nga.next.ui.bbcode.BbCodeContent
import com.nga.next.ui.bbcode.ReplyTemplate
import com.nga.next.ui.bbcode.markdownCompatEnabled
import com.nga.next.ui.bbcode.parseBbCode
import com.nga.next.ui.image.LocalAttachBase
import com.nga.next.viewmodel.ReplyPeekBlock
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 需求 2：`[pid]` 链式速览的单块渲染（原 `ReplyPeekDialog` 内部块，抽出供独立路由页面复用；
 * 不再包 `AlertDialog`）。
 *
 * 状态展示：
 *  - 加载中：「加载中…」；
 *  - 错误：5.21 invisibleReason 标题 / 正文 / 提示 + 重试按钮；
 *  - 成功：作者 / 组名 / 时间 / 可点 `pid X` / 小号「复制链接」/ 标题 / 横向分隔线 / 正文 `BbCodeContent`。
 */
@Composable
fun PeekBlockView(
    block: ReplyPeekBlock,
    highlighted: Boolean,
    context: BbCodeContext,
    onExpand: (aboveKey: Long, pid: Long) -> Unit,
    onRetry: (key: Long) -> Unit,
    onOpenPid: (tid: Long, pid: Long) -> Unit,
    onCopyLink: (pid: Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val post = block.post
    val author = floorAuthorName(post?.authorid ?: 0L, block.user?.username)
    Column(
        modifier = modifier
            .background(
                color = if (highlighted) MaterialTheme.colorScheme.primary.copy(alpha = 0.06f)
                else MaterialTheme.colorScheme.surface,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(6.dp),
            )
            .padding(horizontal = 2.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        when {
            block.loading -> Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp))
                Text(
                    text = "  加载中…",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            block.error != null -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val reason = block.reason
                if (reason != null) {
                    // 5.21：诊断出了原因就透出服务端原文（如「58:此回复被锁定」）
                    Text(
                        text = invisibleReasonTitle(reason),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Text(
                        text = invisibleReasonBody(reason, block.error),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    invisibleReasonHint(reason)?.let { hint ->
                        Text(
                            text = hint,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    Text(
                        text = block.error,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                TextButton(onClick = { onRetry(block.key) }) { Text("重试") }
            }

            post != null -> {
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
                        block.groupName?.takeIf { it.isNotBlank() }?.let { group ->
                            Text(
                                text = "[$group]",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Text(
                        text = formatPeekTime(post.postdate),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "pid ${post.pid}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable { onOpenPid(post.tid, post.pid) },
                    )
                    Text(
                        text = "复制链接",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.clickable { onCopyLink(post.pid) },
                    )
                }
                if (post.subject.isNotBlank()) {
                    Text(
                        text = post.subject,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                if (post.content.isBlank()) {
                    Text(
                        text = "（该回复没有正文）",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    val md = markdownCompatEnabled()
                    val ast = remember(post.content, md) {
                        parseBbCode(ReplyTemplate.normalize(post.content), md).children
                    }
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        CompositionLocalProvider(
                            LocalAttachBase provides block.attachBase,
                        ) {
                            BbCodeContent(
                                nodes = ast,
                                context = context.copy(
                                    attaches = post.attachs,
                                    onPidPlus = { pid -> onExpand(block.key, pid) },
                                    onOpenFloor = { pid, tid -> onOpenPid(tid ?: post.tid, pid) },
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}

private val PEEK_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

private fun formatPeekTime(epochSeconds: Long): String {
    if (epochSeconds <= 0) return ""
    return Instant.ofEpochSecond(epochSeconds).atZone(ZoneId.systemDefault()).format(PEEK_FMT)
}
