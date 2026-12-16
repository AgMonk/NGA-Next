package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.webapi.api.AvatarApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 头像编辑状态（2.10，契约 `ResourceApi.md` §10 / §12）。
 *
 * - [avatars] 服务端现有头像地址（原样保留 token，不过度改写）；
 * - [removed] 被标记「删除」的现有头像地址（可撤销）；
 * - [pending] 本次新增的图片 dataURL（尚未上传）；
 * - [busy] 上传 / 保存 / 清空中，防连点；
 * - [confirmClear] 「删除全部头像」二次确认弹窗状态。
 */
data class AvatarEditState(
    val loading: Boolean = false,
    val avatars: List<String> = emptyList(),
    val removed: Set<String> = emptySet(),
    val pending: List<String> = emptyList(),
    val busy: Boolean = false,
    val error: String? = null,
    val confirmClear: Boolean = false,
) {
    /** 保留的现有头像（未被标记删除）。 */
    val kept: List<String> get() = avatars.filterNot { it in removed }

    /** 当前总数（保留 + 新增），用于上限与计数展示。 */
    val total: Int get() = kept.size + pending.size
}

/**
 * 头像编辑 VM。
 *
 * 依赖用 suspend lambda 注入（`AvatarApi` 是 final 契约类、单测不便替身）；工厂在 UI 层接
 * `AvatarApi(container.ngaClient)` 并绑定 [uid]。写操作全程 `runCatching` 兜底，失败保留
 * 现有状态只写错误文案，不让页面崩。
 *
 * 闭环：[load] 取上下文 → [save] 把保留项（`keep` 小写）+ 新图一起上传，再 `setAvatar`
 * 持久化；[clearAll] 直接 `set("")` 清空全部头像。
 */
class AvatarEditViewModel(
    private val uid: Long,
    private val loadInfo: suspend () -> AvatarApi.AvatarEditInfo,
    private val upload: suspend (
        checksum: String,
        uploadBase: String,
        keep: List<AvatarApi.AvatarKeep>,
        files: List<String>,
    ) -> String,
    private val set: suspend (avatar: String) -> String,
) : ViewModel() {

    private val _state = MutableStateFlow(AvatarEditState())
    val state: StateFlow<AvatarEditState> = _state.asStateFlow()

    /** 保存 / 清空成功的一次性回执；宿主消费后 [consumeOutcome]。 */
    private val _outcome = MutableStateFlow<String?>(null)
    val outcome: StateFlow<String?> = _outcome.asStateFlow()

    private var checksum: String = ""
    private var uploadBase: String = ""

    /** 写操作连点闸门：进行中再次点击直接忽略。 */
    private var busy = false

    /** 拉取编辑上下文（现有头像 + checksum + 上传端点）。 */
    fun load() {
        _state.value = _state.value.copy(loading = true, error = null)
        viewModelScope.launch {
            runCatching { loadInfo() }
                .onSuccess { info ->
                    checksum = info.checksum
                    uploadBase = info.uploadBase
                    _state.value = _state.value.copy(
                        avatars = info.avatars,
                        removed = emptySet(),
                        pending = emptyList(),
                    )
                }
                .onFailure { e ->
                    _state.value = _state.value.copy(error = e.userMessage("加载头像失败"))
                }
            _state.value = _state.value.copy(loading = false)
        }
    }

    /** 切换某张现有头像的「删除 / 撤销」标记。 */
    fun toggleRemove(url: String) {
        val next = _state.value.removed.toMutableSet()
        if (!next.add(url)) next.remove(url)
        _state.value = _state.value.copy(removed = next)
    }

    /**
     * 新增一张本地图片（dataURL）。超过 [MAX] 张或已满时只写错误文案，不加入；
     * 重复 dataURL 去重（静默忽略）。
     */
    fun addImage(dataUrl: String) {
        val s = _state.value
        if (dataUrl in s.pending) return
        if (s.total >= MAX) {
            _state.value = s.copy(error = "最多 $MAX 张头像")
            return
        }
        _state.value = s.copy(pending = s.pending + dataUrl, error = null)
    }

    /** 移除第 [index] 张待上传新图。 */
    fun removePending(index: Int) {
        val s = _state.value
        if (index !in s.pending.indices) return
        _state.value = s.copy(pending = s.pending.toMutableList().apply { removeAt(index) })
    }

    /**
     * 保存：保留项映射成 [AvatarApi.AvatarKeep]（站内头像传 `keep`，无槽位的绝对 / 站外条目
     * 原样回传），新图由 API 分配槽位；上传成功后调 `set` 持久化。
     *
     * 失败保留现有头像 / 待上传列表，只更新错误文案；busy 期间连点只调一次。
     */
    fun save() {
        if (busy) return
        val s = _state.value
        if (checksum.isBlank()) {
            _state.value = s.copy(error = "头像信息尚未加载，请稍后重试")
            return
        }
        val keep = s.kept.map { url ->
            val slot = AvatarApi.slotOf(url, uid).orEmpty()
            if (slot.isNotEmpty()) AvatarApi.AvatarKeep(slot, "keep") else AvatarApi.AvatarKeep("", url)
        }
        busy = true
        _state.value = s.copy(busy = true, error = null)
        viewModelScope.launch {
            runCatching {
                val url = upload(checksum, uploadBase, keep, s.pending)
                set(url)
            }.onSuccess { serverMessage ->
                _outcome.value = serverMessage.ifBlank { "头像已保存" }
                // 保存成功：清掉待上传与删除标记；现有列表由宿主 onChanged 后重新 load
                _state.value = _state.value.copy(
                    pending = emptyList(),
                    removed = emptySet(),
                )
            }.onFailure { e ->
                _state.value = _state.value.copy(error = e.userMessage("保存头像失败"))
            }
            _state.value = _state.value.copy(busy = false)
            busy = false
        }
    }

    /** 二次确认后清空全部头像（`set("")`）。 */
    fun clearAll() {
        if (busy) return
        busy = true
        _state.value = _state.value.copy(busy = true, error = null, confirmClear = false)
        viewModelScope.launch {
            runCatching { set("") }
                .onSuccess { serverMessage ->
                    _outcome.value = serverMessage.ifBlank { "头像已清空" }
                }
                .onFailure { e ->
                    _state.value = _state.value.copy(error = e.userMessage("删除头像失败"))
                }
            _state.value = _state.value.copy(busy = false)
            busy = false
        }
    }

    /** 打开「删除全部头像」二次确认弹窗。 */
    fun requestClear() {
        _state.value = _state.value.copy(confirmClear = true)
    }

    /** 取消二次确认。 */
    fun cancelClear() {
        _state.value = _state.value.copy(confirmClear = false)
    }

    fun consumeOutcome() {
        _outcome.value = null
    }

    companion object {
        /** 官方上限：最多 5 张头像。 */
        const val MAX = 5

        /** 编辑页工厂：依赖自建（与 SignatureEditViewModel 同口径）。 */
        fun factory(avatarApi: AvatarApi, uid: Long): AvatarEditViewModel = AvatarEditViewModel(
            uid = uid,
            loadInfo = { avatarApi.editInfo(uid) },
            upload = { checksum, uploadBase, keep, files ->
                avatarApi.uploadAvatar(uid, checksum, uploadBase, keep, files)
            },
            set = { avatar -> avatarApi.setAvatar(uid, avatar) },
        )
    }
}
