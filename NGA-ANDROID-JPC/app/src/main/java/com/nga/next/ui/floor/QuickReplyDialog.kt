package com.nga.next.ui.floor

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.viewmodel.QuickReplyKind
import com.nga.next.viewmodel.QuickReplyViewModel
import com.nga.webapi.api.TopicReplyApi

/**
 * 7.18 快速回复 / 引用 / 评论弹窗（楼层「⋯」菜单进入）。
 *
 * 打开即 prepare（服务端预填 reply 脚手架 / quote 引用块 / comment 空），提交走 sendPost；
 * 成功后经 [onPosted] 通知宿主刷新正文（弹窗关闭，§5.8 该主题缓存整组失效）。
 * 评论（贴条）显示消耗提示（prepare 的 `cost_info`）与 420 字符上限（VM 预校验）。
 *
 * QuickReplyViewModel 由 [QuickReplyViewModel.factory] 自建（AppContainer 未加字段）。
 */
@Composable
fun QuickReplyDialog(
    container: AppContainer,
    tid: Long,
    fid: Long,
    pid: Long,
    kind: QuickReplyKind,
    onDismiss: () -> Unit,
    onPosted: () -> Unit,
) {
    val vm: QuickReplyViewModel = viewModel(key = "quick-reply-$tid-$pid-$kind") {
        QuickReplyViewModel.factory(container, tid, fid, onDone = {
            onDismiss()
            onPosted()
        })
    }
    val state by vm.state.collectAsStateWithLifecycle()

    // prepare 只在弹窗打开时触发一次（pid/kind 变化 = 新目标楼层才重开）
    LaunchedEffect(pid, kind) { vm.open(pid, kind) }

    var text by rememberSaveable(state.prefilled) { mutableStateOf(state.prefilled) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = when (kind) {
                    QuickReplyKind.REPLY -> "回复"
                    QuickReplyKind.QUOTE -> "引用"
                    QuickReplyKind.COMMENT -> "评论（贴条）"
                },
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (state.warning.isNotBlank()) {
                    Text(
                        text = state.warning,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (state.preparing) {
                    CircularProgressIndicator(modifier = Modifier.padding(16.dp))
                } else {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 4,
                        maxLines = 10,
                        placeholder = {
                            Text(
                                text = when (kind) {
                                    QuickReplyKind.REPLY -> "回复内容"
                                    QuickReplyKind.QUOTE -> "引用内容（服务端已预填引用块）"
                                    QuickReplyKind.COMMENT -> "评论内容（最多 420 字符）"
                                },
                                style = MaterialTheme.typography.bodySmall,
                            )
                        },
                    )
                    if (kind == QuickReplyKind.COMMENT && state.costInfo.isNotBlank()) {
                        Text(
                            text = state.costInfo, // 含「贴条回复 1 银币」等消耗提示（官方不渲染，SPA 展示）
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    state.error?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !state.preparing && !state.submitting,
                onClick = { vm.submit(text) },
            ) {
                Text(if (state.submitting) "提交中…" else "发布")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
