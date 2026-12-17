package com.nga.next.ui.post

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.nga.next.data.PostHintMatch

/**
 * 发帖提示二次确认弹窗（12.7，对齐官方 `confirm('…是否继续？')`，`post.js:3512`）。
 *
 * 命中版面提示规则时弹出：展示服务端文案；「取消」放弃发布，「仍要发布」继续原提交链路。
 */
@Composable
fun PostHintDialog(
    match: PostHintMatch,
    onContinue: () -> Unit,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("发帖提示") },
        text = { Text("提示信息：${match.message}") },
        confirmButton = { TextButton(onClick = onContinue) { Text("仍要发布") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("取消") } },
    )
}
