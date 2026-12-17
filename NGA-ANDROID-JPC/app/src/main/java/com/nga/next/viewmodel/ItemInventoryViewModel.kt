package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.ItemRepository
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.InventoryItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 道具背包页状态（B2.9 只读浏览 + 使用）。
 *
 * 四态由 [loading] / [items] / [error] / [needLogin] 组合。条目按状态位拆成
 * [available]（可用）与 [unavailable]（锁定 / 使用中 / 出售中 / 等待兑换）两段展示。
 * 写操作进行中由 [busy] / [busyId] 标注；成功后重拉背包，失败文案走 [message] 一次性回执。
 * 写操作仅提供 [use] 使用库存道具；其它写操作不提供。
 */
data class ItemInventoryUiState(
    val loading: Boolean = true,
    val items: List<InventoryItem> = emptyList(),
    val currentPage: Int = 1,
    val morePage: Boolean = false,
    val error: String? = null,
    val needLogin: Boolean = false,
    /** 写操作进行中（全局防重复提交）。 */
    val busy: Boolean = false,
    /** 当前正在操作的条目 ID。 */
    val busyId: Long? = null,
) {
    /** 可用：未命中锁定 / 使用中 / 出售中 / 等待兑换。 */
    val available: List<InventoryItem> get() = items.filter { it.available }

    /** 不可用：命中任一状态标记。 */
    val unavailable: List<InventoryItem> get() = items.filterNot { it.available }
}

/**
 * 道具背包 VM（B2.9）。
 *
 * 只读：[refresh] 首屏 / 重试，[loadMore] 续页。
 * 写操作：[use] 使用库存道具（`act=use`，`arg` 由 [ItemUseLogic.resolveArg] 拼装）。
 * 不提供购买 / 其它写操作入口（购买在商店 VM）。
 */
class ItemInventoryViewModel(
    private val repo: ItemRepository,
    private val selfUid: () -> Long?,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ItemInventoryUiState())
    val uiState: StateFlow<ItemInventoryUiState> = _uiState.asStateFlow()

    /** 一次性回执文案（成功服务端文案 / 失败原因）；UI 弹完后调 [consumeMessage]。 */
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private var loadingMore = false
    private var busy = false

    init {
        refresh()
    }

    /** 下拉 / 重试：重拉第 1 页。 */
    fun refresh() {
        if ((selfUid() ?: 0L) <= 0L) {
            _uiState.value = ItemInventoryUiState(loading = false, needLogin = true)
            return
        }
        _uiState.value = _uiState.value.copy(loading = true, error = null)
        viewModelScope.launch {
            runCatching { repo.inventory(page = 1) }
                .onSuccess { page ->
                    _uiState.value = _uiState.value.copy(
                        loading = false,
                        items = page.items,
                        currentPage = page.currentPage,
                        morePage = page.morePage,
                    )
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        loading = false,
                        needLogin = it is NgaApiException.NotLoggedIn,
                        error = it.userMessage("背包加载失败"),
                    )
                }
        }
    }

    /** 加载更多：追加下一页条目；无下一页 / 首屏加载中时忽略。 */
    fun loadMore() {
        val cur = _uiState.value
        if (!cur.morePage || cur.loading || loadingMore) return
        loadingMore = true
        viewModelScope.launch {
            runCatching { repo.inventory(page = cur.currentPage + 1) }
                .onSuccess { page ->
                    _uiState.value = cur.copy(
                        items = cur.items + page.items,
                        currentPage = page.currentPage,
                        morePage = page.morePage,
                    )
                }
                .onFailure {
                    _uiState.value = cur.copy(error = it.userMessage("加载更多失败"))
                }
            loadingMore = false
        }
    }

    // ------------------------------------------------------------ 写操作（仅使用）

    /** 使用库存道具（§5，`act=use`）：[arg] 由 [ItemUseLogic.resolveArg] 校验拼装。 */
    fun use(id: Long, arg: String) {
        if (arg.isBlank()) {
            _message.value = "请先填写使用目标"
            return
        }
        runWrite(itemId = id, failureLabel = "使用失败") { repo.use(id, arg) }
    }

    /** 消费一次性回执文案（UI 弹完 Snackbar 后调）。 */
    fun consumeMessage() {
        _message.value = null
    }

    /**
     * 写操作统一执行：进行中防重复提交；成功后重拉背包并透出服务端文案，失败只挂错误文案。
     *
     * @param itemId 目标条目 ID
     * @param failureLabel 失败兜底文案（服务端无 detail 时使用）
     */
    private fun runWrite(
        itemId: Long,
        failureLabel: String,
        block: suspend () -> String,
    ) {
        if (busy) return
        if ((selfUid() ?: 0L) <= 0L) {
            _uiState.value = _uiState.value.copy(needLogin = true, loading = false)
            return
        }
        busy = true
        _uiState.value = _uiState.value.copy(busy = true, busyId = itemId)
        viewModelScope.launch {
            runCatching { block() }
                .onSuccess { text ->
                    _message.value = text.ifBlank { "操作成功" }
                    refresh()
                }
                .onFailure {
                    _message.value = it.userMessage(failureLabel)
                }
            busy = false
            _uiState.value = _uiState.value.copy(busy = false, busyId = null)
        }
    }
}
