package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.EmoteUploadRepository
import com.nga.next.data.remote.NewEmoteUploadItem
import com.nga.next.data.remote.buildEmoteReplyBody
import com.nga.next.data.remote.canBuildEmoteCategory
import com.nga.next.data.remote.preferredEmoteImgPath
import com.nga.webapi.api.PostApi
import com.nga.webapi.core.NgaApiException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 单张图片上传状态：上传中 / 已完成 / 失败。 */
enum class EmoteUploadStatus { UPLOADING, DONE, ERROR }

/** 页面里的一条上传项。 */
data class EmoteUploadItem(
    val id: Long,
    val fileName: String,
    /** 表情名（可编辑；留空则 JSON 不写 name 键）。 */
    val name: String,
    val status: EmoteUploadStatus,
    val error: String? = null,
    val attachment: PostApi.UploadedAttachment? = null,
    val attachmentsRaw: String? = null,
    val checkRaw: String? = null,
    /** 本地预览（SAF content URI）；上传成功后仍保留便于列表回显。 */
    val previewUri: String? = null,
)

/** 上传页 UI 状态。 */
data class EmoteUploadUiState(
    val preparing: Boolean = true,
    val prepareError: String? = null,
    val categoryName: String = "",
    val groupName: String = "",
    val author: String = "",
    val items: List<EmoteUploadItem> = emptyList(),
    val submitting: Boolean = false,
    val submitError: String? = null,
    val successMessage: String? = null,
)

/** 待上传 / 可重试的本地文件（不进 UI 状态，避免把字节塞进 StateFlow）。 */
private class PendingFile(
    val fileName: String,
    val bytes: ByteArray,
    val contentType: String,
    val previewUri: String?,
)

/**
 * 12.11 第三方表情包上传 VM：prepare → 逐张附件上传 → 生成 `[code]` JSON → 发布回复。
 *
 * 状态机与 [PostViewModel] 同口径：prepare 失败原样透出文案；附件逐张成功 / 失败独立成项；
 * 提交前必须有分类名、分组名和至少一张已上传图片。发言间隔（39:）等失败文案不吞。
 */
class EmoteUploadViewModel(
    private val repo: EmoteUploadRepository,
    private val tid: Long,
    private val fid: Long,
) : ViewModel() {

    private val _uiState = MutableStateFlow(EmoteUploadUiState())
    val uiState: StateFlow<EmoteUploadUiState> = _uiState.asStateFlow()

    private var preparedAuth = ""
    private var preparedAttachUrl = ""
    private var preparedFid = fid

    private var nextId = 1L
    private val pendingFiles = mutableMapOf<Long, PendingFile>()

    init {
        prepare()
    }

    private fun prepare() {
        viewModelScope.launch {
            runCatching { repo.prepareReply(tid, fid, pid = 0L) }
                .onSuccess { p ->
                    preparedAuth = p.auth
                    preparedAttachUrl = p.attachUrl
                    preparedFid = p.fid.takeIf { it != 0L } ?: fid
                    _uiState.value = _uiState.value.copy(preparing = false, prepareError = null)
                }
                .onFailure { e ->
                    _uiState.value = _uiState.value.copy(
                        preparing = false,
                        prepareError = when (e) {
                            is NgaApiException.NotLoggedIn -> e.detail ?: "未登录"
                            else -> e.userMessage()
                        },
                    )
                }
        }
    }

    /** 选图后加入队列并上传（逐张；失败独立成项，可重试）。 */
    fun addFile(fileName: String, bytes: ByteArray, contentType: String, displayName: String, previewUri: String?) {
        val state = _uiState.value
        if (state.preparing) return
        val id = nextId++
        pendingFiles[id] = PendingFile(fileName, bytes, contentType, previewUri)
        val fallbackName = displayName.substringBeforeLast('.')
        val item = EmoteUploadItem(
            id = id,
            fileName = fileName,
            name = fallbackName,
            status = EmoteUploadStatus.UPLOADING,
            previewUri = previewUri,
        )
        _uiState.value = state.copy(items = state.items + item)
        upload(id)
    }

    /** 重试失败项（复用本地待传字节，不再重新选图）。 */
    fun retry(id: Long) {
        val pending = pendingFiles[id] ?: return
        updateItem(id) { it.copy(status = EmoteUploadStatus.UPLOADING, error = null) }
        upload(id)
    }

    private fun upload(id: Long) {
        val pending = pendingFiles[id] ?: return
        viewModelScope.launch {
            runCatching {
                repo.uploadAttachment(
                    attachUrl = preparedAttachUrl,
                    auth = preparedAuth,
                    fid = preparedFid,
                    fileName = pending.fileName,
                    bytes = pending.bytes,
                    contentType = pending.contentType,
                )
            }
                .onSuccess { up ->
                    updateItem(id) { old ->
                        old.copy(
                            status = EmoteUploadStatus.DONE,
                            attachment = up,
                            attachmentsRaw = up.attachmentsRaw,
                            checkRaw = up.attachmentsCheck,
                            error = null,
                        )
                    }
                }
                .onFailure { e ->
                    updateItem(id) { old -> old.copy(status = EmoteUploadStatus.ERROR, error = e.userMessage()) }
                }
        }
    }

    fun updateItemName(id: Long, name: String) = updateItem(id) { it.copy(name = name) }

    fun updateMeta(categoryName: String, groupName: String, author: String) {
        _uiState.value = _uiState.value.copy(
            categoryName = categoryName,
            groupName = groupName,
            author = author,
        )
    }

    fun removeItem(id: Long) {
        pendingFiles.remove(id)
        _uiState.value = _uiState.value.copy(items = _uiState.value.items.filterNot { it.id == id })
    }

    private fun readyItems(): List<EmoteUploadItem> =
        _uiState.value.items.filter { it.status == EmoteUploadStatus.DONE && it.attachment != null }

    /** 可发布：分类名 / 分组名 / 至少一张已上传图片，且未在提交。 */
    fun canSubmit(): Boolean {
        val s = _uiState.value
        return !s.preparing && !s.submitting && s.prepareError == null && categoryJson() != null
    }

    /** 生成回复正文（`[code]` 包裹 JSON）；条件不满足返回 null。 */
    fun categoryJson(): String? {
        val s = _uiState.value
        val ready = readyItems()
        if (!canBuildEmoteCategory(s.categoryName, s.groupName, ready.size)) return null
        val items = ready.map { item ->
            val att = item.attachment ?: return@map null
            NewEmoteUploadItem(
                img = preferredEmoteImgPath(att.url, att.name, att.thumb),
                name = item.name.trim().ifBlank { null },
            )
        }.filterNotNull()
        return buildEmoteReplyBody(s.categoryName, s.author, s.groupName, items)
    }

    /** 发布回复：附件 `\t` 拼接回传，正文为 `[code]` JSON。 */
    fun submit() {
        val s = _uiState.value
        if (s.submitting || s.preparing) return
        val body = categoryJson()
        if (body == null) {
            _uiState.value = s.copy(submitError = "请先填写分类名、分组名并上传至少一张图片")
            return
        }
        val ready = readyItems()
        val attachmentsRaw = ready.joinToString("\t") { it.attachmentsRaw!! }
        val checkRaw = ready.joinToString("\t") { it.checkRaw!! }
        _uiState.value = s.copy(submitting = true, submitError = null, successMessage = null)
        viewModelScope.launch {
            runCatching { repo.sendReply(preparedFid, tid, body, attachmentsRaw, checkRaw) }
                .onSuccess { result ->
                    if (result.success) {
                        _uiState.value = _uiState.value.copy(
                            submitting = false,
                            successMessage = result.message.ifBlank { "回复已发布" },
                        )
                    } else {
                        _uiState.value = _uiState.value.copy(
                            submitting = false,
                            submitError = result.message.ifBlank { "提交失败" },
                        )
                    }
                }
                .onFailure { e ->
                    _uiState.value = _uiState.value.copy(submitting = false, submitError = e.userMessage())
                }
        }
    }

    private fun updateItem(id: Long, block: (EmoteUploadItem) -> EmoteUploadItem) {
        _uiState.value = _uiState.value.copy(
            items = _uiState.value.items.map { if (it.id == id) block(it) else it },
        )
    }
}
