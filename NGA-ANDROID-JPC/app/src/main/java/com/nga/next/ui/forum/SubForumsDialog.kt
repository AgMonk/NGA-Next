package com.nga.next.ui.forum

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nga.webapi.model.SubForum

/**
 * 子版面 / 合集合并显示设置弹窗（对齐 web-vite `SubForumsDialog.vue`，forum.ts §子版面）。
 *
 * - 列表来自 `__F.sub_forums`（版面与合集条目混排）；名称可点，跳该子版面 / 合集的主题列表；
 * - 开关控制子版面主题是否合并显示在当前版面列表中：`merged=true` 调 `blockSubForumDel`（恢复合并），
 *   `merged=false` 调 `blockSubForumAdd`（屏蔽）；
 * - 不可配置（`!selectable` 或无 mirrorId）的条目不挂开关，显示「不可配置」。
 *
 * @param switchingMirrorId 正在切换中的条目 mirrorId（开关 loading / 禁用防连点）；null 表示空闲。
 */
@Composable
fun SubForumsDialog(
    subForums: List<SubForum>,
    switchingMirrorId: Long? = null,
    onOpen: (SubForum) -> Unit,
    onToggle: (SubForum, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("子版面合并显示设置") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    "开关控制子版面主题是否合并显示在当前版面列表中；灰色的子版面未开放合并配置。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                subForums.forEach { sub ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = if (sub.isCollection) "合集" else "版面",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (sub.isCollection) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            modifier = Modifier.width(36.dp),
                        )
                        Text(
                            text = sub.name,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .clickable { onOpen(sub) },
                        )
                        if (sub.selectable && sub.mirrorId != 0L) {
                            Switch(
                                checked = sub.merged,
                                enabled = switchingMirrorId == null || switchingMirrorId == sub.mirrorId,
                                onCheckedChange = { onToggle(sub, it) },
                            )
                        } else {
                            Text(
                                "不可配置",
                                style = MaterialTheme.typography.labelSmall,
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
