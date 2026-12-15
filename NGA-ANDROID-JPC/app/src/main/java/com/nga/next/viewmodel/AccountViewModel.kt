package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.AccountRepository
import com.nga.next.database.AccountEntity
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AccountUiState(
    val accounts: List<AccountEntity> = emptyList(),
    val activeUid: Long? = null,
) {
    val active: AccountEntity? get() = accounts.firstOrNull { it.uid == activeUid }
    val isLoggedIn: Boolean get() = active != null
}

/**
 * 账号页状态（§4.1：ViewModel + StateFlow，只暴露 [AccountUiState]）。
 *
 * 一次性提示（导入失败、切换成功）走 `SharedFlow`，不进 UI 状态，避免重组时重复弹。
 */
class AccountViewModel(private val repository: AccountRepository) : ViewModel() {

    val uiState = combine(repository.accounts, repository.activeUid) { accounts, activeUid ->
        AccountUiState(accounts = accounts, activeUid = activeUid)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AccountUiState(),
    )

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages = _messages.asSharedFlow()

    /**
     * WebView 登录完成后把 Cookie 串交进来。
     * 只认三个 `ngaPassport*` 字段，缺一个就当作未登录（半套 Cookie 会让用户名被匿名化）。
     */
    fun onCookies(rawHeader: String?) {
        viewModelScope.launch {
            val ok = rawHeader != null && repository.onCookieHeader(rawHeader)
            _messages.tryEmit(
                if (ok) "登录成功" else "没能取到登录 Cookie（需要 ngaPassportUid / Uname / Cid 三项）"
            )
        }
    }

    /** 手工粘贴 Cookie 串（桌面浏览器 F12 复制那一套流程）。 */
    fun importCookie(text: String) {
        viewModelScope.launch {
            val ok = repository.onCookieHeader(text)
            _messages.tryEmit(if (ok) "导入成功" else "Cookie 不完整：需要 ngaPassportUid / Uname / Cid 三项")
        }
    }

    fun switchTo(uid: Long) {
        viewModelScope.launch { repository.switchTo(uid) }
    }

    fun logout(uid: Long) {
        viewModelScope.launch {
            repository.logout(uid)
            _messages.tryEmit("已退出该账号")
        }
    }
}
