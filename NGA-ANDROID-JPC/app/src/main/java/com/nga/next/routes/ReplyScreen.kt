package com.nga.next.routes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.ui.common.NgaSectionTopBar
import com.nga.next.ui.post.BbCodeToolbar
import com.nga.next.ui.post.applyBbCodeWrap
import com.nga.next.viewmodel.QuickReplyKind
import com.nga.next.viewmodel.QuickReplyViewModel

/**
 * 7.18 回复 / 引用 / 评论（贴条）编辑页（2026-12-15 用户口径：原弹窗改成独立页面，参照旧 App
 * `PostActivity` 的 reply 模式）。
 *
 * 页面结构与 [EditScreen] 同款：顶栏（左箭头返回 + 标题 + 右侧「发布」）、正文输入框、
 * BBCode 工具条；数据链路完全复用 [QuickReplyViewModel]——打开即 prepare（服务端预填 reply
 * 脚手架 / quote 引用块 / comment 空），提交后该主题正文缓存整组失效，回正文页刷新。
 *
 * 与弹窗的差别只在「载体」：评论（贴条）的 420 字符上限、`costInfo` 计费提示、
 * prepare 失败与提交失败文案仍然原样展示，不吞。
 *
 * @param pid 目标楼层（主楼 / 右下角回复按钮传 0）
 * @param kind 回复 / 引用 / 评论
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReplyScreen(
    container: AppContainer,
    tid: Long,
    fid: Long,
    pid: Long,
    kind: QuickReplyKind,
    onBack: () -> Unit,
    onPosted: () -> Unit,
) {
    val vm: QuickReplyViewModel = viewModel(key = "reply-$tid-$pid-$kind") {
        // 提交成功 → VM 已失效该主题缓存；这里回正文，正文自己按 force 重拉
        QuickReplyViewModel.factory(container, tid, fid) { onPosted() }
    }
    val state by vm.state.collectAsStateWithLifecycle()

    LaunchedEffect(pid, kind) { vm.open(pid, kind) }

    // 预填晚于首帧到达时（prepare 尚未返回）用 prefilled 做 key 重建一次输入框。
    // `TextFieldValue` 不是 Bundle 原生可存类型，必须显式传 `TextFieldValue.Saver`
    // （不传会抛 「MutableState containing TextFieldValue ... cannot be saved」，实机已踩）
    var field by rememberSaveable(state.prefilled, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(state.prefilled))
    }

    val title = when (kind) {
        QuickReplyKind.REPLY -> "回复"
        QuickReplyKind.QUOTE -> "引用"
        QuickReplyKind.COMMENT -> "评论（贴条）"
    }

    Scaffold(
        topBar = {
            NgaSectionTopBar(
                title = title,
                onBack = onBack,
                actions = {
                    TextButton(
                        onClick = { vm.submit(field.text) },
                        enabled = !state.preparing && !state.submitting,
                    ) {
                        Text(if (state.submitting) "发布中…" else "发布")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.warning.isNotBlank()) {
                Text(
                    text = state.warning,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (kind == QuickReplyKind.COMMENT && state.costInfo.isNotBlank()) {
                Text(
                    // 含「贴条回复 1 银币」等消耗提示（官方不渲染，SPA 展示）
                    text = state.costInfo,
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

            OutlinedTextField(
                value = field,
                onValueChange = { field = it },
                label = {
                    Text(
                        if (kind == QuickReplyKind.COMMENT) {
                            "贴条内容（最多 420 字符）"
                        } else {
                            "正文（支持 BBCode）"
                        },
                    )
                },
                enabled = !state.preparing && !state.submitting,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
            BbCodeToolbar(
                onAction = { wrap ->
                    val edit = applyBbCodeWrap(
                        text = field.text,
                        selectionStart = field.selection.start,
                        selectionEnd = field.selection.end,
                        wrap = wrap,
                    )
                    field = TextFieldValue(
                        text = edit.text,
                        selection = TextRange(edit.selectionStart, edit.selectionEnd),
                    )
                },
            )
            if (state.preparing) {
                Text(
                    text = "正在读取楼层内容…",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.heightIn(min = 20.dp),
                )
            }
        }
    }
}