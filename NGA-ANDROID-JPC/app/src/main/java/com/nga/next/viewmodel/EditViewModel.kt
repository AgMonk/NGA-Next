package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.PostRepository
import com.nga.next.ui.post.AttachmentPick
import com.nga.next.ui.post.AttachmentUploadOutcome
import com.nga.next.ui.post.attachmentExtAllowed
import com.nga.next.ui.post.hiddenParamOf
import com.nga.next.ui.post.optionEnabled
import com.nga.next.ui.post.PostOptions as AppPostOptions
import com.nga.next.ui.post.smartPostPrefill
import com.nga.next.ui.post.smartPostSubmit
import com.nga.bbscode.decodeHtmlEntities
import com.nga.webapi.api.PostApi
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.AttachItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface EditUiState {
    data object Loading : EditUiState

    /**
     * 编辑器就绪。[appendMode] 非 null = **超时续写态**（服务端裁决）：正文框只填追加部分、
     * [contentOrg] 给只读预览、「末尾/开头」单选（§实测补充 2026-12-10：两项都有效，
     * 服务端自动插 `===时间===` 分隔线，客户端不要自己带时间戳）。
     */
    data class Ready(
        val fid: Long,
        val subject: String,
        val content: String,
        val contentOrg: String,
        val appendMode: Int?,
    ) : EditUiState

    /** 保存成功：[newPid] 从跳转链接解析（解析不到为 null）。 */
    data class Success(val message: String, val newPid: Long?) : EditUiState

    data class Error(val message: String, val needLogin: Boolean = false) : EditUiState
}

/**
 * 编辑主题/回复 VM（12.3）：prepareModify 预填 → 修改/追加 → sendModify 保存。
 * 超时续写态（appendMode 非 null）下 [appendAtEnd] 可切换 1/2；正常编辑恒 null。
 */
class EditViewModel(
    private val repo: PostRepository,
    private val tid: Long,
    private val pid: Long,
    /** A06 发帖预填优化开关（默认关）；JVM 单测注入，生产由 Screen 传 `{ SettingsStore.smartPostPrefillOptimize }`。 */
    private val smartPostPrefillEnabled: () -> Boolean = { false },
    /** A06 超长正文自动加引用框开关（默认关）；JVM 单测注入，生产由 Screen 传 `{ SettingsStore.smartPostSubmitOptimize }`。 */
    private val smartPostSubmitEnabled: () -> Boolean = { false },
) : ViewModel() {

    private val _uiState = MutableStateFlow<EditUiState>(EditUiState.Loading)
    val uiState: StateFlow<EditUiState> = _uiState.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    /** 编辑内容（VM 持有，避免旋转丢失）。 */
    var subject: String = ""
        private set
    var content: String = ""
        private set

    /** 本轮上传的新附件（提交时 `\t` 拼接回传；modify 是追加语义，不带也不删已有）。 */
    private val _pendingAttachments = MutableStateFlow<List<PostApi.UploadedAttachment>>(emptyList())
    val pendingAttachments: StateFlow<List<PostApi.UploadedAttachment>> = _pendingAttachments.asStateFlow()

    /** 已随帖发布的附件（Ready 后从 prepared.existing 拷出；删除成功即本地移除）。 */
    private val _existingAttachments = MutableStateFlow<List<PostApi.ExistingAttachment>>(emptyList())
    val existingAttachments: StateFlow<List<PostApi.ExistingAttachment>> = _existingAttachments.asStateFlow()

    /** 最近附件（12.6）：附件区「最近附件」入口懒加载，供复用插入正文。 */
    private val _recentAttach = MutableStateFlow<List<AttachItem>>(emptyList())
    val recentAttach: StateFlow<List<AttachItem>> = _recentAttach.asStateFlow()

    /** 最近附件请求中标记（行内进度 + 按钮禁用）。 */
    private val _recentAttachLoading = MutableStateFlow(false)
    val recentAttachLoading: StateFlow<Boolean> = _recentAttachLoading.asStateFlow()

    /** 最近附件已成功加载（幂等：已加载不重复请求；失败清掉以便「重试」再进）。 */
    private val _recentAttachLoaded = MutableStateFlow(false)
    val recentAttachLoaded: StateFlow<Boolean> = _recentAttachLoaded.asStateFlow()

    /** 最近附件失败文案；空列表与失败在 UI 上提示一致，不阻塞表单。 */
    private val _recentAttachError = MutableStateFlow<String?>(null)
    val recentAttachError: StateFlow<String?> = _recentAttachError.asStateFlow()

    /** 附件操作中标记（上传/删除共用，按钮禁用）。 */
    val attachmentBusy = MutableStateFlow(false)

    /** 正文被 VM 改写（删附件清引用）后的修订号；宿主据此回填受控输入框。 */
    private val _contentRevision = MutableStateFlow(0)
    val contentRevision: StateFlow<Int> = _contentRevision.asStateFlow()

    /** 发帖选项（弹窗确认后回写；编辑态禁用项已由弹窗过滤，默认全关）。 */
    var options: AppPostOptions = AppPostOptions()
        private set

    /** 准备回包回显的初始隐藏态（`prepare modify` 的 `hidden` / `if_hidden="1"`）；用于折算提交三态。 */
    var initiallyHidden: Boolean = false
        private set

    private var ready: EditUiState.Ready? = null
    private var appendAtEnd: Boolean = true // 超时续写位置，默认末尾（1）
    private var submitting: Boolean = false

    init {
        load()
    }

    fun updateSubject(value: String) {
        if (ready?.appendMode == null) subject = value // 超时续写不改编标题
    }

    fun updateContent(value: String) {
        content = value
    }

    fun setAppendAtEnd(end: Boolean) {
        appendAtEnd = end
    }

    fun isAppendAtEnd(): Boolean = appendAtEnd

    /** 回写发帖选项（编辑态只有隐藏可用：匿名 / 单贴 / 同步动态一律按禁用归 false）。 */
    fun setOptions(value: AppPostOptions) {
        options = optionEnabled(value, isNewTopic = false, isEditing = true)
    }

    /** 上传新附件（12.4）：一次可多选，按顺序串行上传；modify 的 auth/attachUrl 来自 prepare 响应。 */
    fun addAttachment(fileName: String, bytes: ByteArray, contentType: String) {
        addAttachments(listOf(AttachmentPick(fileName, bytes, contentType)))
    }

    fun addAttachments(files: List<AttachmentPick>) {
        if (files.isEmpty() || attachmentBusy.value) return
        val r = ready ?: return
        attachmentBusy.value = true
        viewModelScope.launch {
            var failed = 0
            for (file in files) {
                if (!attachmentExtAllowed(file.fileName)) {
                    failed += 1
                    _message.value = "不支持的附件格式：${file.fileName}（仅支持 jpg/jpeg/png/gif/mp3/mp4/zip）"
                    continue
                }
                runCatching {
                    val attachUrl = preparedAttachUrl
                        ?: throw NgaApiException.ApiError(null, null, "缺少附件上传地址")
                    repo.uploadAttachment(attachUrl, preparedAuth, r.fid, file.fileName, file.bytes, file.contentType)
                }
                    .onSuccess { up ->
                        _pendingAttachments.value = _pendingAttachments.value + up
                        _message.value = "已上传：${up.name}"
                    }
                    .onFailure {
                        failed += 1
                        _message.value = it.userMessage()
                    }
            }
            if (files.size > 1 && failed == 0) {
                _message.value = "已上传 ${files.size} 个附件"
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
        val r = ready
        if (r == null) {
            onFinished(AttachmentUploadOutcome(emptyList(), true, "编辑准备未就绪，请稍后再试"))
            return
        }
        attachmentBusy.value = true
        viewModelScope.launch {
            val uploaded = mutableListOf<PostApi.UploadedAttachment>()
            var error: String? = null
            for ((i, file) in files.withIndex()) {
                if (!attachmentExtAllowed(file.fileName)) {
                    error = "不支持的附件格式：${file.fileName}（仅支持 jpg/jpeg/png/gif/mp3/mp4/zip）"
                    _message.value = error
                    break
                }
                val result = runCatching {
                    val attachUrl = preparedAttachUrl
                        ?: throw NgaApiException.ApiError(null, null, "缺少附件上传地址")
                    repo.uploadAttachment(attachUrl, preparedAuth, r.fid, file.fileName, file.bytes, file.contentType)
                }
                val up = result.getOrNull()
                if (up == null) {
                    val why = result.exceptionOrNull()?.userMessage() ?: "未知错误"
                    error = if (files.size > 1) {
                        "第 ${i + 1}/${files.size} 个附件上传失败：$why（已上传的 ${uploaded.size} 个保留在附件列表）"
                    } else {
                        why
                    }
                    _message.value = error
                    break
                }
                _pendingAttachments.value = _pendingAttachments.value + up
                uploaded += up
                _message.value = "已上传：${up.name}"
            }
            if (error == null && files.size > 1) {
                _message.value = "已上传 ${files.size} 个附件"
            }
            attachmentBusy.value = false
            onFinished(AttachmentUploadOutcome(uploaded, error != null, error))
        }
    }

    /** 移除待提交的新附件（本地操作；临时文件由服务端数分钟后自动清理）。 */
    fun removePending(item: PostApi.UploadedAttachment) {
        _pendingAttachments.value = _pendingAttachments.value - item
    }

    /**
     * 删除已随帖发布的附件（12.4）：服务端裁决（超时楼「可增不可删」——拒绝原话透传给用户，
     * 不做前端预判拦截，§实测补充 2026-12-11）；成功后从本地列表移除。
     */
    fun deleteExisting(item: PostApi.ExistingAttachment) {
        if (attachmentBusy.value) return
        attachmentBusy.value = true
        viewModelScope.launch {
            runCatching { repo.deleteAttachment(item.name, tid, pid) }
                .onSuccess {
                    _existingAttachments.value = _existingAttachments.value - item
                    // 对齐旧 App ON_DELETED_ATTACHMENT：删除成功后把正文里该附件的所有引用一并移除
                    content = com.nga.next.ui.post.removeAttachReferences(content, item.attachurl)
                    _contentRevision.value += 1
                    _message.value = it.ifBlank { "已删除" }
                }
                .onFailure { _message.value = it.userMessage() }
            attachmentBusy.value = false
        }
    }

    private var preparedAuth: String = ""
    private var preparedAttachUrl: String? = null

    /**
     * 拉取最近附件（12.6）：幂等——已加载 / 请求中不重复发请求；失败落 [_recentAttachError] 并
     * 清 loaded，UI 可点「重试」再进。只读查询，失败 / 空列表都不打断发帖表单。
     */
    fun loadRecentAttach() {
        if (_recentAttachLoading.value || _recentAttachLoaded.value) return
        _recentAttachLoading.value = true
        viewModelScope.launch {
            runCatching { repo.recentAttach(tid) }
                .onSuccess { list ->
                    _recentAttach.value = list
                    _recentAttachError.value = null
                    _recentAttachLoaded.value = true
                }
                .onFailure {
                    // 辅助信息：失败与空列表提示一致（接口层本身也静默降级为空列表）
                    _recentAttach.value = emptyList()
                    _recentAttachError.value = it.userMessage()
                    _recentAttachLoaded.value = false
                }
            _recentAttachLoading.value = false
        }
    }

    /** 清空最近附件状态（退出表单 / 切换主题时用）。 */
    fun clearRecentAttach() {
        _recentAttach.value = emptyList()
        _recentAttachLoading.value = false
        _recentAttachLoaded.value = false
        _recentAttachError.value = null
    }

    fun submit() {
        if (submitting) return
        val r = ready ?: return
        val s = subject.trim()
        val c = content.trim()
        when {
            // 标题非空仅约束主题主楼（编辑主题标题）；回复楼层 / 续写态标题可空（与旧 App 一致，非新主题不强制标题）
            r.appendMode == null && pid == 0L && s.isEmpty() -> _message.value = "标题不能为空"
            c.isEmpty() -> _message.value =
                if (r.appendMode != null) "要追加的内容不能为空" else "正文不能为空"

            else -> {
                submitting = true
                viewModelScope.launch {
                    runCatching {
                        val att = _pendingAttachments.value
                        // 编辑态只有「隐藏」可用，禁用项提交前再收敛一次
                        val sanitized = optionEnabled(options, isNewTopic = false, isEditing = true)
                        val apiOptions = PostApi.PostOptions(
                            // 隐藏三态：初始隐藏态来自 prepare，勾选改变才下发 1（隐藏）/ 2（取消隐藏）
                            hidden = hiddenParamOf(initiallyHidden, sanitized.hidden),
                            anonymous = sanitized.anonymous,
                            replyOnce = sanitized.replyOnce,
                            followPush = sanitized.followPush,
                        )
                        repo.sendModify(
                            tid,
                            pid,
                            r.fid,
                            s,
                            smartPostSubmit(c, smartPostSubmitEnabled()),
                            r.appendMode?.let { if (appendAtEnd) 1 else 2 },
                            // modify 是追加语义：只回传本次新增的附件串（不带也不删已有，§实测补充）
                            attachmentsRaw = att.takeIf { it.isNotEmpty() }?.joinToString("\t") { it.attachmentsRaw },
                            checkRaw = att.takeIf { it.isNotEmpty() }?.joinToString("\t") { it.attachmentsCheck },
                            options = apiOptions,
                        )
                    }
                        .onSuccess { result ->
                            if (result.success) {
                                _uiState.value = EditUiState.Success(result.message.ifBlank { "编辑完毕" }, result.newPid)
                            } else {
                                _message.value = result.message
                            }
                        }
                        .onFailure { _message.value = it.userMessage() }
                    submitting = false
                }
            }
        }
    }

    fun consumeMessage() {
        _message.value = null
    }

    private fun load() {
        _uiState.value = EditUiState.Loading
        viewModelScope.launch {
            runCatching {
                val p = repo.prepareModify(tid, pid)
                preparedAuth = p.auth
                preparedAttachUrl = p.attachUrl
                initiallyHidden = p.hidden
                EditUiState.Ready(
                    fid = p.fid,
                    // prepareModify 回包的标题 / 正文 / 原文仍是 HTML 转义态，预填前统一反转义（12.12）
                    subject = decodeHtmlEntities(p.subject),
                    content = smartPostPrefill(decodeHtmlEntities(p.content), smartPostPrefillEnabled()),
                    contentOrg = decodeHtmlEntities(p.contentOrg),
                    appendMode = p.modifyAppend,
                ).also { _existingAttachments.value = p.existing }
            }
                .onSuccess { ready ->
                    subject = ready.subject
                    content = ready.content
                    // 编辑回显：已隐藏帖的选项默认勾选「隐藏」
                    options = AppPostOptions(hidden = initiallyHidden)
                    this@EditViewModel.ready = ready
                    _uiState.value = ready
                }
                .onFailure {
                    _uiState.value = when (it) {
                        is NgaApiException.NotLoggedIn -> EditUiState.Error(it.detail ?: "未登录", needLogin = true)
                        else -> EditUiState.Error(it.userMessage())
                    }
                }
        }
    }
}
