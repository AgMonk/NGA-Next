package com.nga.next.routes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.data.draftApplies
import com.nga.next.data.draftUuid
import com.nga.next.ui.common.NgaSectionTopBar
import com.nga.next.ui.post.AttachmentSection
import com.nga.next.ui.post.PostEditor
import com.nga.next.ui.post.recentAttachBbCode
import com.nga.next.ui.post.PostOptionsDialog
import com.nga.next.ui.post.PostOptions as AppPostOptions
import com.nga.next.viewmodel.QuickReplyKind
import com.nga.next.viewmodel.QuickReplyViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 7.18 回复 / 引用 / 评论（贴条）编辑页（2026-12-15 用户口径：原弹窗改成独立页面，参照旧 App
 * `PostActivity` 的 reply 模式）。
 *
 * 数据链路完全复用 [QuickReplyViewModel]——打开即 prepare（服务端预填 reply 脚手架 / quote
 * 引用块 / comment 空），提交后该主题正文缓存整组失效，回正文页刷新。
 *
 * 编辑器 / 工具条 / 表情 / BBS 代码 / 草稿 / 字节计数 / 预览由 [PostEditor] 承接；
 * 回复 / 引用的选项（匿名 / 同步动态）由 [PostOptionsDialog] 承接，贴条不展示选项。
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
    // 草稿：reply:<kind>:<tid>:<pid>
    // 必须带 kind：主楼（pid=0）的「回复」和「评论（贴条）」pid 都是 0，只按 tid+pid 存会把
    // 引用/回复的长正文漏到贴条框里（贴条上限 420 字符，直接超限）。
    val draftRepository = container.postDraftRepository
    val uid = container.accountRepository.cachedUid ?: 0L
    val draftArgument = "reply:${kind.name}:$tid:$pid"
    val draftKey = remember(uid, draftArgument) { draftUuid(uid, draftArgument) }
    val scope = rememberCoroutineScope()

    val vm: QuickReplyViewModel = viewModel(key = "reply-$tid-$pid-$kind") {
        // 提交成功 → VM 已失效该主题缓存；删草稿后回正文，正文自己按 force 重拉
        QuickReplyViewModel.factory(container, tid, fid) {
            scope.launch { draftRepository.delete(draftKey) }
            onPosted()
        }
    }
    val state by vm.state.collectAsStateWithLifecycle()

    LaunchedEffect(pid, kind) { vm.open(pid, kind) }

    // 受控正文（回复无标题；预填晚到由 PostEditor 内部 LaunchedEffect 回填）
    var content by remember { mutableStateOf(state.prefilled) }
    var preview by remember { mutableStateOf(false) }
    var panelVisible by remember { mutableStateOf(false) }
    var showOptions by remember { mutableStateOf(false) }
    var optionsState by remember { mutableStateOf(AppPostOptions()) }

    // 12.6 最近附件：回复页也提供复用入口（官方 web JS 只在回复/编辑模式出这一行，
    // 新主题发布页不显示——所以这里显式开、PostScreen 不传）。
    val recentList by vm.recentAttach.collectAsStateWithLifecycle()
    val recentLoading by vm.recentAttachLoading.collectAsStateWithLifecycle()
    val recentLoaded by vm.recentAttachLoaded.collectAsStateWithLifecycle()
    val recentError by vm.recentAttachError.collectAsStateWithLifecycle()
    // 待插入正文的附件片段；PostEditor 消费后清位（同 12.13 通道）
    var pendingInsert by remember { mutableStateOf<String?>(null) }

    // 草稿回填：仅当正文为空且草稿存在时覆盖；否则保留服务端预填脚手架 / 引用块
    LaunchedEffect(draftKey) {
        val draft = draftRepository.load(draftKey)
        if (draft != null && draftApplies("", content, draft)) content = draft.content
    }
    LaunchedEffect(state.prefilled) {
        if (content.isBlank() && state.prefilled.isNotBlank()) content = state.prefilled
    }
    LaunchedEffect(content, draftKey) {
        delay(800)
        draftRepository.save(draftKey, "", content)
    }

    val title = when (kind) {
        QuickReplyKind.REPLY -> "回复"
        QuickReplyKind.QUOTE -> "引用"
        QuickReplyKind.COMMENT -> "评论（贴条）"
    }
    val isComment = kind == QuickReplyKind.COMMENT

    Scaffold(
        topBar = {
            NgaSectionTopBar(
                title = title,
                onBack = onBack,
                actions = {
                    if (!isComment) {
                        TextButton(onClick = { showOptions = true }) { Text("选项") }
                    }
                    TextButton(
                        onClick = { vm.submit(content) },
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
            state.error?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            // 12.6 最近附件：贴条（COMMENT）不带附件，只有回复/引用出这一块。
            // 放在编辑器**上方**：回复页编辑器是定高的大输入框，挂在下面会被挤出屏幕
            // （真机 1080×2400 实测：附件入口落在可视区之外，等于没有入口）。
            if (!isComment) {
                AttachmentSection(
                    pending = emptyList(),
                    existing = emptyList(),
                    busy = state.submitting,
                    onPick = { _, _, _ -> },
                    onRemovePending = {},
                    onDeleteExisting = {},
                    // 回复页没有「已上传附件」列表（附件随楼层发布在别处），
                    // 所以「添加附件 / 插入正文 / 删除」都不出现，只留最近附件复用入口
                    uploadEnabled = false,
                    recentEnabled = true,
                    recentAttach = recentList,
                    recentAttachLoading = recentLoading,
                    recentAttachLoaded = recentLoaded,
                    recentAttachError = recentError,
                    onRecentAttachLoad = vm::loadRecentAttach,
                    onInsertRecent = { item, size ->
                        pendingInsert = recentAttachBbCode(item, size)
                    },
                )
            }

            PostEditor(
                title = "",
                onTitleChange = {},
                content = content,
                onContentChange = { content = it },
                showTitle = false,
                contentLabel = if (isComment) "贴条内容（最多 420 字符）" else "正文（支持 BBCode）",
                chargeHint = state.costInfo.takeIf { it.isNotBlank() },
                warnings = listOfNotNull(state.warning.takeIf { it.isNotBlank() }),
                preview = preview,
                onPreviewChange = { preview = it },
                panelVisible = panelVisible,
                onPanelVisibleChange = { panelVisible = it },
                enabled = !state.preparing && !state.submitting,
                pendingInsert = pendingInsert,
                onPendingInsertConsumed = { pendingInsert = null },
            )

            if (state.preparing) {
                Text(
                    text = "正在读取楼层内容…",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (showOptions && !isComment) {
        PostOptionsDialog(
            options = optionsState,
            isNewTopic = false,
            isEditing = false,
            onConfirm = {
                optionsState = it
                vm.setOptions(it)
                showOptions = false
            },
            onDismiss = { showOptions = false },
        )
    }
}
