package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.webapi.api.AccountApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 签名编辑状态：正文由 VM 持有（旋转 / 组合重建后不丢已输入内容）。
 *
 * [loading] 只在「进页面时还没有签名原文、需要自己读一次」时为 true；
 * 从用户中心带原文进来时直接是 false，页面不闪 loading。
 */
data class SignatureEditState(
    val text: String = "",
    val saving: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
)

/**
 * 保存签名后的一次性回执：[message] 给提示条（服务端文案 + 缓存延迟说明），
 * [freshRaw] 是回读到的 BBCode 原文（回读失败 / 滞后时回退本次提交内容，不假装已更新）。
 */
data class SignatureSaveOutcome(
    val message: String,
    val freshRaw: String,
)

/**
 * 签名编辑状态（2.4 / B5.3 写入部分）。
 *
 * 只读展示留在 [UserViewModel]；本 VM 只负责写回：`setSignature` 落库后再 `getSignature`
 * 回读刷新。服务端签名有缓存，回读可能滞后 2~3 秒：回读仍是旧值 / 读失败时，提示里带一句
 * 「服务端缓存可能延迟数秒生效」。
 *
 * [initialSignature] 传 null 表示宿主没带原文进来（例如直接进编辑页），由 [load] 自己读一次。
 *
 * 依赖用 lambda 注入（`AccountApi` 是 final 契约类、单测不便替身），工厂在 UI 层接
 * `container.accountApi`；写操作全程 `runCatching` 兜底，不让页面崩。
 */
class SignatureEditViewModel(
    private val initialSignature: String?,
    private val setSignature: suspend (signature: String) -> String,
    private val getSignature: suspend () -> String,
) : ViewModel() {

    private val _state = MutableStateFlow(
        SignatureEditState(
            text = initialSignature.orEmpty(),
            loading = initialSignature == null,
        ),
    )
    val state: StateFlow<SignatureEditState> = _state.asStateFlow()

    /** 保存成功回执（一次性）；宿主消费后 [consumeOutcome]。 */
    private val _outcome = MutableStateFlow<SignatureSaveOutcome?>(null)
    val outcome: StateFlow<SignatureSaveOutcome?> = _outcome.asStateFlow()

    /** 写操作连点闸门：保存中再次点击直接忽略。 */
    private var saving = false

    /** 一次性的初始读取：只在 [initialSignature] 为 null 且还没读过时发请求。 */
    private var initialLoaded = false

    /**
     * 自己读原始签名填进输入框（宿主已带原文进来时是 no-op）。
     *
     * 读失败只把 error 填上，输入框保持为空——用户仍可直接写新签名覆盖，不阻断。
     */
    fun load() {
        if (initialSignature != null || initialLoaded) return
        initialLoaded = true
        _state.value = _state.value.copy(loading = true, error = null)
        viewModelScope.launch {
            runCatching { getSignature() }
                .onSuccess { raw ->
                    // 用户在读取期间已经开始打字时不覆盖
                    if (_state.value.text.isBlank()) {
                        _state.value = _state.value.copy(text = raw)
                    }
                }
                .onFailure { e ->
                    _state.value = _state.value.copy(error = e.userMessage("读取签名失败"))
                }
            _state.value = _state.value.copy(loading = false)
        }
    }

    fun updateText(value: String) {
        _state.value = _state.value.copy(text = value)
    }

    /**
     * 保存签名。
     *
     * - 空串提交 = 删除签名（服务端接受空串，实测 2026-12-10）；
     * - 失败原样透出异常文案（登录失效给「未登录」类提示），**保留已输入内容**，不清空；
     * - 成功后回读一次刷新展示；回读滞后时提示缓存延迟，不假装已经更新。
     */
    fun save() {
        if (saving) return
        val submitted = _state.value.text.trim()
        saving = true
        _state.value = _state.value.copy(saving = true, error = null)
        viewModelScope.launch {
            runCatching { setSignature(submitted) }
                .onSuccess { serverMessage ->
                    val freshRaw = runCatching { getSignature() }.getOrNull()
                    // 空串提交且回读为空才算已生效；其余「回读失败 / 回读仍是旧值」都按滞后处理
                    val cleared = submitted.isEmpty() && freshRaw?.isEmpty() == true
                    val lagging = freshRaw == null || freshRaw.trim() != submitted
                    val note = if (!cleared && lagging) "（服务端缓存可能延迟数秒生效）" else ""
                    val base = serverMessage.ifBlank {
                        if (submitted.isEmpty()) "签名已删除" else "签名已保存"
                    }
                    _outcome.value = SignatureSaveOutcome(
                        message = base + note,
                        freshRaw = freshRaw ?: submitted,
                    )
                }
                .onFailure { e ->
                    // 输入内容原样留在 [state.text]，只更新错误文案
                    _state.value = _state.value.copy(error = e.userMessage("保存失败"))
                }
            _state.value = _state.value.copy(saving = false)
            saving = false
        }
    }

    fun consumeOutcome() {
        _outcome.value = null
    }

    companion object {
        /** 编辑页工厂：依赖自建（AppContainer 未加字段，与 UserViewModel / QuickReplyViewModel 同口径）。 */
        fun factory(
            accountApi: AccountApi,
            uid: Long,
            initialSignature: String?,
        ): SignatureEditViewModel = SignatureEditViewModel(
            initialSignature = initialSignature,
            setSignature = { accountApi.setSignature(uid, it) },
            getSignature = { accountApi.getSignature(uid) },
        )
    }
}
