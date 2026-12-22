package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.BlockUserToken
import com.nga.next.data.parseBlockUserTokens
import com.nga.webapi.api.AccountApi
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.BlockConfigCodec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 「我的 → 屏蔽管理」页状态。
 *
 * 两段名单对应 `BlockConfig` 的两行：[keywords] 屏蔽内容关键词，[users] 屏蔽用户
 * （解析后的展示模型，存量 `uid/用户名` 形态的兼容见 [parseBlockUserTokens]；
 * 写回归一规则见 [BlockConfigCodec.normalizeUsers]）。
 */
sealed interface MeBlockUiState {
    data object Loading : MeBlockUiState

    /** 已拉到配置；两个名单都是去重、去空白后的展示序。 */
    data class Loaded(val keywords: List<String>, val users: List<BlockUserToken>) : MeBlockUiState

    data class Error(val message: String, val needLogin: Boolean = false) : MeBlockUiState
}

/**
 * 屏蔽管理 VM（对齐 nga-kot `BlockConfigFragment`：关键词 + 屏蔽用户两段，整份写回）。
 *
 * 写操作严格走「先整份重读 → 只换目标行 → 整份写回」（[AccountApi.setBlockConfig]）：
 * 服务端不做局部合并，拿本地残缺副本覆盖会丢另一行（`AccountApi.md` §9.50 第 7 条）。
 * 用户名反查 UID 不在本 VM 内：加用户时若是纯数字按 UID 存，否则原样存用户名 token，
 * 与旧 App `TinyUserInfo(username = it)` 的落库口径一致。
 */
class MeBlockViewModel(
    private val accountApi: AccountApi,
    private val selfUid: () -> Long?,
    /** 写回成功后回调（宿主用来 invalidate 官方屏蔽展示层状态，让列表/楼层立即按新名单过滤）。 */
    private val onSaved: () -> Unit = {},
) : ViewModel() {

    private val _uiState = MutableStateFlow<MeBlockUiState>(MeBlockUiState.Loading)
    val uiState: StateFlow<MeBlockUiState> = _uiState.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private var busy: Boolean = false

    init {
        load()
    }

    fun reload() = load()

    /** 加关键词；空串 / 已存在的直接忽略，不发写请求。 */
    fun addKeyword(raw: String) {
        val keyword = raw.trim()
        if (keyword.isEmpty() || busy) return
        val cur = currentLoaded() ?: return
        if (keyword in cur.keywords) return
        write(keywords = cur.keywords + keyword, users = cur.users)
    }

    fun removeKeyword(keyword: String) {
        if (busy) return
        val cur = currentLoaded() ?: return
        write(keywords = cur.keywords - keyword, users = cur.users)
    }

    /** 加屏蔽用户：纯数字按 UID 串存，否则原样存用户名 token，落库口径不变。 */
    fun addUser(raw: String) {
        val input = raw.trim()
        if (input.isEmpty() || busy) return
        val cur = currentLoaded() ?: return
        val token = input.toLongOrNull()?.toString() ?: input
        if (cur.users.any { it.raw == token }) return
        // 新条目同样走解析模型，保证界面标题 / 副标题口径与存量串一致
        write(keywords = cur.keywords, users = cur.users + parseBlockUserTokens(token))
    }

    /** 移出屏蔽用户：按 token 的原始串定位，避免解析后口径不一致导致删不掉。 */
    fun removeUser(raw: String) {
        if (busy) return
        val cur = currentLoaded() ?: return
        write(keywords = cur.keywords, users = cur.users.filterNot { it.raw == raw })
    }

    fun consumeMessage() {
        _message.value = null
    }

    private fun currentLoaded(): MeBlockUiState.Loaded? =
        _uiState.value as? MeBlockUiState.Loaded

    private fun load() {
        val uid = selfUid()
        if (uid == null || uid <= 0) {
            _uiState.value = MeBlockUiState.Error("未登录", needLogin = true)
            return
        }
        _uiState.value = MeBlockUiState.Loading
        viewModelScope.launch {
            runCatching { accountApi.getBlockConfig(uid) }
                .onSuccess { config ->
                    _uiState.value = MeBlockUiState.Loaded(
                        keywords = splitTokens(config.keywords),
                        users = parseBlockUserTokens(config.users),
                    )
                }
                .onFailure {
                    _uiState.value = when (it) {
                        is NgaApiException.NotLoggedIn ->
                            MeBlockUiState.Error(it.detail ?: "未登录", needLogin = true)
                        else -> MeBlockUiState.Error(it.userMessage("屏蔽配置加载失败"))
                    }
                }
        }
    }

    /**
     * 整份写回：先重读 base 保住没改的另一行，再只替换关键词 / 用户两段。
     * 写成功后重新拉一次，让服务端归一后的名单即时反映到界面。
     */
    private fun write(keywords: List<String>, users: List<BlockUserToken>) {
        busy = true
        viewModelScope.launch {
            runCatching {
                val uid = selfUid() ?: throw NgaApiException.NotLoggedIn("未登录")
                val base = accountApi.getBlockConfig(uid)
                val next = BlockConfigCodec.merge(
                    base,
                    keywords = keywords.joinToString(" "),
                    // 写回只带原始 token 串，展示模型里的 uid / name 不参与落库口径
                    users = users.joinToString(" ") { it.raw },
                )
                accountApi.setBlockConfig(next)
                accountApi.getBlockConfig(uid)
            }
                .onSuccess { config ->
                    _message.value = "已保存"
                    _uiState.value = MeBlockUiState.Loaded(
                        keywords = splitTokens(config.keywords),
                        users = parseBlockUserTokens(config.users),
                    )
                    // 名单变了：丢弃展示层已加载的官方规则并重拉（主题列表 / 正文页按新名单过滤）
                    onSaved()
                }
                .onFailure { _message.value = it.userMessage("保存失败") }
            busy = false
        }
    }

    private fun splitTokens(raw: String): List<String> =
        raw.split(' ', '\t', '\n').filter { it.isNotBlank() }.distinct()
}
