package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.PostRepository
import com.nga.next.ui.post.AttachmentPick
import com.nga.next.ui.post.AttachmentUploadOutcome
import com.nga.next.ui.post.attachmentExtAllowed
import com.nga.next.ui.post.hiddenParamOf
import com.nga.next.ui.post.PostOptions as AppPostOptions
import com.nga.next.ui.post.smartPostSubmit
import com.nga.webapi.api.PostApi
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.AttachItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface PostUiState {
    data object Loading : PostUiState

    /** 编辑器就绪：计费说明 + 分类表已拿到。 */
    data class Ready(
        val forumName: String,
        val costInfo: String,
        val warning: String,
        val keys: List<PostApi.TopicKey>,
    ) : PostUiState

    /** 发送成功：`newTid` 可空（服务端没给就跳不了）。 */
    data class Success(val message: String, val newTid: Long?) : PostUiState

    data class Error(val message: String, val needLogin: Boolean = false) : PostUiState
}

/**
 * 新主题编辑器 VM（12.1/12.2/12.5）：
 * - 进入先 `prepareNew`（拿计费说明/版面名）+ `topicKeys`（分类，可选增强）；
 * - **分类是标题前缀**：官方把选中分类名（自带 `[名称]` 形态）拼在 `post_subject` 前面，
 *   服务端按前缀校验；**灰底分类为强制**，未选时提交前拦截（post.js:3156-3168）；
 * - 正文长度服务端按 GBK 字节校验 6~65530，客户端只做非空提示，长度/编码交服务端裁决；
 * - 发送成功（`__MESSAGE[0]` 空）即 [PostUiState.Success]，`newTid` 给宿主跳转。
 */
class PostViewModel(
    private val repo: PostRepository,
    private val fid: Long,
    /** A06 超长正文自动加引用框开关（默认关）；JVM 单测注入，生产由 Screen 传 `{ SettingsStore.smartPostSubmitOptimize }`。 */
    private val smartPostSubmitEnabled: () -> Boolean = { false },
) : ViewModel() {

    private val _uiState = MutableStateFlow<PostUiState>(PostUiState.Loading)
    val uiState: StateFlow<PostUiState> = _uiState.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    /** 编辑内容（VM 持有，避免旋转丢失）。 */
    var subject: String = ""
        private set
    var content: String = ""
        private set
    var selectedKey: PostApi.TopicKey? = null
        private set

    /** 本轮上传成功的附件（提交时把 `attachmentsRaw`/`checkRaw` 原样回传，12.4）。 */
    private val _attachments = MutableStateFlow<List<PostApi.UploadedAttachment>>(emptyList())
    val attachments: StateFlow<List<PostApi.UploadedAttachment>> = _attachments.asStateFlow()

    /** 发帖选项（弹窗确认后回写；默认全关）。 */
    var options: AppPostOptions = AppPostOptions()
        private set

    /** 附件上传中标记（按钮禁用）。 */
    val uploading = MutableStateFlow(false)

    private var submitting: Boolean = false

    init {
        load()
    }

    fun updateSubject(value: String) {
        subject = value
    }

    fun updateContent(value: String) {
        content = value
    }

    fun selectKey(key: PostApi.TopicKey?) {
        selectedKey = key
    }

    /** 回写发帖选项（弹窗已按新主题场景过滤禁用项）。 */
    fun setOptions(value: AppPostOptions) {
        options = value
    }

    /** 上传附件（12.4）：支持一次选择多个，按选择顺序串行上传，成功后依次入列。 */
    fun addAttachment(fileName: String, bytes: ByteArray, contentType: String) {
        addAttachments(listOf(AttachmentPick(fileName, bytes, contentType)))
    }

    fun addAttachments(files: List<AttachmentPick>) {
        if (files.isEmpty() || uploading.value) return
        uploading.value = true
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
                        ?: throw NgaApiException.ApiError(null, null, "缺少附件上传地址（prepare 未就绪）")
                    repo.uploadAttachment(
                        attachUrl = attachUrl,
                        auth = preparedAuth,
                        fid = fid,
                        fileName = file.fileName,
                        bytes = file.bytes,
                        contentType = file.contentType,
                    )
                }
                    .onSuccess { up ->
                        _attachments.value = _attachments.value + up
                        _message.value = "已上传：${up.name}（随帖发布前为临时文件）"
                    }
                    .onFailure {
                        failed += 1
                        _message.value = it.userMessage()
                    }
            }
            if (files.size > 1 && failed == 0) {
                _message.value = "已上传 ${files.size} 个附件"
            }
            uploading.value = false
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
        if (uploading.value) {
            onFinished(AttachmentUploadOutcome(emptyList(), true, "正在上传其他附件，请稍后再试"))
            return
        }
        uploading.value = true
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
                        ?: throw NgaApiException.ApiError(null, null, "缺少附件上传地址（prepare 未就绪）")
                    repo.uploadAttachment(
                        attachUrl = attachUrl,
                        auth = preparedAuth,
                        fid = fid,
                        fileName = file.fileName,
                        bytes = file.bytes,
                        contentType = file.contentType,
                    )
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
                _attachments.value = _attachments.value + up
                uploaded += up
                _message.value = "已上传：${up.name}（随帖发布前为临时文件）"
            }
            if (error == null && files.size > 1) {
                _message.value = "已上传 ${files.size} 个附件"
            }
            uploading.value = false
            onFinished(AttachmentUploadOutcome(uploaded, error != null, error))
        }
    }

    /** 从提交列表移除（临时文件由服务端数分钟后自动清理）。 */
    fun removeAttachment(item: PostApi.UploadedAttachment) {
        _attachments.value = _attachments.value - item
    }

    // 12.6 最近附件：新主题页与回复 / 编辑同样提供「最近附件」档（新帖 tid 传 0）。
    // 四态口径与 EditViewModel / QuickReplyViewModel 一致：显式点开才请求、失败可重试。
    private val _recentAttach = MutableStateFlow<List<AttachItem>>(emptyList())
    val recentAttach: StateFlow<List<AttachItem>> = _recentAttach.asStateFlow()

    private val _recentAttachLoading = MutableStateFlow(false)
    val recentAttachLoading: StateFlow<Boolean> = _recentAttachLoading.asStateFlow()

    private val _recentAttachLoaded = MutableStateFlow(false)
    val recentAttachLoaded: StateFlow<Boolean> = _recentAttachLoaded.asStateFlow()

    private val _recentAttachError = MutableStateFlow<String?>(null)
    val recentAttachError: StateFlow<String?> = _recentAttachError.asStateFlow()

    /** 拉最近附件（幂等：加载中/已成功不重复请求；失败清 loaded 以便重试）。新帖 tid=0。 */
    fun loadRecentAttach() {
        if (_recentAttachLoading.value || _recentAttachLoaded.value) return
        _recentAttachLoading.value = true
        _recentAttachError.value = null
        viewModelScope.launch {
            runCatching { repo.recentAttach(0L) }
                .onSuccess {
                    _recentAttach.value = it
                    _recentAttachLoaded.value = true
                }
                .onFailure {
                    _recentAttach.value = emptyList()
                    _recentAttachError.value = it.userMessage()
                    _recentAttachLoaded.value = false
                }
            _recentAttachLoading.value = false
        }
    }

    private var preparedAttachUrl: String? = null
    private var preparedAuth: String = ""

    fun submit() {
        if (submitting) return
        val ready = _uiState.value as? PostUiState.Ready ?: return
        val s = subject.trim()
        val c = content.trim()
        when {
            s.isEmpty() -> _message.value = "标题不能为空"
            c.isEmpty() -> _message.value = "正文不能为空"
            // 灰底 = 版面强制分类（post.js:3156-3168）
            ready.keys.any { it.gray } && selectedKey == null ->
                _message.value = "该版面需要选择一个分类"

            else -> {
                submitting = true
                viewModelScope.launch {
                    runCatching {
                        val full = selectedKey?.let { it.name + s } ?: s
                        val att = _attachments.value
                        val apiOptions = PostApi.PostOptions(
                            // 新主题没有既有隐藏态：勾选 → hidden=1，未勾选 → 不下发
                            hidden = hiddenParamOf(initiallyHidden = false, checked = options.hidden),
                            anonymous = options.anonymous,
                            replyOnce = options.replyOnce,
                            followPush = options.followPush,
                        )
                        // 多附件官方按 \t 拼接（§实测补充 2026-12-10 晚 4）
                        repo.sendNew(
                            fid,
                            full,
                            smartPostSubmit(c, smartPostSubmitEnabled()),
                            attachmentsRaw = att.takeIf { it.isNotEmpty() }?.joinToString("\t") { it.attachmentsRaw },
                            checkRaw = att.takeIf { it.isNotEmpty() }?.joinToString("\t") { it.attachmentsCheck },
                            options = apiOptions,
                        )
                    }
                        .onSuccess { r ->
                            if (r.success) {
                                _uiState.value = PostUiState.Success(r.message.ifBlank { "发贴完毕" }, r.newTid)
                            } else {
                                _message.value = r.message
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
        _uiState.value = PostUiState.Loading
        viewModelScope.launch {
            runCatching {
                val prepared = repo.prepareNew(fid)
                val keys = repo.topicKeys(fid)
                preparedAttachUrl = prepared.attachUrl
                preparedAuth = prepared.auth
                PostUiState.Ready(
                    forumName = prepared.forumName.ifBlank { "版面 $fid" },
                    costInfo = prepared.costInfo,
                    warning = prepared.warning,
                    keys = keys,
                )
            }
                .onSuccess { _uiState.value = it }
                .onFailure {
                    _uiState.value = when (it) {
                        is NgaApiException.NotLoggedIn -> PostUiState.Error(it.detail ?: "未登录", needLogin = true)
                        else -> PostUiState.Error(it.userMessage())
                    }
                }
        }
    }
}
