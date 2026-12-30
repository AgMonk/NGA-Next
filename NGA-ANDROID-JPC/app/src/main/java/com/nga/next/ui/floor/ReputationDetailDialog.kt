package com.nga.next.ui.floor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** 明细表体最大高度：超出后内部滚动，避免弹窗被撑高。 */
private val REPUTATION_ROWS_MAX_HEIGHT = 300.dp

/**
 * 用户全部声望明细弹窗。
 *
 * 入参 [reputation] 是 `__U[uid].reputation` 原始逗号串，[names] 是本地缓存的种类 id → 名称；
 * 行为与 web-vite `ReputationDetailDialog.vue` 一致：标题「用户名 的声望」、
 * 每行「种类名（ID）/ 声望种类 #ID」+ 数值（`***` 显示「未公开」）、无有效条目显示空态。
 */
@Composable
fun ReputationDetailDialog(
    username: String,
    reputation: String,
    names: Map<Int, String>,
    onDismiss: () -> Unit,
) {
    val rows = remember(reputation, names) { reputationDetailRows(reputation, names) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(reputationDialogTitle(username)) },
        text = {
            if (rows.isEmpty()) {
                Text(
                    text = "暂无声望数据",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = REPUTATION_ROWS_MAX_HEIGHT)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    rows.forEachIndexed { index, row ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 2.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = row.label,
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                text = row.valueText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (index < rows.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}
