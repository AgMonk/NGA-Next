package com.nga.next.routes

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import com.nga.next.data.PostHintChecker
import com.nga.next.data.PostHintMatch
import com.nga.next.data.draftApplies
import com.nga.next.data.draftUuid
import com.nga.next.mmkv.SettingsStore
import com.nga.next.ui.bbcode.SelectedQuote
import com.nga.next.ui.common.NgaSectionTopBar
import com.nga.next.ui.post.AttachmentPanel
import com.nga.next.ui.post.DraftSaveOnLeave
import com.nga.next.ui.post.normalizeReplyDraftContent
import com.nga.next.ui.post.PostEditor
import com.nga.next.ui.post.PostHintDialog
import com.nga.next.ui.post.ReplyTargetDialog
import com.nga.next.ui.post.attachBbCode
import com.nga.next.ui.post.recentAttachBbCode
import com.nga.next.ui.post.removeAttachReferences
import com.nga.next.ui.post.PostOptionsDialog
import com.nga.next.ui.post.PostOptions as AppPostOptions
import com.nga.next.ui.post.pickReplyTargetPost
import com.nga.next.viewmodel.QuickReplyKind
import com.nga.next.viewmodel.QuickReplyViewModel
import com.nga.next.viewmodel.userMessage
import com.nga.webapi.api.PostApi
import com.nga.webapi.model.NgaUser
import com.nga.webapi.model.TopicPost
import kotlinx.coroutines.CancellationException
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
 * 对照旧 App `PostActivity` 的 reply 模式补齐（2026-12-17）：
 * - 标题输入框（旧 App `et_title` 恒显示，提交带 `post_subject`）；
 * - 附件面板三档：本次上传 / 已有附件 / 最近附件（prepare 的 `auth`/`attach_url`/`attachs` 驱动）；
 * - 话题标签仅发新主题可用（回复页不显示该工具按钮）。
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
    /** 最近附件仅本帖楼主本人可用（楼主 != 自己时附件面板不出现「最近附件」tab，也不发请求）。 */
    recentEnabled: Boolean = false,
    /** 正文选中文本发起的引用：prepare 返回后把官方引用正文替换为选中文本（不套用旧草稿）。 */
    quoteSelection: SelectedQuote? = null,
    onBack: () -> Unit,
    /** 发布成功回传服务端解析出的新楼层 pid（解析不到为 null）；宿主据此 `to=1` 定位跳到该回复。 */
    onPosted: (Long?) -> Unit,
) {
    // 草稿：reply:<kind>:<tid>:<pid>
    // 必须带 kind：主楼（pid=0）的「回复」和「评论（贴条）」pid 都是 0，只按 tid+pid 存会把
    // 引用/回复的长正文漏到贴条框里（贴条上限 420 字符，直接超限）。
    val draftRepository = container.postDraftRepository
    val uid = container.accountRepository.cachedUid ?: 0L
    val draftArgument = "reply:${kind.name}:$tid:$pid"
    val draftKey = remember(uid, draftArgument) { draftUuid(uid, draftArgument) }
    // 草稿命中后立即应用，并展示「撤销应用」；撤销 / 发布成功后不再把当前内容写回草稿
    var draftApplied by remember(draftKey) { mutableStateOf(false) }
    var draftCleared by remember(draftKey) { mutableStateOf(false) }
    var draftRemovedBaseline by remember(draftKey) { mutableStateOf<Pair<String, String>?>(null) }
    val scope = rememberCoroutineScope()

    val vm: QuickReplyViewModel = viewModel(key = "reply-$tid-$pid-$kind") {
        // 提交成功 → VM 已失效该主题缓存；删草稿后回正文，正文自己按 force 重拉
        QuickReplyViewModel.factory(
            container = container,
            tid = tid,
            fid = fid,
            smartPostPrefillEnabled = { SettingsStore.smartPostPrefillOptimize },
            smartPostSubmitEnabled = { SettingsStore.smartPostSubmitOptimize },
        )
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    // 受控标题 / 正文（prepare 预填晚到由下方 LaunchedEffect 回填）
    var title by remember { mutableStateOf(state.title) }
    var content by remember { mutableStateOf(state.prefilled) }
    val draftExit = DraftSaveOnLeave(
        scope = container.appScope,
        repository = draftRepository,
        draftKey = draftKey,
        title = title,
        content = content,
        skip = draftCleared || draftRemovedBaseline != null,
    )

    LaunchedEffect(pid, kind, quoteSelection) {
        if (quoteSelection != null) {
            // 选区引用与普通引用共用草稿 key / VM key；进入时清空旧预填，等本次 prepare 的新内容回填
            content = ""
            title = ""
            draftApplied = false
        }
        vm.open(pid, kind, quoteSelection)
    }
    // 成功事件由当前页面生命周期消费；VM 不捕获旧页面的 scope/回调，
    // 避免同一回复目标二次进入复用 VM 时事件仍发往已销毁的旧页面。
    //
    // 注意（2026-12-18 修复发布后不跳新楼）：这里必须**直接 collect** 事件流，
    // 不能写成 `LaunchedEffect(posted) { ... vm.consumePosted() ... }`。
    // consumePosted() 把事件置回 null 会同步改掉 LaunchedEffect 的 key，
    // 组合器随即取消当前协程——此时协程正挂在 delete() 的挂起点上，
    // 后续 onPosted()（改路由跳新楼）永远不会执行，页面就卡在准备态。
    LaunchedEffect(vm) {
        vm.posted.collect { done ->
            if (done == null) return@collect
            vm.consumePosted()
            draftCleared = true
            draftApplied = false
            draftExit.skip = true
            container.appScope.launch { draftRepository.delete(draftKey) }
            onPosted(done.newPid)
        }
    }

    var preview by remember { mutableStateOf(false) }
    var panelVisible by remember { mutableStateOf(false) }
    var showOptions by remember { mutableStateOf(false) }
    var optionsState by remember { mutableStateOf(AppPostOptions()) }

    // 顶栏「目标」弹窗：点击后按 pid 查询被回复 / 引用 / 评论的目标楼层内容
    var showTarget by remember { mutableStateOf(false) }
    var targetReload by remember { mutableStateOf(0) }
    var targetLoading by remember { mutableStateOf(false) }
    var targetPost by remember { mutableStateOf<TopicPost?>(null) }
    var targetUser by remember { mutableStateOf<NgaUser?>(null) }
    var targetGroup by remember { mutableStateOf<String?>(null) }
    var targetAttachBase by remember { mutableStateOf<String?>(null) }
    var targetError by remember { mutableStateOf<String?>(null) }

    // 附件三档（12.4 本次上传 / 已有附件 + 12.6 最近附件）
    val pendingList by vm.pendingAttachments.collectAsStateWithLifecycle()
    val existingList by vm.existingAttachments.collectAsStateWithLifecycle()
    val attachBusy by vm.attachmentBusy.collectAsStateWithLifecycle()
    val recentList by vm.recentAttach.collectAsStateWithLifecycle()
    val recentLoading by vm.recentAttachLoading.collectAsStateWithLifecycle()
    val recentLoaded by vm.recentAttachLoaded.collectAsStateWithLifecycle()
    val recentError by vm.recentAttachError.collectAsStateWithLifecycle()
        // 删除已有附件成功后 VM 给出的引用清理路径
    val removedAttachPath by vm.removedAttachPath.collectAsStateWithLifecycle()
    // 待插入正文的附件片段；PostEditor 消费后清位（同 12.13 通道）
    var pendingInsert by remember { mutableStateOf<String?>(null) }

    // 12.7 发帖提示：回复 / 引用提交前先过提示规则；检查期间禁用发布按钮，命中弹窗二次确认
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
            if (match != null) pendingHintMatch = match else vm.submit(content, title)
        }
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            vm.consumeMessage()
        }
    }
    LaunchedEffect(removedAttachPath) {
        removedAttachPath?.let {
            content = removeAttachReferences(content, it)
            draftRemovedBaseline?.let { base ->
                if (content != base.second) draftRemovedBaseline = null
            }
            vm.consumeRemovedAttachPath()
        }
    }
    
    // 草稿回填：只要草稿命中就应用（覆盖服务端预填脚手架 / 引用块）；选区引用不套旧草稿
    LaunchedEffect(draftKey, quoteSelection) {
        if (quoteSelection != null) return@LaunchedEffect
        val draft = draftRepository.load(draftKey)
        if (draft != null && draftApplies(draft)) {
            title = draft.title
            content = normalizeReplyDraftContent(
                kind = kind,
                content = draft.content,
                smartPostPrefillEnabled = SettingsStore.smartPostPrefillOptimize,
            )
            draftApplied = true
        }
    }
    LaunchedEffect(state.title) {
        if (title.isBlank() && state.title.isNotBlank()) {
            title = state.title
            draftRemovedBaseline?.let { base ->
                if (base.first.isBlank() && base.second == content) draftRemovedBaseline = title to content
            }
        }
    }
    LaunchedEffect(state.prefilled) {
        if (content.isBlank() && state.prefilled.isNotBlank()) {
            content = state.prefilled
            draftRemovedBaseline?.let { base ->
                if (base.first == title && base.second.isBlank()) draftRemovedBaseline = title to content
            }
        }
    }

    LaunchedEffect(showTarget, targetReload, tid, pid) {
        if (!showTarget) return@LaunchedEffect
        targetLoading = true
        targetError = null
        targetPost = null
        targetUser = null
        targetGroup = null
        targetAttachBase = null
        try {
            // 主楼（pid=0）走主题首页取主楼；具体楼层走 readReplyByPid 单楼查询
            val page = if (pid > 0L) {
                container.topicReadApi.readReplyByPid(pid)
            } else {
                container.topicReadApi.readTopic(tid, page = "1")
            }
            val post = pickReplyTargetPost(page, pid)
            if (post == null) {
                targetError = if (pid > 0L) "未找到 pid=$pid 的目标楼层" else "未找到目标楼层"
            } else {
                targetPost = post
                targetUser = page.users[post.authorid]
                targetGroup = page.groupNameOf(targetUser)
                targetAttachBase = page.attachBase
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            targetError = e.userMessage("目标楼层加载失败")
        }
        targetLoading = false
    }

    val barTitle = when (kind) {
        QuickReplyKind.REPLY -> "回复"
        QuickReplyKind.QUOTE -> "引用"
        QuickReplyKind.COMMENT -> "评论（贴条）"
    }
    val isComment = kind == QuickReplyKind.COMMENT

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            NgaSectionTopBar(
                title = barTitle,
                onBack = onBack,
                actions = {
                    TextButton(onClick = { showTarget = true }) { Text("目标") }
                    if (!isComment) {
                        TextButton(onClick = { showOptions = true }) { Text("选项") }
                    }
                    TextButton(
                        onClick = {
                            // 贴条（评论）不做提示检查；回复 / 引用先过发帖提示
                            if (isComment) vm.submit(content, title) else submitWithHintCheck()
                        },
                        enabled = !state.preparing && !state.submitting && !hintChecking,
                    ) {
                        Text(if (state.submitting) "发布中…" else "发布")
                    }
                },
            )
        },
    ) { padding ->
        // 边距统一由 PostEditor 的 8dp 提供（旧 App activity_post.xml 左右 8dp），外层不再叠加留白
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .imePadding(),
        ) {
            state.error?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }

            PostEditor(
                title = title,
                onTitleChange = {
                    title = it
                    draftRemovedBaseline?.let { base ->
                        if (it != base.first || content != base.second) draftRemovedBaseline = null
                    }
                },
                content = content,
                onContentChange = {
                    content = it
                    draftRemovedBaseline?.let { base ->
                        if (title != base.first || it != base.second) draftRemovedBaseline = null
                    }
                },
                // 旧 App 回复 / 引用 / 贴条同用 activity_post.xml，et_title 始终可见；
                // 标题仅发新主题必填，回复页可留空（标注可选，空标题不下发 post_subject）
                showTitle = true,
                titleLabel = "标题（可选）",
                contentLabel = if (isComment) "贴条内容（最多 420 字符）" else "正文（支持 BBCode）",
                chargeHint = state.costInfo.takeIf { it.isNotBlank() },
                warnings = listOfNotNull(state.warning.takeIf { it.isNotBlank() }),
                preview = preview,
                onPreviewChange = { preview = it },
                panelVisible = panelVisible,
                onPanelVisibleChange = { panelVisible = it },
                enabled = !state.preparing && !state.submitting,
                requestBodyFocus = true,
                showToolTabLabels = false,
                toolPagerSwipeEnabled = false,
                pendingInsert = pendingInsert,
                onPendingInsertConsumed = { pendingInsert = null },
                // 话题标签仅在发新主题（PostScreen）提供，回复页不挂分类槽位 → 工具条不显示该按钮
                attachmentPanelSlot = {
                    // 附件三档：本次上传 / 已有附件 / 最近附件（对齐旧 App PostAttachmentFragment + 12.6）
                    AttachmentPanel(
                        pending = pendingList,
                        existing = existingList,
                        busy = attachBusy || state.submitting,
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
                            pendingInsert = recentAttachBbCode(item, size)
                        },
                        onPickWithOutcome = vm::addAttachmentsWithOutcome,
                        onAutoInsertLongImage = { pendingInsert = it },
                    )
                },
                draftApplied = draftApplied,
                onUndoDraft = {
                    // 恢复为 prepare 返回的请求结果，并直接删除数据库草稿
                    title = state.title
                    content = state.prefilled
                    draftApplied = false
                    draftRemovedBaseline = title to content
                    draftExit.skip = true
                    container.appScope.launch { draftRepository.delete(draftKey) }
                },
            )

            if (state.preparing) {
                Text(
                    text = "正在读取楼层内容…",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
    }

    if (showTarget) {
        ReplyTargetDialog(
            kind = kind,
            pid = pid,
            loading = targetLoading,
            post = targetPost,
            user = targetUser,
            groupName = targetGroup,
            attachBase = targetAttachBase,
            error = targetError,
            onRetry = { targetReload += 1 },
            onDismiss = { showTarget = false },
        )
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

    pendingHintMatch?.let { match ->
        PostHintDialog(
            match = match,
            onContinue = {
                pendingHintMatch = null
                vm.submit(content, title)
            },
            onCancel = { pendingHintMatch = null },
        )
    }
}