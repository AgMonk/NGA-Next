package com.nga.next.ui.floor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nga.next.ui.bbcode.toPlainText
import com.nga.next.viewmodel.EditHistoryState
import com.nga.webapi.model.EditHistoryItem
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 5.12 编辑历史弹窗（web-vite 的 `EditHistoryDialog.vue`）。
 *
 * 左/上版本列表 + 下方正文：点版本才去拉正文（`read.php?view_edit_bakup=`），
 * 因为历史正文可能很长，一次全拉会白烧流量。
 *
 * 三个服务端语义必须原样传达，不能糊成「没有记录」：
 * - 只有**作者本人 / 版主**能查，他人楼层回 `权限不够`（[EditHistoryState.error]）；
 * - 备份**只在距发布/上次编辑超过约 5 分钟**才产生，「列表为空」不等于「没编辑过」；
 * - 正文前缀 `[beforeeditby]<uid>` 是标记而不是内容，展示前剥掉（[stripBeforeEditBy]）。
 */
@Composable
fun EditHistoryDialog(
    state: EditHistoryState,
    onSelect: (EditHistoryItem) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("编辑历史") },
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

                    state.error != null -> Text(
                        text = state.error,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )

                    state.empty -> Text(
                        text = "查不到历史版本。\n备份只在距发布/上次编辑超过约 5 分钟后才产生，刚编辑过的楼层这里会是空的。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    else -> {
                        Column(
                            modifier = Modifier.heightIn(max = 140.dp).verticalScroll(rememberScrollState()),
                        ) {
                            state.items.forEach { item ->
                                val selected = state.selected?.backupId == item.backupId
                                Text(
                                    text = "${formatVersionTime(item.time)}" +
                                        (if (selected) " · 当前查看" else ""),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onSelect(item) }
                                        .heightIn(min = 36.dp)
                                        .padding(vertical = 8.dp),
                                )
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        when {
                            state.versionLoading -> Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp))
                            }

                            state.versionError != null -> Text(
                                text = state.versionError,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                            )

                            state.versionContent != null -> Text(
                                // 5.12：历史版本按纯文本展示，剥掉 BBCode 标签与编辑留痕，不渲染富文本样式
                                text = toPlainText(state.versionContent).ifBlank { "（该版本没有正文）" },
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier
                                    .heightIn(max = 280.dp)
                                    .verticalScroll(rememberScrollState()),
                            )

                            else -> Text(
                                text = "选择上方版本查看正文",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

/** 版本正文前缀 `[beforeeditby]<uid>`：服务端标记（§12），展示前剥掉。 */
private val BEFORE_EDIT_RE = Regex("""^\s*\[beforeeditby]\s*-?\d+\s*""", RegexOption.IGNORE_CASE)

internal fun stripBeforeEditBy(content: String): String =
    content.replaceFirst(BEFORE_EDIT_RE, "")

private val VERSION_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

private fun formatVersionTime(epochSeconds: Long): String {
    if (epochSeconds <= 0) return "时间未知"
    return Instant.ofEpochSecond(epochSeconds).atZone(ZoneId.systemDefault()).format(VERSION_FMT)
}
