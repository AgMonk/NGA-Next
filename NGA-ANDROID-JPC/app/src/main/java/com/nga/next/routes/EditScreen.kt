package com.nga.next.routes

import com.nga.next.ui.common.NgaBackButton

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.data.DefaultPostRepository
import com.nga.next.data.draftApplies
import com.nga.next.data.draftUuid
import com.nga.next.mmkv.SettingsStore
import com.nga.next.ui.post.AttachmentPanel
import com.nga.next.ui.post.DraftSaveOnLeave
import com.nga.next.ui.post.PostEditor
import com.nga.next.ui.post.PostOptionsDialog
import com.nga.next.ui.post.PostOptions as AppPostOptions
import com.nga.next.ui.post.attachBbCode
import com.nga.next.ui.post.recentAttachBbCode
import com.nga.next.viewmodel.EditUiState
import com.nga.next.viewmodel.EditViewModel
import com.nga.webapi.api.PostApi
import kotlinx.coroutines.launch

/**
 * 编辑主题/回复（12.3）：`tid`+`pid` 定位楼层，prepare 预填原文后提交 `action=modify`。
 *
 * - 正常编辑：subject/content 可改；
 * - **超时续写态**（prepare 回 `modify_append`）：黄色提示 + 「末尾/开头」单选（1/2 都有效，
 *   服务端自动插时间分隔线，正文框只填追加部分）+ 原文只读预览（`content_org`）；
 * - 成功（`__MESSAGE[0]` 空）回调 [onSaved]（楼层 pid，宿主刷新正文）。
 * - 编辑器 / 工具条 / 表情 / BBS 代码 / 选项 / 草稿 / 字节计数 / 预览由 [PostEditor] 与
 *   [PostOptionsDialog] 承接；编辑态匿名 / 单贴 / 同步动态在弹窗内禁用并显示红字原因。
 * 依赖在 VM 工厂自建；入口在 TopicReadScreen 楼层「⋯」菜单（main 的 7.17 地盘，挂载登记）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditScreen(
    container: AppContainer,
    tid: Long,
    pid: Long,
    /** 最近附件仅本帖楼主本人可用（楼主 != 自己时附件面板不出现「最近附件」tab，也不发请求）。 */
    recentEnabled: Boolean = false,
    onBack: () -> Unit,
    onSaved: (Long?) -> Unit = {},
) {
    val vm: EditViewModel = viewModel(key = "edit-$tid-$pid") {
        EditViewModel(
            DefaultPostRepository(PostApi(container.ngaClient)),
            tid,
            pid,
            smartPostPrefillEnabled = { SettingsStore.smartPostPrefillOptimize },
            smartPostSubmitEnabled = { SettingsStore.smartPostSubmitOptimize },
        )
    }
    val state by vm.uiState.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val pending by vm.pendingAttachments.collectAsStateWithLifecycle()
    val existing by vm.existingAttachments.collectAsStateWithLifecycle()
    val attBusy by vm.attachmentBusy.collectAsStateWithLifecycle()
    // 最近附件（12.6）：回复 / 编辑表单附件区「最近附件」入口懒加载
    val recentList by vm.recentAttach.collectAsStateWithLifecycle()
    val recentLoading by vm.recentAttachLoading.collectAsStateWithLifecycle()
    val recentLoaded by vm.recentAttachLoaded.collectAsStateWithLifecycle()
    val recentError by vm.recentAttachError.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    // 受控输入（超时续写态标题框不渲染，subject 保持预填原样回传）
    var title by remember { mutableStateOf(vm.subject) }
    var content by remember { mutableStateOf(vm.content) }
    var preview by remember { mutableStateOf(false) }
    var panelVisible by remember { mutableStateOf(false) }
    var showOptions by remember { mutableStateOf(false) }
    var optionsState by remember { mutableStateOf(AppPostOptions()) }
    // 附件「插入正文」待插入片段：附件区选定后塞进这里，由 PostEditor 在当前光标处消费
    var pendingInsert by remember { mutableStateOf<String?>(null) }

    // 草稿：edit:<tid>:<pid>
    val draftRepository = container.postDraftRepository
    val uid = container.accountRepository.cachedUid ?: 0L
    val draftArgument = "edit:$tid:$pid"
    val draftKey = remember(uid, draftArgument) { draftUuid(uid, draftArgument) }
    // 草稿命中后立即应用，并展示「撤销应用」；撤销 / 保存成功后不再把当前内容写回草稿
    var draftApplied by remember(draftKey) { mutableStateOf(false) }
    var draftCleared by remember(draftKey) { mutableStateOf(false) }
    var draftRemovedBaseline by remember(draftKey) { mutableStateOf<Pair<String, String>?>(null) }
    val draftExit = DraftSaveOnLeave(
        scope = container.appScope,
        repository = draftRepository,
        draftKey = draftKey,
        title = title,
        content = content,
        skip = draftCleared || draftRemovedBaseline != null,
    )

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            vm.consumeMessage()
        }
    }
    LaunchedEffect(state) {
        val s = state as? EditUiState.Success ?: return@LaunchedEffect
        draftCleared = true
        draftApplied = false
        draftExit.skip = true
        container.appScope.launch { draftRepository.delete(draftKey) }
        snackbar.showSnackbar(s.message)
        onSaved(s.newPid)
    }

    // prepare 晚到时把原文预填同步进受控 state；草稿已应用时把草稿同步回 VM（prepare 成功会覆盖 VM 字段）
    LaunchedEffect(state) {
        val ready = state as? EditUiState.Ready ?: return@LaunchedEffect
        // 编辑回显：选项弹窗初始状态取 VM 的回显选项（含 prepare 的初始隐藏态）
        optionsState = vm.options
        if (draftApplied) {
            vm.updateSubject(title)
            vm.updateContent(content)
            return@LaunchedEffect
        }
        if (title.isBlank() && vm.subject.isNotBlank()) title = vm.subject
        if (content.isBlank() && vm.content.isNotBlank()) content = vm.content
        vm.updateSubject(title)
        vm.updateContent(content)
        if (draftRemovedBaseline != null) draftRemovedBaseline = title to content
    }

    // 删已有附件成功后 VM 会清掉正文里该附件的引用，按修订号回填受控输入框
    val contentRevision by vm.contentRevision.collectAsStateWithLifecycle()
    LaunchedEffect(contentRevision) {
        if (contentRevision > 0) {
            content = vm.content
            draftRemovedBaseline?.let { base ->
                if (content != base.second) draftRemovedBaseline = null
            }
        }
    }

    // 草稿回填：只要草稿命中就应用（覆盖服务端 prepare 结果 / VM 残留内容）
    LaunchedEffect(draftKey) {
        val draft = draftRepository.load(draftKey)
        if (draft != null && draftApplies(draft)) {
            title = draft.title
            content = draft.content
            vm.updateSubject(title)
            vm.updateContent(content)
            draftApplied = true
        }
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("编辑") },
                navigationIcon = { NgaBackButton(onClick = onBack) },
                actions = {
                    val s = state
                    if (s is EditUiState.Ready) {
                        TextButton(onClick = { showOptions = true }) { Text("选项") }
                        Button(
                            onClick = vm::submit,
                            // 仅主题主楼（pid=0）编辑要求标题非空；回复楼层 / 续写态标题可空
                            enabled = content.isNotBlank() &&
                                (s.appendMode != null || pid != 0L || title.isNotBlank()),
                        ) { Text(if (s.appendMode != null) "追加" else "保存") }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (val s = state) {
                EditUiState.Loading -> Column(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) { CircularProgressIndicator() }

                is EditUiState.Error -> Text(
                    text = if (s.needLogin) "${s.message}（请先登录）" else s.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (s.needLogin) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                )

                is EditUiState.Success -> Column(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(s.message, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                    TextButton(onClick = onBack) { Text("返回") }
                }

                is EditUiState.Ready -> {
                    if (s.appendMode != null) {
                        // 超时续写态（§实测补充 2026-12-10：时限完全由服务端表达，prepare 裁决）
                        Text(
                            text = "帖子超过修改时限，提交的内容将被追加到原帖；如需修改原帖请联系版主",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = vm.isAppendAtEnd(),
                                onClick = { vm.setAppendAtEnd(true) },
                                label = { Text("追加到末尾") },
                            )
                            FilterChip(
                                selected = !vm.isAppendAtEnd(),
                                onClick = { vm.setAppendAtEnd(false) },
                                label = { Text("追加到开头") },
                            )
                        }
                        if (s.contentOrg.isNotBlank()) {
                            Text(
                                text = "原文（只读）",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = s.contentOrg,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.heightIn(max = 160.dp).verticalScroll(rememberScrollState()),
                            )
                        }
                    }
                    PostEditor(
                        title = title,
                        onTitleChange = {
                            title = it
                            vm.updateSubject(it)
                            draftRemovedBaseline?.let { base ->
                                if (it != base.first || content != base.second) draftRemovedBaseline = null
                            }
                        },
                        content = content,
                        onContentChange = {
                            content = it
                            vm.updateContent(it)
                            draftRemovedBaseline?.let { base ->
                                if (title != base.first || it != base.second) draftRemovedBaseline = null
                            }
                        },
                        pendingInsert = pendingInsert,
                        onPendingInsertConsumed = { pendingInsert = null },
                        // 超时续写态不渲染标题框（标题保持预填原样回传）
                        showTitle = s.appendMode == null,
                        titleLabel = "标题",
                        contentLabel = if (s.appendMode != null) {
                            "要追加的内容（服务端自动加时间分隔线，请勿自带时间戳）"
                        } else {
                            "正文（支持 BBCode）"
                        },
                        attachmentPanelSlot = {
                            // 12.4：超时楼附件「可增不可删」——上传照常，删除被拒时服务端原话透出
                            AttachmentPanel(
                                pending = pending,
                                existing = existing,
                                busy = attBusy,
                                onPick = vm::addAttachments,
                                onRemovePending = vm::removePending,
                                onDeleteExisting = vm::deleteExisting,
                                onInsert = { url, isImg, size ->
                                    pendingInsert = attachBbCode(url, isImg, size)
                                },
                                uploadEnabled = true,
                                recentEnabled = recentEnabled,
                                recentAttach = recentList,
                                recentAttachLoading = recentLoading,
                                recentAttachLoaded = recentLoaded,
                                recentAttachError = recentError,
                                onRecentAttachLoad = if (recentEnabled) vm::loadRecentAttach else null,
                                onInsertRecent = { item, size ->
                                    // BBCode 走接口层 AttachSnippet.bbCode（12.6），不自己拼字符串
                                    pendingInsert = recentAttachBbCode(item, size)
                                },
                                onPickWithOutcome = vm::addAttachmentsWithOutcome,
                                onAutoInsertLongImage = { pendingInsert = it },
                            )
                        },
                        preview = preview,
                        onPreviewChange = { preview = it },
                        panelVisible = panelVisible,
                        onPanelVisibleChange = { panelVisible = it },
                        enabled = true,
                        draftApplied = draftApplied,
                        onUndoDraft = {
                            // 恢复为 prepareModify 返回的请求结果，并直接删除数据库草稿
                            val ready = state as? EditUiState.Ready
                            val baseTitle = ready?.subject ?: ""
                            val baseContent = ready?.content ?: ""
                            title = baseTitle
                            content = baseContent
                            vm.updateSubject(baseTitle)
                            vm.updateContent(baseContent)
                            draftApplied = false
                            draftRemovedBaseline = baseTitle to baseContent
                            draftExit.skip = true
                            container.appScope.launch { draftRepository.delete(draftKey) }
                        },
                    )
                }
            }
        }
    }

    if (showOptions) {
        PostOptionsDialog(
            options = optionsState,
            isNewTopic = false,
            isEditing = true,
            onConfirm = {
                optionsState = it
                vm.setOptions(it)
                showOptions = false
            },
            onDismiss = { showOptions = false },
        )
    }
}
