package com.nga.next.routes

import com.nga.next.ui.common.NgaBackButton

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.data.DefaultPostRepository
import com.nga.next.data.PostHintChecker
import com.nga.next.data.PostHintMatch
import com.nga.next.data.draftApplies
import com.nga.next.data.draftUuid
import com.nga.next.ui.post.AttachmentPanel
import com.nga.next.ui.post.DraftSaveOnLeave
import com.nga.next.ui.post.PostEditor
import com.nga.next.ui.post.PostHintDialog
import com.nga.next.ui.post.PostOptionsDialog
import com.nga.next.ui.post.PostOptions as AppPostOptions
import com.nga.next.mmkv.SettingsStore
import com.nga.next.ui.post.attachBbCode
import com.nga.next.ui.post.recentAttachBbCode
import com.nga.next.viewmodel.PostUiState
import com.nga.next.viewmodel.PostViewModel
import com.nga.webapi.api.PostApi
import kotlinx.coroutines.launch

/**
 * 发新主题（12.1/12.2/12.5）：`fid` 指定版面，进入先 prepare（计费说明/版面名）+ 拉分类。
 *
 * - 分类（12.5）：官方把选中分类名拼在标题前（服务端按前缀校验），**灰底分类强制**；
 * - 正文：长度/编码由服务端按 GBK 字节裁决，客户端只拦空；
 * - 成功（`__MESSAGE[0]` 空）回调 [onPosted]（新 tid，宿主跳主题；tid 拿不到时仍回调 null 语义
 *   由宿主自行兜底——本页只负责发出）。
 * - 编辑器 / 工具条 / 表情 / BBS 代码 / 选项 / 草稿 / 字节计数 / 预览均由 [PostEditor] 与
 *   [PostOptionsDialog] 承接，本页只做受控 state 与参数透传。
 * 依赖在 VM 工厂自建（AppContainer 无新字段，导航挂载由 HomeScreen 统一合并）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PostScreen(
    container: AppContainer,
    fid: Long,
    onBack: () -> Unit,
    onPosted: (Long?) -> Unit = {},
) {
    val vm: PostViewModel = viewModel(key = "post-$fid") {
        PostViewModel(
            DefaultPostRepository(PostApi(container.ngaClient)),
            fid,
            smartPostSubmitEnabled = { SettingsStore.smartPostSubmitOptimize },
        )
    }
    val state by vm.uiState.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val attachments by vm.attachments.collectAsStateWithLifecycle()
    val uploading by vm.uploading.collectAsStateWithLifecycle()
    // 12.6 最近附件：新帖页同样保留最近附件档（不被错误移除）
    val recentList by vm.recentAttach.collectAsStateWithLifecycle()
    val recentLoading by vm.recentAttachLoading.collectAsStateWithLifecycle()
    val recentLoaded by vm.recentAttachLoaded.collectAsStateWithLifecycle()
    val recentError by vm.recentAttachError.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    // 受控输入（宿主持有 state，编辑器内部只在外部值晚到时回填）
    var title by remember { mutableStateOf(vm.subject) }
    var content by remember { mutableStateOf(vm.content) }
    var preview by remember { mutableStateOf(false) }
    var panelVisible by remember { mutableStateOf(false) }
    var showOptions by remember { mutableStateOf(false) }
    var optionsState by remember { mutableStateOf(AppPostOptions()) }
    // 附件「插入正文」待插入片段：附件区选定后塞进这里，由 PostEditor 在当前光标处消费
    var pendingInsert by remember { mutableStateOf<String?>(null) }

    // 12.7 发帖提示：检查期间禁用发布按钮；命中规则先弹窗二次确认，确认后再走原提交
    val scope = rememberCoroutineScope()
    var hintChecking by remember { mutableStateOf(false) }
    var pendingHintMatch by remember { mutableStateOf<PostHintMatch?>(null) }
    val submitWithHintCheck: () -> Unit = submit@{
        if (hintChecking) return@submit
        scope.launch {
            hintChecking = true
            val match = runCatching {
                PostHintChecker.check(PostApi(container.ngaClient), fid, title.trim(), content.trim())
            }.getOrNull()
            hintChecking = false
            if (match != null) pendingHintMatch = match else vm.submit()
        }
    }

    // 草稿：new:<fid>；uid 取当前登录账号，未登录归 0
    val draftRepository = container.postDraftRepository
    val uid = container.accountRepository.cachedUid ?: 0L
    val draftArgument = "new:$fid"
    val draftKey = remember(uid, draftArgument) { draftUuid(uid, draftArgument) }
    // 草稿命中后立即应用，并展示「撤销应用」；撤销 / 发布成功后不再把当前内容写回草稿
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
        val s = state as? PostUiState.Success ?: return@LaunchedEffect
        draftCleared = true
        draftApplied = false
        draftExit.skip = true
        container.appScope.launch { draftRepository.delete(draftKey) }
        snackbar.showSnackbar(s.message)
        onPosted(s.newTid)
    }

    // prepare 晚到时把 VM 预填同步进受控 state（本地仍为空才覆盖，不抢已打的字）
    LaunchedEffect(state) {
        val ready = state as? PostUiState.Ready ?: return@LaunchedEffect
        if (!draftApplied) {
            if (title.isBlank()) title = vm.subject
            if (content.isBlank()) content = vm.content
        }
    }

    // 进页回填：只要草稿命中就应用（覆盖当前标题 / 正文）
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
                title = { Text("发新主题") },
                navigationIcon = { NgaBackButton(onClick = onBack) },
                actions = {
                    if (state is PostUiState.Ready) {
                        TextButton(onClick = { showOptions = true }) { Text("选项") }
                        Button(
                            onClick = submitWithHintCheck,
                            enabled = title.isNotBlank() && content.isNotBlank() && !hintChecking,
                        ) { Text(if (hintChecking) "检查中…" else "发布") }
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
                PostUiState.Loading -> Column(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) { CircularProgressIndicator() }

                is PostUiState.Error -> Text(
                    text = if (s.needLogin) "${s.message}（请先登录）" else s.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (s.needLogin) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                )

                is PostUiState.Success -> Column(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(s.message, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                    OutlinedButton(onClick = onBack) { Text("返回") }
                }

                is PostUiState.Ready -> {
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
                        showTitle = true,
                        titleLabel = "标题",
                        contentLabel = "正文（支持 BBCode）",
                        categoryPanelSlot = {
                            // 分类（12.5）：灰底=强制；名称自带 [xx] 形态，直接拼在标题前
                            CategoryPickerPanel(
                                keys = s.keys,
                                selected = vm.selectedKey,
                                onSelect = vm::selectKey,
                            )
                        },
                        attachmentPanelSlot = {
                            AttachmentPanel(
                                pending = attachments,
                                existing = emptyList(),
                                busy = uploading,
                                onPick = vm::addAttachments,
                                onRemovePending = vm::removeAttachment,
                                onDeleteExisting = {},
                                onInsert = { url, isImg, size ->
                                    pendingInsert = attachBbCode(url, isImg, size)
                                },
                                uploadEnabled = true,
                                recentEnabled = true,
                                recentAttach = recentList,
                                recentAttachLoading = recentLoading,
                                recentAttachLoaded = recentLoaded,
                                recentAttachError = recentError,
                                onRecentAttachLoad = vm::loadRecentAttach,
                                onInsertRecent = { item, size ->
                                    pendingInsert = recentAttachBbCode(item, size)
                                },
                                onPickWithOutcome = vm::addAttachmentsWithOutcome,
                                onAutoInsertLongImage = { pendingInsert = it },
                            )
                        },
                        chargeHint = s.costInfo.takeIf { it.isNotBlank() },
                        warnings = listOfNotNull(s.warning.takeIf { it.isNotBlank() }),
                        preview = preview,
                        onPreviewChange = { preview = it },
                        panelVisible = panelVisible,
                        onPanelVisibleChange = { panelVisible = it },
                        enabled = true,
                        draftApplied = draftApplied,
                        onUndoDraft = {
                            // 新主题 prepareNew 不返回标题 / 正文，请求结果即空串
                            title = ""
                            content = ""
                            vm.updateSubject("")
                            vm.updateContent("")
                            draftApplied = false
                            draftRemovedBaseline = "" to ""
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
            isNewTopic = true,
            isEditing = false,
            onConfirm = {
                optionsState = it
                vm.setOptions(it)
                showOptions = false
            },
            onDismiss = { showOptions = false },
        )
    }

    pendingHintMatch?.let { match ->
        PostHintDialog(
            match = match,
            onContinue = {
                pendingHintMatch = null
                vm.submit()
            },
            onCancel = { pendingHintMatch = null },
        )
    }
}

/** 底部分类面板：分类列表点选（对齐旧 App `PostTopicKeyFragment`）；灰底分类标注必选。 */
@Composable
private fun CategoryPickerPanel(
    keys: List<PostApi.TopicKey>,
    selected: PostApi.TopicKey?,
    onSelect: (PostApi.TopicKey?) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        CategoryRow(
            label = "不选分类",
            selected = selected == null,
            onClick = { onSelect(null) },
        )
        keys.forEach { key ->
            CategoryRow(
                label = key.name + if (key.gray) "（必选）" else "",
                selected = selected == key,
                onClick = { onSelect(key) },
            )
        }
    }
}

@Composable
private fun CategoryRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
        if (selected) Text("✓", color = MaterialTheme.colorScheme.primary)
    }
}
