package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.MessageRepository
import com.nga.next.data.joinRecipients
import com.nga.next.data.messageThreadDisplayMessages
import com.nga.next.data.normalizeRecipients
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.MessageEntry
import com.nga.webapi.model.MessageParticipant
import com.nga.webapi.model.MessageUserCard
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface MessageThreadUiState {
    data object Loading : MessageThreadUiState

    /** 阅读页：`nextPage` 空串 = 到底（实测形态）；系统会话禁用回复/邀请。 */
    data class Loaded(
        val page: Int,
        val messages: List<MessageEntry>,
        val users: Map<String, MessageUserCard>,
        val participants: List<MessageParticipant>,
        val isSystemSession: Boolean,
        val nextPage: String,
        val hasPrev: Boolean,
    ) : MessageThreadUiState

    data class Error(val message: String, val needLogin: Boolean = false) : MessageThreadUiState
}

/**
 * 会话阅读 VM（9.5 阅读 + 9.6 回复/邀请 + 9.7 退出/删除）：
 * - 回复成功后刷新当前页（新消息按 last_modify 让会话回顶，但页内 messages 以时间正序为准）；
 * - 「退出会话」= `leave_topic(luid=自己)`（普通账号可用）；「删除会话」= `del_topic`
 *   （普通账号实测「权限不够」，报错透传不吞）；
 * - 邀请参与者 = `act=add`（对被添加者等同新对话，受同一每日配额）；移除其他参与者 =
 *   `leave_topic(luid=目标 uid)`；参与者列表由 `userInfo` 卡片 + 首条消息参与者串合并；
 * - 成功退出/删除通过 [onLeft] 回调宿主（返回列表）。
 */
class MessageThreadViewModel(
    private val repo: MessageRepository,
    private val mid: Long,
    private val selfUidProvider: () -> Long?,
    private val onLeft: () -> Unit,
) : ViewModel() {

    private val _uiState = MutableStateFlow<MessageThreadUiState>(MessageThreadUiState.Loading)
    val uiState: StateFlow<MessageThreadUiState> = _uiState.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private var busy: Boolean = false

    init {
        load(1)
    }

    fun gotoPage(page: Int) {
        if (page < 1) return
        load(page)
    }

    fun nextPage() {
        val cur = _uiState.value as? MessageThreadUiState.Loaded ?: return
        val next = cur.nextPage.toIntOrNull()
        if (next == null || next < 1) {
            _message.value = "已经到底了"
            return
        }
        load(next)
    }

    /** 回复私信（9.6）：成功后刷新当前页读回自己的消息（reply 闭环口径）。 */
    fun reply(content: String) {
        if (busy) return
        val c = content.trim()
        if (c.isEmpty()) {
            _message.value = "回复内容不能为空"
            return
        }
        val cur = _uiState.value as? MessageThreadUiState.Loaded ?: return
        if (cur.isSystemSession) {
            // 系统会话服务端不接受回复（§9.23 实测），入口已禁用这里兜底
            _message.value = "系统会话不支持回复"
            return
        }
        busy = true
        viewModelScope.launch {
            runCatching { repo.reply(mid, c) }
                .onSuccess {
                    _message.value = it.ifBlank { "操作成功" }
                    load(cur.page)
                }
                .onFailure { _message.value = it.userMessage() }
            busy = false
        }
    }

    /**
     * 邀请参与者（9.6 `act=add`）：输入支持 UID/用户名，逗号或空格分隔；归一化后调用邀请接口，
     * 成功后刷新当前页读回参与者列表。系统会话禁用邀请；空输入拦截不发请求。
     */
    fun invite(input: String) {
        if (busy) return
        val recipients = normalizeRecipients(input)
        if (recipients.isEmpty()) {
            _message.value = "请输入 UID 或用户名"
            return
        }
        val cur = _uiState.value as? MessageThreadUiState.Loaded ?: return
        if (cur.isSystemSession) {
            _message.value = "系统会话不支持邀请"
            return
        }
        busy = true
        viewModelScope.launch {
            runCatching { repo.addParticipant(mid, recipients.joinRecipients()) }
                .onSuccess {
                    _message.value = it.ifBlank { "已邀请参与者" }
                    load(cur.page)
                }
                .onFailure { _message.value = it.userMessage() }
            busy = false
        }
    }

    /**
     * 移除其他参与者（`act=leave_topic`，`luid=目标 uid`）；移除自己走 [leave]（退出会话回调宿主）。
     * 成功后刷新当前页；服务端宽松语义（未参与也回成功，§9.13），报错原样透传。
     */
    fun removeParticipant(uid: Long) {
        if (busy) return
        val self = selfUidProvider()
        if (self != null && uid == self) {
            leave()
            return
        }
        busy = true
        viewModelScope.launch {
            val cur = _uiState.value as? MessageThreadUiState.Loaded
            runCatching { repo.removeParticipant(mid, uid) }
                .onSuccess {
                    _message.value = it.ifBlank { "已移除参与者" }
                    if (cur != null) load(cur.page)
                }
                .onFailure { _message.value = it.userMessage() }
            busy = false
        }
    }

    /** 退出会话（9.7 主路径）：普通账号可用；成功回调宿主返回列表。 */
    fun leave() {
        if (busy) return
        val uid = selfUidProvider()
        if (uid == null || uid <= 0) {
            _message.value = "请先登录"
            return
        }
        busy = true
        viewModelScope.launch {
            runCatching { repo.leaveThread(mid, uid) }
                .onSuccess {
                    _message.value = "已退出会话"
                    onLeft()
                }
                .onFailure { _message.value = it.userMessage() }
            busy = false
        }
    }

    /** 删除会话（9.7）：普通账号服务端返回「权限不够」，透传提示。 */
    fun delete() {
        if (busy) return
        busy = true
        viewModelScope.launch {
            runCatching { repo.deleteThread(mid) }
                .onSuccess {
                    _message.value = "已删除会话"
                    onLeft()
                }
                .onFailure { _message.value = it.userMessage() }
            busy = false
        }
    }

    fun consumeMessage() {
        _message.value = null
    }

    private fun load(page: Int) {
        _uiState.value = MessageThreadUiState.Loading
        viewModelScope.launch {
            runCatching {
                val d = repo.read(mid, page)
                MessageThreadUiState.Loaded(
                    page = page,
                    // 系统私信按时间降序展示（最新通知置顶）；普通会话保持服务端升序
                    messages = messageThreadDisplayMessages(d.messages, d.isSystemSession),
                    users = d.users,
                    participants = d.participants,
                    isSystemSession = d.isSystemSession,
                    nextPage = d.nextPage,
                    hasPrev = page > 1,
                )
            }
                .onSuccess { _uiState.value = it }
                .onFailure { _uiState.value = it.toThreadError() }
        }
    }

    private fun Throwable.toThreadError(): MessageThreadUiState.Error = when (this) {
        is NgaApiException.NotLoggedIn -> MessageThreadUiState.Error(detail ?: "未登录", needLogin = true)
        else -> MessageThreadUiState.Error(userMessage())
    }
}
