package com.nga.next.ui.floor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nga.next.ui.bbcode.BbCodeLite
import com.nga.next.viewmodel.ReplyPeekState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 5.8 单楼速览弹窗（旧 App 的 `PidPeekDialog`，web-vite 的「回复速览」）。
 *
 * 用途：正文里点到一个**不在当前页**（或属于别的主题）的 `[pid]` 时，不打断阅读、
 * 不翻页，直接把那一层弹出来看。数据来自 `read.php?pid=`
 * （[com.nga.next.viewmodel.TopicReadViewModel.peekReply]）。
 *
 * 只读展示：作者名 + 时间 + 正文（BBCode 行内渲染）。速览形态的 `lou` 是相对值
 * （`TopicReadApi.md` §1），所以这里刻意**不显示楼层号**，免得给出错误定位。
 */
@Composable
fun ReplyPeekDialog(
    state: ReplyPeekState,
    onDismiss: () -> Unit,
) {
    val post = state.post
    val context = LocalContext.current
    val author = state.user?.username?.takeIf { it.isNotBlank() } ?: "UID:${post?.authorid ?: 0}"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("楼层速览 · $author") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when {
                    state.loading -> Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    }

                    state.error != null -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val reason = state.reason
                        if (reason != null) {
                            // 5.21：诊断出了原因就透出服务端原文（如「58:此回复被锁定」），
                            // 比「不存在、审核中或已删除」这种通用文案有用得多。
                            Text(
                                text = invisibleReasonTitle(reason),
                                style = MaterialTheme.typography.labelLarge,
                            )
                            Text(
                                text = invisibleReasonBody(reason, state.error),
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
                                text = state.error,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }

                    post != null -> {
                        val body = if (post.content.isBlank()) {
                            AnnotatedString("（本楼没有正文）")
                        } else {
                            BbCodeLite.render(post.content)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = formatPeekTime(post.postdate),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            if (post.subject.isNotBlank()) {
                                Text(
                                    text = post.subject,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        SelectionContainer {
                            Text(
                                text = body,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier
                                    .heightIn(max = 360.dp)
                                    .verticalScroll(rememberScrollState()),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
        dismissButton = post?.let { peeked ->
            {
                TextButton(
                    onClick = {
                        val clipboard =
                            context.getSystemService(android.content.ClipboardManager::class.java)
                        clipboard?.setPrimaryClip(
                            android.content.ClipData.newPlainText(
                                "NGA-Next",
                                "https://bbs.nga.cn/read.php?pid=${peeked.pid}",
                            ),
                        )
                        android.widget.Toast
                            .makeText(context, "已复制楼层链接", android.widget.Toast.LENGTH_SHORT)
                            .show()
                        onDismiss()
                    },
                ) { Text("复制链接") }
            }
        },
    )
}

private val PEEK_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

private fun formatPeekTime(epochSeconds: Long): String {
    if (epochSeconds <= 0) return ""
    return Instant.ofEpochSecond(epochSeconds).atZone(ZoneId.systemDefault()).format(PEEK_FMT)
}
