package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.app.AppContainer
import com.nga.next.data.TopicReadCacheRepository
import com.nga.next.ui.post.PostOptions as AppPostOptions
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
    val costInfo: String = "",
    val warning: String = "",
    val preparing: Boolean = true,
    val submitting: Boolean = false,
    val error: String? = null,
)

/**
 * 快速回复 VM（7.18）：prepare 预填 → sendPost 提交 → **失效该主题缓存**（§5.8 写操作
 * 失效联动，`topic_read_cache` 按 tid 整组删）→ 经 [onDone] 通知宿主刷新正文页。
 *
 * 独立 VM：不并进 TopicReadViewModel（该类已被视图模式改造占据），弹窗生命周期内自持。
 * 发言间隔（39:）等失败文案走 [error] 原样透出，不吞。
 */
class QuickReplyViewModel(
    private val replyApi: TopicReplyApi,
    private val cache: TopicReadCacheRepository,
    private val tid: Long,
    private val fid: Long,
    private val onDone: () -> Unit,
    /** 12.6 最近附件：只在用户点「最近附件」时才请求，见 [loadRecentAttach]。 */
    private val postRepo: com.nga.next.data.PostRepository? = null,
) : ViewModel() {

    private val _state = MutableStateFlow(QuickReplyState())
    val state: StateFlow<QuickReplyState> = _state.asStateFlow()

    /** 回复选项（弹窗确认后回写；贴条不展示选项，默认全关）。 */
    var options: AppPostOptions = AppPostOptions()
        private set

    /** 回写回复选项（弹窗已按回复 / 引用场景过滤禁用项）。 */
    fun setOptions(value: AppPostOptions) {
        options = value
    }

    fun open(pid: Long, kind: QuickReplyKind) {
        if (_state.value.pid == pid && _state.value.kind == kind && !_state.value.preparing) return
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
                    _state.value = _state.value.copy(
                        prefilled = p.content,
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

    fun submit(content: String) {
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
            hidden = options.hidden,
            anonymous = options.anonymous,
            replyOnce = options.replyOnce,
            followPush = options.followPush,
        )
        viewModelScope.launch {
            runCatching {
                replyApi.send(
                    action = when (s.kind) {
                        QuickReplyKind.REPLY -> TopicReplyApi.QuickAction.REPLY
                        QuickReplyKind.QUOTE -> TopicReplyApi.QuickAction.QUOTE
                        QuickReplyKind.COMMENT -> TopicReplyApi.QuickAction.COMMENT
                    },
                    fid = fid,
                    tid = tid,
                    pid = s.pid,
                    comment = s.kind == QuickReplyKind.COMMENT,
                    content = text,
                    options = apiOptions,
                )
            }
                .onSuccess { result ->
                    if (result.success) {
                        // §5.8：写操作成功 → 该主题缓存整组失效，宿主刷新走 force 重新拉页
                        viewModelScope.launch { cache.invalidateTopic(tid) }
                        onDone()
                    } else {
                        _state.value = s.copy(submitting = false, error = result.message.ifBlank { "提交失败" })
                    }
                }
                .onFailure { e ->
                    _state.value = s.copy(submitting = false, error = e.userMessage())
                }
        }
    }

    companion object {
        /** 弹窗工厂：依赖自建（AppContainer 未加字段，导航挂载由 HomeScreen 统一合并）。 */
        fun factory(container: AppContainer, tid: Long, fid: Long, onDone: () -> Unit): QuickReplyViewModel =
            QuickReplyViewModel(
                replyApi = TopicReplyApi(container.ngaClient),
                cache = container.topicReadCache,
                tid = tid,
                fid = fid,
                onDone = onDone,
                // 12.6 最近附件走与发帖/编辑同一套仓库
                postRepo = com.nga.next.data.DefaultPostRepository(com.nga.webapi.api.PostApi(container.ngaClient)),
            )
    }
}
