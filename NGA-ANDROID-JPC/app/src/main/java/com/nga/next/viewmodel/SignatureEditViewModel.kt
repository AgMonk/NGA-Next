package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.webapi.api.AccountApi
import com.nga.webapi.api.SignImage
import com.nga.webapi.api.SignImageApi
import com.nga.webapi.core.NgaApiException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 签名编辑状态：正文由 VM 持有（旋转 / 组合重建后不丢已输入内容）。
 *
 * [loading] 只在「进页面时还没有签名原文、需要自己读一次」时为 true；
 * 从用户中心带原文进来时直接是 false，页面不闪 loading。
 *
 * 图片区（2.11）：[images] 列表、[imageLoading] 首屏加载、[imageBusy] 上传/删除连点闸门、
 * [imageError] 可读错误文案、[imageUnavailable] 权限不够降级（不阻塞正文编辑）。
 */
data class SignatureEditState(
    val text: String = "",
    val saving: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
    val images: List<SignImage> = emptyList(),
    val imageLoading: Boolean = false,
    val imageBusy: Boolean = false,
    val imageError: String? = null,
    val imageUnavailable: Boolean = false,
    val imageMessage: String? = null,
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
 * 签名编辑状态（2.4 / B5.3 写入部分 + 2.11 签名图片区）。
 *
 * 只读展示留在 [UserViewModel]；本 VM 只负责写回：`setSignature` 落库后再 `getSignature`
 * 回读刷新。服务端签名有缓存，回读可能滞后 2~3 秒：回读仍是旧值 / 读失败时，提示里带一句
 * 「服务端缓存可能延迟数秒生效」。
 *
 * [initialSignature] 传 null 表示宿主没带原文进来（例如直接进编辑页），由 [load] 自己读一次。
 *
 * 依赖用 lambda 注入（`AccountApi` / `SignImageApi` 是 final 契约类、单测不便替身），工厂在 UI 层接
 * `container.accountApi` / `container.ngaClient`；写操作全程 `runCatching` 兜底，不让页面崩。
 * 图片相关 lambda 传 null（或未接 [signImageApi]）时图片区是 no-op，正文行为与旧版一致。
 */
class SignatureEditViewModel(
    private val initialSignature: String?,
    private val setSignature: suspend (signature: String) -> String,
    private val getSignature: suspend () -> String,
    private val loadSignImages: (suspend () -> List<SignImage>)? = null,
    private val uploadSignImage: (suspend (dataUrl: String) -> Unit)? = null,
    private val deleteSignImage: (suspend (name: String) -> Unit)? = null,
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
     * 图片区与正文读取相互独立：无论是否带原文进来，进页面都触发一次 [loadImages]；
     * 权限不够时降级，不阻塞正文编辑。
     */
    fun load() {
        loadImages()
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

    // ------------------------------------------------------------ 签名图片（2.11）

    /**
     * 拉取签名图片列表。未接图片依赖时直接返回；权限不够（ApiError detail 含「权限不够」）
     * 置 [SignatureEditState.imageUnavailable] 并清空列表，其它失败写可读 [SignatureEditState.imageError]。
     */
    fun loadImages() {
        val loader = loadSignImages ?: return
        viewModelScope.launch {
            _state.value = _state.value.copy(imageLoading = true, imageError = null)
            runCatching { loader() }
                .onSuccess { images ->
                    _state.value = _state.value.copy(images = images, imageUnavailable = false)
                }
                .onFailure { e ->
                    if (e is NgaApiException.ApiError && e.detail?.contains("权限不够") == true) {
                        _state.value = _state.value.copy(
                            images = emptyList(),
                            imageUnavailable = true,
                            imageError = null,
                        )
                    } else {
                        _state.value = _state.value.copy(imageError = e.userMessage("签名图片加载失败"))
                    }
                }
            _state.value = _state.value.copy(imageLoading = false)
        }
    }

    /**
     * 上传一张图片（dataURL）。[SignatureEditState.imageBusy] 期间连点直接忽略；
     * 成功后回读列表（uget），失败透出可读文案并保留已选内容。
     */
    fun uploadImage(dataUrl: String) {
        val uploader = uploadSignImage ?: return
        if (_state.value.imageBusy) return
        _state.value = _state.value.copy(imageBusy = true, imageError = null)
        viewModelScope.launch {
            runCatching { uploader(dataUrl) }
                .onSuccess { loadImages() }
                .onFailure { e ->
                    _state.value = _state.value.copy(imageError = e.userMessage("签名图片上传失败"))
                }
            _state.value = _state.value.copy(imageBusy = false)
        }
    }

    /**
     * 删除一张签名图片（服务端按 `.u/<短名>` 识别）。成功后回读列表，失败写可读文案。
     */
    fun deleteImage(name: String) {
        val deleter = deleteSignImage ?: return
        if (_state.value.imageBusy) return
        _state.value = _state.value.copy(imageBusy = true, imageError = null)
        viewModelScope.launch {
            runCatching { deleter(name) }
                .onSuccess { loadImages() }
                .onFailure { e ->
                    _state.value = _state.value.copy(imageError = e.userMessage("签名图片删除失败"))
                }
            _state.value = _state.value.copy(imageBusy = false)
        }
    }

    /**
     * 把图片短名包成 BBCode 插到当前签名正文末尾。
     *
     * @param short 短名（`.u/xxx.png` 或纯文件名；缺前缀时补 `.u/`）
     */
    fun insertSignImage(short: String) {
        val normalized = if (short.startsWith(".u/")) short else ".u/$short"
        insertBbCode("[img]$normalized[/img]")
    }

    /** 追加一段 BBCode 到正文末尾（光标同步由 UI 层 [LaunchedEffect] 处理）。 */
    fun insertBbCode(snippet: String) {
        _state.value = _state.value.copy(text = _state.value.text + snippet)
    }

    fun consumeImageMessage() {
        _state.value = _state.value.copy(imageMessage = null)
    }

    // ------------------------------------------------------------ 保存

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
            signImageApi: SignImageApi? = null,
        ): SignatureEditViewModel {
            val loader: (suspend () -> List<SignImage>)? = signImageApi?.let { api ->
                suspend { api.list(uid, api.editContext(uid, opt = 1)) }
            }
            val uploader: (suspend (String) -> Unit)? = signImageApi?.let { api ->
                suspend { dataUrl ->
                    val ctx = api.editContext(uid, opt = 1)
                    api.upload(uid, ctx, dataUrl)
                }
            }
            val deleter: (suspend (String) -> Unit)? = signImageApi?.let { api ->
                suspend { name -> api.delete(uid, name) }
            }
            return SignatureEditViewModel(
                initialSignature = initialSignature,
                setSignature = { accountApi.setSignature(uid, it) },
                getSignature = { accountApi.getSignature(uid) },
                loadSignImages = loader,
                uploadSignImage = uploader,
                deleteSignImage = deleter,
            )
        }
    }
}
