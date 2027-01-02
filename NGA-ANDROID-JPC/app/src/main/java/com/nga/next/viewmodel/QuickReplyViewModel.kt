package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.app.AppContainer
import com.nga.next.data.PostRepository
import com.nga.next.data.TopicReadCacheRepository
import com.nga.next.ui.bbcode.SelectedQuote
import com.nga.next.ui.bbcode.applySelectedQuote
import com.nga.next.ui.post.AttachmentPick
import com.nga.next.ui.post.AttachmentUploadOutcome
import com.nga.next.ui.post.attachmentExtAllowed
import com.nga.next.ui.post.hiddenParamOf
import com.nga.next.ui.post.PostOptions as AppPostOptions
import com.nga.next.ui.post.smartPostPrefill
import com.nga.next.ui.post.smartPostSubmit
import com.nga.webapi.api.PostApi
import com.nga.webapi.api.TopicReplyApi
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.AttachItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 快速回复弹窗（7.18）的三种形态。 */
enum class QuickReplyKind { REPLY, QUOTE, COMMENT }

/** 弹窗内状态：prepare 预填 → 用户编辑 → submit。 */
data class QuickReplyState(
    val kind: QuickReplyKind = QuickReplyKind.REPLY,
    val pid: Long = 0,
    /** 服务端预填正文（reply 脚手架 / quote 引用块）；空串自己拼。 */
    val prefilled: String = "",
    /** 服务端预填标题（回复 prepare 通常为空，旧 App `etTitle.setText(data.title)` 同源）。 */
    val title: String = "",
    val costInfo: String = "",
    val warning: String = "",
    val preparing: Boolean = true,
    val submitting: Boolean = false,
    val error: String? = null,
    /** 一次性提示（上传成功 / 删除附件结果），宿主 Snackbar 消费。 */
    val message: String? = null,
)

/** 提交成功的一次性事件；与页面生命周期解耦，由当前回复页消费后再清位。 */
data class QuickReplyPosted(val newPid: Long?)

/**
 * 快速回复 VM（7.18）：prepare 预填 → sendPost 提交 → **失效该主题缓存**（§5.8 写操作
 * 失效联动，`topic_read_cache` 按 tid 整组删）→ 经 [onDone] 通知宿主刷新正文页。
 *
 * 回复页对齐旧 App `PostActivity` 的 reply 模式：标题输入、附件面板三档（本次上传 / 已有附件 /
 * 最近附件）、话题标签（主题分类 topic_key）都挂在同一个 prepare 上——prepare 回包里的
 * `auth`/`attach_url`/`attachs` 驱动上传与已有附件，提交时带 `post_subject` 与首轮附件串。
 *
 * 独立 VM：不并进 TopicReadViewModel（该类已被视图模式改造占据），弹窗生命周期内自持。
 * 发言间隔（39:）等失败文案走 [error] 原样透出，不吞。
 */
class QuickReplyViewModel(
    private val replyApi: TopicReplyApi,
    private val cache: TopicReadCacheRepository,
    private val tid: Long,
    private val fid: Long,
    /** 12.6 最近附件 / 上传附件 / 话题标签共用同一套仓库；null 时相关入口静默降级。 */
    private val postRepo: PostRepository? = null,
    /** A06 发帖预填优化开关（默认关）；JVM 单测注入，生产由 Screen 传 `{ SettingsStore.smartPostPrefillOptimize }`。 */
    private val smartPostPrefillEnabled: () -> Boolean = { false },
    /** A06 超长正文自动加引用框开关（默认关）；JVM 单测注入，生产由 Screen 传 `{ SettingsStore.smartPostSubmitOptimize }`。 */
    private val smartPostSubmitEnabled: () -> Boolean = { false },
) : ViewModel() {

    private val _state = MutableStateFlow(QuickReplyState())
    val state: StateFlow<QuickReplyState> = _state.asStateFlow()

    private val _posted = MutableStateFlow<QuickReplyPosted?>(null)
    val posted: StateFlow<QuickReplyPosted?> = _posted.asStateFlow()

    fun consumePosted() {
        _posted.value = null
    }

    /** 回复选项（弹窗确认后回写；贴条不展示选项，默认全关）。 */
    var options: AppPostOptions = AppPostOptions()
        private set

    /** 回写回复选项（弹窗已按回复 / 引用场景过滤禁用项）。 */
    fun setOptions(value: AppPostOptions) {
        options = value
    }

    // ---- prepare 回包里的附件上传参数 ----
    private var resolvedFid: Long = fid
    private var preparedAuth: String = ""
    private var preparedAttachUrl: String? = null

    /** 本轮上传的新附件（提交时 `\t` 拼接回传）。 */
    private val _pendingAttachments = MutableStateFlow<List<PostApi.UploadedAttachment>>(emptyList())
    val pendingAttachments: StateFlow<List<PostApi.UploadedAttachment>> = _pendingAttachments.asStateFlow()

    /** 已有附件（prepare 的 `attachs`，墓碑行已过滤；删除成功即本地移除）。 */
    private val _existingAttachments = MutableStateFlow<List<PostApi.ExistingAttachment>>(emptyList())
    val existingAttachments: StateFlow<List<PostApi.ExistingAttachment>> = _existingAttachments.asStateFlow()

    /** 附件操作中标记（上传/删除共用，按钮禁用）。 */
    val attachmentBusy = MutableStateFlow(false)

    /** 删除已有附件成功后要清理的正文引用路径（宿主按 [consumeRemovedAttachPath] 消费后清位）。 */
    private val _removedAttachPath = MutableStateFlow<String?>(null)
    val removedAttachPath: StateFlow<String?> = _removedAttachPath.asStateFlow()

    fun consumeRemovedAttachPath() {
        _removedAttachPath.value = null
    }

    /** 版面话题标签（topic_key）；面板点选后插入标题前缀（对齐旧 App `ON_CLICK_TOPIC_KEY`）。 */
    private val _topicKeys = MutableStateFlow<List<PostApi.TopicKey>>(emptyList())
    val topicKeys: StateFlow<List<PostApi.TopicKey>> = _topicKeys.asStateFlow()

    private val _topicKeysLoaded = MutableStateFlow(false)
    val topicKeysLoaded: StateFlow<Boolean> = _topicKeysLoaded.asStateFlow()

    /** 记录本次打开携带的选中引用，保证同一楼切换普通引用 / 选区引用时会重新 prepare。 */
    private var openedQuote: SelectedQuote? = null

    fun open(pid: Long, kind: QuickReplyKind, quoteSelection: SelectedQuote? = null) {
        if (_state.value.pid == pid && _state.value.kind == kind && openedQuote == quoteSelection && !_state.value.preparing) return
        openedQuote = quoteSelection
        // 切换回复目标时复位附件与标签状态，避免串到上一楼
        _pendingAttachments.value = emptyList()
        _existingAttachments.value = emptyList()
        _removedAttachPath.value = null
        preparedAuth = ""
        preparedAttachUrl = null
        resolvedFid = fid
        _state.value = QuickReplyState(kind = kind, pid = pid)
        viewModelScope.launch {
            runCatching {
                replyApi.prepare(
                    action = when (kind) {
                        QuickReplyKind.REPLY -> TopicReplyApi.QuickAction.REPLY
                        QuickReplyKind.QUOTE -> TopicReplyApi.QuickAction.QUOTE
                        QuickReplyKind.COMMENT -> TopicReplyApi.QuickAction.COMMENT
                    },
                    fid = fid,
                    tid = tid,
                    pid = pid,
                    comment = kind == QuickReplyKind.COMMENT,
                )
            }
                .onSuccess { p ->
                    resolvedFid = p.fid.takeIf { it > 0 } ?: fid
                    preparedAuth = p.auth
                    preparedAttachUrl = p.attachUrl.takeIf { it.isNotBlank() }
                    _existingAttachments.value = p.existing
                    val base = smartPostPrefill(p.content, smartPostPrefillEnabled())
                    val prefilled = if (kind == QuickReplyKind.QUOTE && quoteSelection != null) {
                        applySelectedQuote(base, quoteSelection, tid = tid, pid = pid)
                    } else {
                        base
                    }
                    _state.value = _state.value.copy(
                        prefilled = prefilled,
                        title = p.title,
                        costInfo = p.costInfo,
                        warning = p.warning,
                        preparing = false,
                    )
                }
                .onFailure { e ->
                    _state.value = _state.value.copy(preparing = false, error = e.userMessage())
                }
        }
    }

    // ---- 附件（对齐旧 App PostAttachmentUploadFragment / UploadedAttachmentAdapter）----

    /** 上传新附件（12.4）：一次可多选，按顺序串行上传；校验扩展名后 multipart 到 attachUrl。 */
    fun addAttachment(fileName: String, bytes: ByteArray, contentType: String) {
        addAttachments(listOf(AttachmentPick(fileName, bytes, contentType)))
    }

    fun addAttachments(files: List<AttachmentPick>) {
        if (files.isEmpty() || attachmentBusy.value) return
        val repo = postRepo ?: return
        attachmentBusy.value = true
        viewModelScope.launch {
            var failed = 0
            for (file in files) {
                if (!attachmentExtAllowed(file.fileName)) {
                    failed += 1
                    _state.value = _state.value.copy(
                        error = "不支持的附件格式：${file.fileName}（仅支持 jpg/jpeg/png/gif/mp3/mp4/zip）",
                    )
                    continue
                }
                runCatching {
                    val attachUrl = preparedAttachUrl
                        ?: throw NgaApiException.ApiError(null, null, "缺少附件上传地址")
                    repo.uploadAttachment(attachUrl, preparedAuth, resolvedFid, file.fileName, file.bytes, file.contentType)
                }
                    .onSuccess { up ->
                        _pendingAttachments.value = _pendingAttachments.value + up
                        _state.value = _state.value.copy(error = null, message = "已上传：${up.name}")
                    }
                    .onFailure {
                        failed += 1
                        _state.value = _state.value.copy(error = it.userMessage())
                    }
            }
            if (files.size > 1 && failed == 0) {
                _state.value = _state.value.copy(message = "已上传 ${files.size} 个附件")
            }
            attachmentBusy.value = false
        }
    }

    /**
     * 长图裁剪上传用（2027-01）：按顺序串行上传，**任一项失败立即停止**，已成功的保留在附件列表；
     * 通过 [onFinished] 回传成功前缀（顺序与入参一致）、是否中止与失败文案。
     */
    fun addAttachmentsWithOutcome(
        files: List<AttachmentPick>,
        onFinished: (AttachmentUploadOutcome) -> Unit,
    ) {
        if (files.isEmpty()) {
            onFinished(AttachmentUploadOutcome(emptyList(), false, null))
            return
        }
        if (attachmentBusy.value) {
            onFinished(AttachmentUploadOutcome(emptyList(), true, "正在上传其他附件，请稍后再试"))
            return
        }
        val repo = postRepo
        if (repo == null) {
            onFinished(AttachmentUploadOutcome(emptyList(), true, "当前场景不支持附件上传"))
            return
        }
        attachmentBusy.value = true
        viewModelScope.launch {
            val uploaded = mutableListOf<PostApi.UploadedAttachment>()
            var error: String? = null
            for ((i, file) in files.withIndex()) {
                if (!attachmentExtAllowed(file.fileName)) {
                    error = "不支持的附件格式：${file.fileName}（仅支持 jpg/jpeg/png/gif/mp3/mp4/zip）"
                    _state.value = _state.value.copy(error = error)
                    break
                }
                val result = runCatching {
                    val attachUrl = preparedAttachUrl
                        ?: throw NgaApiException.ApiError(null, null, "缺少附件上传地址")
                    repo.uploadAttachment(attachUrl, preparedAuth, resolvedFid, file.fileName, file.bytes, file.contentType)
                }
                val up = result.getOrNull()
                if (up == null) {
                    val why = result.exceptionOrNull()?.userMessage() ?: "未知错误"
                    error = if (files.size > 1) {
                        "第 ${i + 1}/${files.size} 个附件上传失败：$why（已上传的 ${uploaded.size} 个保留在附件列表）"
                    } else {
                        why
                    }
                    _state.value = _state.value.copy(error = error)
                    break
                }
                _pendingAttachments.value = _pendingAttachments.value + up
                uploaded += up
                _state.value = _state.value.copy(error = null, message = "已上传：${up.name}")
            }
            if (error == null && files.size > 1) {
                _state.value = _state.value.copy(message = "已上传 ${files.size} 个附件")
            }
            attachmentBusy.value = false
            onFinished(AttachmentUploadOutcome(uploaded, error != null, error))
        }
    }

    /** 移除待提交的新附件（本地操作；临时文件由服务端数分钟后自动清理）。 */
    fun removePending(item: PostApi.UploadedAttachment) {
        _pendingAttachments.value = _pendingAttachments.value - item
    }

    /** 删除已随帖发布的附件（12.4）：成功后从本地列表移除，并交宿主清理正文引用。 */
    fun deleteExisting(item: PostApi.ExistingAttachment) {
        val repo = postRepo ?: return
        if (attachmentBusy.value) return
        attachmentBusy.value = true
        viewModelScope.launch {
            runCatching { repo.deleteAttachment(item.name, tid, _state.value.pid) }
                .onSuccess {
                    _existingAttachments.value = _existingAttachments.value - item
                    _removedAttachPath.value = item.attachurl
                    _state.value = _state.value.copy(message = it.ifBlank { "已删除" })
                }
                .onFailure { _state.value = _state.value.copy(error = it.userMessage()) }
            attachmentBusy.value = false
        }
    }

    /** 拉版面话题标签（topic_key，幂等；失败静默空表，不阻塞回复）。 */
    fun loadTopicKeys() {
        val repo = postRepo ?: return
        if (_topicKeysLoaded.value) return
        _topicKeysLoaded.value = true
        viewModelScope.launch {
            runCatching { repo.topicKeys(resolvedFid) }
                .onSuccess { _topicKeys.value = it }
        }
    }

    // 12.6 最近附件：回复页也能复用「最近上传过的附件」（官方 web JS 同样只在回复/编辑模式出这一行）。
    // 四态与 `EditViewModel` 同口径——显式点击才请求、失败可重试、空列表不打断表单。
    private val _recentAttach = MutableStateFlow<List<AttachItem>>(emptyList())
    val recentAttach: StateFlow<List<AttachItem>> = _recentAttach.asStateFlow()

    private val _recentAttachLoading = MutableStateFlow(false)
    val recentAttachLoading: StateFlow<Boolean> = _recentAttachLoading.asStateFlow()

    private val _recentAttachLoaded = MutableStateFlow(false)
    val recentAttachLoaded: StateFlow<Boolean> = _recentAttachLoaded.asStateFlow()

    private val _recentAttachError = MutableStateFlow<String?>(null)
    val recentAttachError: StateFlow<String?> = _recentAttachError.asStateFlow()

    /** 拉最近附件（幂等：加载中/已成功都不重复请求；失败清 loaded 以便重试）。 */
    fun loadRecentAttach() {
        val repo = postRepo ?: return
        if (_recentAttachLoading.value || _recentAttachLoaded.value) return
        _recentAttachLoading.value = true
        _recentAttachError.value = null
        viewModelScope.launch {
            runCatching { repo.recentAttach(tid) }
                .onSuccess {
                    _recentAttach.value = it
                    _recentAttachLoaded.value = true
                }
                .onFailure {
                    // 接口层已把失败收敛成空列表，走到这里说明是更外层的意外（如取消）：
                    // 仍然给一条可读文案，不让用户看到「点了没反应」
                    _recentAttachError.value = "最近附件加载失败，可重试"
                    _recentAttachLoaded.value = false
                }
            _recentAttachLoading.value = false
        }
    }

    /** 复位最近附件四态（切换楼层的回复目标时用，避免串到上一楼）。 */
    fun clearRecentAttach() {
        _recentAttach.value = emptyList()
        _recentAttachLoading.value = false
        _recentAttachLoaded.value = false
        _recentAttachError.value = null
    }

    fun submit(content: String, title: String = "") {
        val s = _state.value
        if (s.submitting || s.preparing) return
        val text = content.trim()
        if (text.isEmpty()) {
            _state.value = s.copy(error = "内容不能为空")
            return
        }
        // 贴条 420 字符上限（web-vite 同口径）；回复/引用由服务端按 GBK byte 校验
        if (s.kind == QuickReplyKind.COMMENT && text.length > 420) {
            _state.value = s.copy(error = "贴条最长 420 字符（当前 ${text.length}）")
            return
        }
        _state.value = s.copy(submitting = true, error = null)
        val apiOptions = PostApi.PostOptions(
            // 回复/引用没有既有隐藏态：勾选 → hidden=1，未勾选 → 不下发（贴条由接口层排除）
            hidden = hiddenParamOf(initiallyHidden = false, checked = options.hidden),
            anonymous = options.anonymous,
            replyOnce = options.replyOnce,
            followPush = options.followPush,
        )
        val pending = _pendingAttachments.value
        viewModelScope.launch {
            runCatching {
                replyApi.send(
                    action = when (s.kind) {
                        QuickReplyKind.REPLY -> TopicReplyApi.QuickAction.REPLY
                        QuickReplyKind.QUOTE -> TopicReplyApi.QuickAction.QUOTE
                        QuickReplyKind.COMMENT -> TopicReplyApi.QuickAction.COMMENT
                    },
                    fid = resolvedFid,
                    tid = tid,
                    pid = s.pid,
                    comment = s.kind == QuickReplyKind.COMMENT,
                    content = smartPostSubmit(text, smartPostSubmitEnabled()),
                    options = apiOptions,
                    title = title.trim(),
                    attachmentsRaw = pending.takeIf { it.isNotEmpty() }?.joinToString("\t") { it.attachmentsRaw },
                    checkRaw = pending.takeIf { it.isNotEmpty() }?.joinToString("\t") { it.attachmentsCheck },
                )
            }
                .onSuccess { result ->
                    if (result.success) {
                        // §5.8：写操作成功 → 该主题缓存整组失效，宿主刷新走 force 重新拉页
                        viewModelScope.launch { cache.invalidateTopic(tid) }
                        // 清空旧状态并置回 preparing=true：同一楼层再次进入会复用本 VM，
                        // open() 看到 preparing=true 会重新 prepare；同时清除上一次的“发布中”与旧正文。
                        _state.value = QuickReplyState(kind = s.kind, pid = s.pid)
                        _posted.value = QuickReplyPosted(result.newPid)
                    } else {
                        _state.value = s.copy(submitting = false, error = result.message.ifBlank { "提交失败" })
                    }
                }
                .onFailure { e ->
                    _state.value = s.copy(submitting = false, error = e.userMessage())
                }
        }
    }

    fun consumeMessage() {
        _state.value = _state.value.copy(message = null)
    }

    companion object {
        /** 弹窗工厂：依赖自建（AppContainer 未加字段，导航挂载由 HomeScreen 统一合并）。 */
        fun factory(
            container: AppContainer,
            tid: Long,
            fid: Long,
            smartPostPrefillEnabled: () -> Boolean = { false },
            smartPostSubmitEnabled: () -> Boolean = { false },
        ): QuickReplyViewModel =
            QuickReplyViewModel(
                replyApi = TopicReplyApi(container.ngaClient),
                cache = container.topicReadCache,
                tid = tid,
                fid = fid,
                // 12.6 最近附件 / 12.4 上传附件 / 话题标签走与发帖、编辑同一套仓库
                postRepo = com.nga.next.data.DefaultPostRepository(com.nga.webapi.api.PostApi(container.ngaClient)),
                smartPostPrefillEnabled = smartPostPrefillEnabled,
                smartPostSubmitEnabled = smartPostSubmitEnabled,
            )
    }
}