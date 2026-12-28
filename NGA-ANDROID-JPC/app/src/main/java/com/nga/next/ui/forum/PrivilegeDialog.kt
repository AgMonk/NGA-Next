package com.nga.next.ui.forum

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nga.next.viewmodel.PrivilegeUiState
import com.nga.webapi.model.PrivilegePart

/**
 * 版面权限对话框（`nuke.php?__lib=view_privilege&__act=view&fid=`，只读）。
 *
 * 服务端回的是一小段 HTML，契约层已按 `h4.til` 拆成「标题 + 正文」，并把
 * `func=ucp&uid=` 用户中心链接解析成 [PrivilegePart.UserLink]；这里把用户名渲染成可点片段，
 * 点击回调 [onOpenUser] 跳站内用户中心（对齐 web-vite `PrivilegeDialog` 的链接站内化）。
 *
 * 错态原样透出服务端文案，空态给一句可读提示，都不崩。
 *
 * 渲染口径：用户链接高亮可点，且**每个版主 / 副版主名称独占一行**（见 [privilegeTextRows]）。
 */
@Composable
fun PrivilegeDialog(
    state: PrivilegeUiState,
    onDismiss: () -> Unit,
    onOpenUser: (Long) -> Unit = {},
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (state.parentOfCollection) "父版面权限" else "版面权限") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    // 权限页正文可能很长（版主名单 / 多条规则）：弹窗内容区可滚动，避免底部被裁掉
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // 合集自身没有权限页：这里查的是 __F.fid 指向的父版面，必须明说，
                // 否则用户会以为查的是合集。
                if (state.parentOfCollection) {
                    Text(
                        text = "合集没有独立的权限页，这里显示它所属父版面的权限。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                when {
                    state.loading -> Text("正在读取版面权限…", style = MaterialTheme.typography.bodySmall)
                    state.error != null -> Text(
                        text = state.error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    state.empty -> Text(
                        text = "服务端没有返回权限说明",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    else -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        state.page?.sections?.forEach { section ->
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = section.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                if (section.parts.isNotEmpty()) {
                                    PartsText(parts = section.parts, onOpenUser = onOpenUser)
                                } else if (section.body.isNotBlank()) {
                                    Text(text = section.body, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

/**
 * 权限正文片段按行渲染（用户口径 2026-12-17）：**版主 / 副版主名称每行一个**。
 *
 * - 每个 [PrivilegePart.UserLink] 独占一行，保持可点跳用户中心；
 * - 文本片段按 `\n` 拆行并 trim，纯分隔符行（`、` `,` `/` 等）丢弃，其余标签行（如「版主：」）保留；
 * - 这样无论服务端把名单写成空格 / 顿号 / `<br>` 分隔，界面都稳定一行一个版主。
 */
internal fun privilegeTextRows(parts: List<PrivilegePart>): List<PrivilegePart> {
    val rows = mutableListOf<PrivilegePart>()
    parts.forEach { part ->
        when (part) {
            is PrivilegePart.Text -> part.text.split('\n').forEach { raw ->
                val line = raw.trim()
                if (line.isNotEmpty() && !PRIVILEGE_SEPARATOR_ONLY.matches(line)) {
                    rows += PrivilegePart.Text(line)
                }
            }
            is PrivilegePart.UserLink -> rows += part
        }
    }
    return rows
}

private val PRIVILEGE_SEPARATOR_ONLY = Regex("^[\\s、,，/|·;；]+$")

/** 权限正文片段：每行一个片段（用户链接高亮且可点；版主名称一行一个）。 */
@Composable
private fun PartsText(parts: List<PrivilegePart>, onOpenUser: (Long) -> Unit) {
    val rows = privilegeTextRows(parts)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        rows.forEach { part ->
            when (part) {
                is PrivilegePart.Text -> Text(
                    text = part.text,
                    style = MaterialTheme.typography.bodySmall,
                )
                is PrivilegePart.UserLink -> Text(
                    text = part.label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable { onOpenUser(part.uid) },
                )
            }
        }
    }
}
