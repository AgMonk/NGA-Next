package com.nga.next.ui.block

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * 主题列表顶部「已屏蔽 N 个主题」提示条（B3.5）。
 *
 * 纯客户端展示：点击进屏蔽管理页（`Screen.BlockList`）；规则与计数都来自本机，不写服务端。
 * 计数为三套屏蔽数据（官方名单 / 额外屏蔽 / B2.7 本地规则）在当前页的合计命中数。
 */
@Composable
fun BlockedTopicsBanner(
    count: Int,
    onOpenManage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenManage)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "已屏蔽 $count 个主题",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "点击管理",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

/**
 * 命中「只显示提示条」方式 / 官方 / 额外屏幕占位行：不展开标题内容，弱化告知「已屏蔽」。
 *
 * @param title 主题标题（仅作降级展示；命中原因里已含关键词时不额外强调）
 * @param reasons 命中原因（可多条；为空时只显示「已屏蔽」）
 * @param onExpand 非空时给「展开」按钮（本屏一次性展开，不改规则）
 * @param onOpenRules 非空时给「规则」按钮（跳屏蔽管理页）
 */
@Composable
fun BlockedTopicPlaceholderRow(
    title: String?,
    reasons: List<String> = emptyList(),
    onExpand: (() -> Unit)? = null,
    onOpenRules: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "已屏蔽",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (onExpand != null) {
                TextButton(onClick = onExpand) { Text("展开") }
            }
            if (onOpenRules != null) {
                TextButton(onClick = onOpenRules) { Text("规则") }
            }
        }
        reasons.forEach { reason ->
            Text(
                text = reason,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!title.isNullOrBlank()) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}