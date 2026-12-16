package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.webapi.api.UserApi
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.UserRemark
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 用户备注分区状态（`UserApi.md` §10–12）。
 *
 * 权限口径：`user_remark` 为版主/超管专属；普通账号与版主账号实测都返回「权限不够」。
 * 命中权限错误时 [unavailable]=true，UI 只展示降级提示条，不渲染输入框/按钮；
 * 其它失败保留已加载列表，给可读错误文案，不阻断用户中心其它内容。
 *
 * @param draft 输入框草稿（VM 持有，旋转/重组不丢）
 * @param pub 下次添加是否公开备注
 */
data class UserRemarkState(
    val loading: Boolean = false,
    val items: List<UserRemark> = emptyList(),
    val error: String? = null,
    val unavailable: Boolean = false,
    val busy: Boolean = false,
    val loaded: Boolean = false,
    val draft: String = "",
    val pub: Boolean = false,
)

/**
 * 用户备注 VM（§10–12）。
 *
 * 依赖用 suspend lambda 注入（`UserApi` 是 final 契约类、单测不便替身）；写操作全程
 * `runCatching` 兜底，不让页面崩。添加/删除成功后重拉一次列表即时反映变更。
 *
 * @param loadRemarks 拉取备注列表（绑定到指定 uid）
 * @param addRemark 添加备注，返回服务端回执文案
 * @param deleteRemark 删除备注，返回服务端回执文案
 */
class UserRemarkViewModel(
    private val loadRemarks: suspend () -> List<UserRemark>,
    private val addRemark: suspend (String, Boolean) -> String,
    private val deleteRemark: suspend (Long) -> String,
) : ViewModel() {

    private val _state = MutableStateFlow(UserRemarkState())
    val state: StateFlow<UserRemarkState> = _state.asStateFlow()

    /** 一次性回执（提示条/Toast）；宿主消费后 [consumeMessage]。 */
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    /** 写操作连点闸门：add/delete 期间再次点击直接忽略。 */
    private var busy = false

    /** 首次进入加载；重复进入不重复请求（已加载过就保留现状）。 */
    fun load() {
        if (_state.value.loading) return
        _state.value = _state.value.copy(loading = true, error = null)
        viewModelScope.launch {
            runCatching { loadRemarks() }
                .onSuccess { items ->
                    _state.value = _state.value.copy(
                        loading = false,
                        items = items,
                        loaded = true,
                        error = null,
                    )
                }
                .onFailure { e ->
                    val unavailable = e.isPermissionDenied()
                    _state.value = _state.value.copy(
                        loading = false,
                        loaded = true,
                        unavailable = unavailable,
                        error = if (unavailable) UNAVAILABLE_MESSAGE else e.userMessage("读取备注失败"),
                    )
                }
        }
    }

    /** 更新输入框草稿。 */
    fun updateDraft(text: String) {
        _state.value = _state.value.copy(draft = text)
    }

    /** 更新「公开」开关。 */
    fun updatePub(pub: Boolean) {
        _state.value = _state.value.copy(pub = pub)
    }

    /**
     * 添加备注。空文本直接提示、不发请求；busy 期间忽略连点。
     * 成功后提示服务端文案（缺省「备注已添加」）并重拉列表；失败保留已有列表，只更新错误文案。
     */
    fun add(text: String, pub: Boolean = false) {
        val submitted = text.trim()
        if (submitted.isEmpty()) {
            _message.value = "备注内容不能为空"
            return
        }
        if (busy) return
        busy = true
        _state.value = _state.value.copy(busy = true, error = null)
        viewModelScope.launch {
            runCatching { addRemark(submitted, pub) }
                .onSuccess { serverMessage ->
                    _message.value = serverMessage.ifBlank { "备注已添加" }
                    _state.value = _state.value.copy(draft = "")
                    load()
                }
                .onFailure { e ->
                    val unavailable = e.isPermissionDenied()
                    _state.value = _state.value.copy(
                        unavailable = unavailable,
                        error = if (unavailable) UNAVAILABLE_MESSAGE else e.userMessage("添加备注失败"),
                    )
                }
            _state.value = _state.value.copy(busy = false)
            busy = false
        }
    }

    /**
     * 删除备注。rid <= 0 的条目不可删（字符串降级条目）；busy 期间忽略连点。
     * 成功后提示文案（缺省「备注已删除」）并重拉；失败不崩、保留列表。
     */
    fun delete(rid: Long) {
        if (busy || rid <= 0) return
        busy = true
        _state.value = _state.value.copy(busy = true, error = null)
        viewModelScope.launch {
            runCatching { deleteRemark(rid) }
                .onSuccess { serverMessage ->
                    _message.value = serverMessage.ifBlank { "备注已删除" }
                    load()
                }
                .onFailure { e ->
                    val unavailable = e.isPermissionDenied()
                    _state.value = _state.value.copy(
                        unavailable = unavailable,
                        error = if (unavailable) UNAVAILABLE_MESSAGE else e.userMessage("删除备注失败"),
                    )
                }
            _state.value = _state.value.copy(busy = false)
            busy = false
        }
    }

    fun consumeMessage() {
        _message.value = null
    }

    /** ApiError 且 detail/message 含「权限不够」→ 账号无备注权限，按不可用降级。 */
    private fun Throwable.isPermissionDenied(): Boolean =
        this is NgaApiException.ApiError &&
            (detail?.contains("权限不够") == true || message?.contains("权限不够") == true)

    companion object {
        /** 权限不足时的统一降级文案（UI 不再展示输入框/按钮）。 */
        const val UNAVAILABLE_MESSAGE = "当前账号无用户备注权限（需版主以上）"

        /** 工厂：依赖自建（AppContainer 未加字段，与 SignatureEditViewModel 同口径）。 */
        fun factory(userApi: UserApi, uid: Long): UserRemarkViewModel = UserRemarkViewModel(
            loadRemarks = { userApi.remarkGet(uid) },
            addRemark = { remark, pub -> userApi.remarkAdd(uid, remark, pub) },
            deleteRemark = { rid -> userApi.remarkDel(uid, rid) },
        )
    }
}
