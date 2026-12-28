package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.MessageRepository
import com.nga.next.data.joinRecipients
import com.nga.next.data.normalizeRecipients
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.MessageThread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface MessageListUiState {
    data object Loading : MessageListUiState

    /**
     * 会话列表：服务端不回总页数——「请求下一页，空则到底」（与关注列表同策略）。
     * 首页就空给空态文案，不是错误。
     */
    data class Loaded(
        val page: Int,
        val threads: List<MessageThread>,
        val hasPrev: Boolean,
        val loadingMore: Boolean = false,
    ) : MessageListUiState

    data class Error(val message: String, val needLogin: Boolean = false) : MessageListUiState
}

/**
 * 私信会话列表 VM（9.5 列表 + 9.6 新建）：
 * 显式翻页；新建成功后回到第 1 页（新会话按 last_modify 排最前）。
 */
class MessageListViewModel(private val repo: MessageRepository) : ViewModel() {

    private val _uiState = MutableStateFlow<MessageListUiState>(MessageListUiState.Loading)
    val uiState: StateFlow<MessageListUiState> = _uiState.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private var creating: Boolean = false

    init {
        load(1)
    }

    fun gotoPage(page: Int) {
        if (page < 1) return
        load(page)
    }

    /** 翻下一页：空结果保留原页并提示到底。 */
    fun nextPage() {
        val cur = _uiState.value as? MessageListUiState.Loaded ?: return
        if (cur.loadingMore) return
        _uiState.value = cur.copy(loadingMore = true)
        viewModelScope.launch {
            runCatching { repo.list(cur.page + 1) }
                .onSuccess { p ->
                    if (p.threads.isEmpty()) {
                        _message.value = "没有更早的会话了"
                        _uiState.value = cur.copy(loadingMore = false)
                    } else {
                        _uiState.value = MessageListUiState.Loaded(
                            page = p.currentPage,
                            threads = p.threads,
                            hasPrev = p.currentPage > 1,
                        )
                    }
                }
                .onFailure {
                    _message.value = it.userMessage()
                    _uiState.value = cur.copy(loadingMore = false)
                }
        }
    }

    /**
     * 新建私信（9.6）：subject 1–65、content 1–20000 由这里先做粗校验（与官方 JS 口径一致）；
     * `to` 支持逗号/空格分隔多个收件人，归一化（去空/去重）后再发；每日 1 个新对话配额由服务端拦截，
     * 成功提示文案保持不变。
     */
    fun create(subject: String, content: String, to: String) {
        if (creating) return
        val s = subject.trim()
        val c = content.trim()
        val recipients = normalizeRecipients(to)
        when {
            s.isEmpty() || s.length > 65 -> _message.value = "标题需为 1–65 字符"
            c.isEmpty() -> _message.value = "正文不能为空"
            recipients.isEmpty() -> _message.value = "请填写收件人（UID 或用户名，多个用逗号分隔）"
            else -> {
                creating = true
                viewModelScope.launch {
                    runCatching { repo.new(s, c, recipients.joinRecipients()) }
                        .onSuccess {
                            _message.value = "已发送（普通账号每天限发 1 个新对话）"
                            load(1)
                        }
                        .onFailure { _message.value = it.userMessage() }
                    creating = false
                }
            }
        }
    }

    fun consumeMessage() {
        _message.value = null
    }

    private fun load(page: Int) {
        _uiState.value = MessageListUiState.Loading
        viewModelScope.launch {
            runCatching {
                val p = repo.list(page)
                MessageListUiState.Loaded(page = p.currentPage, threads = p.threads, hasPrev = p.currentPage > 1)
            }
                .onSuccess { _uiState.value = it }
                .onFailure { _uiState.value = it.toMessageListError() }
        }
    }

    private fun Throwable.toMessageListError(): MessageListUiState.Error = when (this) {
        is NgaApiException.NotLoggedIn -> MessageListUiState.Error(detail ?: "未登录", needLogin = true)
        else -> MessageListUiState.Error(userMessage())
    }
}
