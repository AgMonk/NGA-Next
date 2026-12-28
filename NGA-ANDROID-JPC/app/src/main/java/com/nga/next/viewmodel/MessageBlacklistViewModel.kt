package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.MessageRepository
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.MessageBlockedUser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface MessageBlacklistUiState {
    data object Loading : MessageBlacklistUiState

    /** 黑名单列表（服务端无分页，一次全量）。 */
    data class Loaded(val users: List<MessageBlockedUser>) : MessageBlacklistUiState

    data class Error(val message: String, val needLogin: Boolean = false) : MessageBlacklistUiState
}

/**
 * 私信黑名单 VM（9.8 / 2.6）：
 * - 列表一次全量（`list_block` 无分页，§7）；移除/加入成功后重拉列表即时反映（§9 实测「list_block 即时反映」）；
 * - [add] 接受纯数字 UID 或用户名——用户名经 [resolveUidByUsername] 反查（9.4 搜人口径，
 *   需登录态；反查失败按未登录提示）。
 */
class MessageBlacklistViewModel(
    private val repo: MessageRepository,
    private val resolveUidByUsername: suspend (String) -> Long,
) : ViewModel() {

    private val _uiState = MutableStateFlow<MessageBlacklistUiState>(MessageBlacklistUiState.Loading)
    val uiState: StateFlow<MessageBlacklistUiState> = _uiState.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private var busy: Boolean = false

    init {
        load()
    }

    fun reload() = load()

    /** 加入黑名单：`input` 为纯数字按 UID 直用，否则按用户名反查（web-vite 同口径的显式形态判断）。 */
    fun add(input: String) {
        if (busy) return
        val text = input.trim()
        if (text.isEmpty()) {
            _message.value = "请输入 UID 或用户名"
            return
        }
        busy = true
        viewModelScope.launch {
            runCatching {
                val uid = text.toLongOrNull() ?: resolveUidByUsername(text).also {
                    if (it <= 0) throw NgaApiException.ApiError(null, -1, "未找到该用户名对应的 UID")
                }
                repo.blockAdd(listOf(uid))
            }
                .onSuccess {
                    _message.value = "已加入黑名单"
                    load()
                }
                .onFailure { _message.value = it.userMessage() }
            busy = false
        }
    }

    /** 移出黑名单：成功后重拉列表。 */
    fun remove(uid: Long) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            runCatching { repo.blockRemove(listOf(uid)) }
                .onSuccess {
                    _message.value = "已移出黑名单"
                    load()
                }
                .onFailure { _message.value = it.userMessage() }
            busy = false
        }
    }

    fun consumeMessage() {
        _message.value = null
    }

    private fun load() {
        _uiState.value = MessageBlacklistUiState.Loading
        viewModelScope.launch {
            runCatching { repo.blockList() }
                .onSuccess { _uiState.value = MessageBlacklistUiState.Loaded(it) }
                .onFailure {
                    _uiState.value = when (it) {
                        is NgaApiException.NotLoggedIn -> MessageBlacklistUiState.Error(it.detail ?: "未登录", needLogin = true)
                        else -> MessageBlacklistUiState.Error(it.userMessage())
                    }
                }
        }
    }
}
