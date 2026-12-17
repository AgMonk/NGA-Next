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
 * 道具背包页状态（B2.9 只读浏览 + 13.4 写操作）。
 *
 * 四态由 [loading] / [items] / [error] / [needLogin] 组合。条目按状态位拆成
 * [available]（可用）与 [unavailable]（锁定 / 使用中 / 出售中 / 等待兑换）两段展示。
 * 写操作进行中由 [busy] / [busyId] 标注；成功后重拉背包，失败文案走 [message] 一次性回执。
 * 13.2 / 13.3 的购买、使用、赠送不在本 VM 提供动作（已裁决排除）。
 */
data class ItemInventoryUiState(
    val loading: Boolean = true,
    val items: List<InventoryItem> = emptyList(),
    val currentPage: Int = 1,
    val morePage: Boolean = false,
    val error: String? = null,
    val needLogin: Boolean = false,
    /** 任一 13.4 写操作进行中（全局防重复提交）。 */
    val busy: Boolean = false,
    /** 当前正在操作的条目 ID；页面级写操作（兑换码 / 解锁）为 null。 */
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
 * 13.4 写操作：[stack] 同类合并、[split] 拆分、[sell] 出售、[storeSell] 挂售、
 * [codeUse] / [codeExchange] 兑换码、[unlock] 解锁库存。
 * 不提供购买 / 使用 / 赠送入口（13.2 / 13.3 已裁决排除）。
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

    // ------------------------------------------------------------ 13.4 写操作

    /** 堆叠：全库同类合并到 [id]（count=0，§12）。 */
    fun stack(id: Long) = runWrite(itemId = id, failureLabel = "堆叠失败") {
        repo.stack(id, count = 0)
    }

    /** 拆分：从 [id] 拆出 [count] 张新独立 ID（§12）；[count] 必须 ≥ 1。 */
    fun split(id: Long, count: Int) {
        if (count <= 0) {
            _message.value = "拆分数量至少为 1"
            return
        }
        runWrite(itemId = id, failureLabel = "拆分失败") { repo.split(id, count) }
    }

    /** 出售：按 [price] 卖出（§13，price 缺省 0；负数在仓库层钳为 0）。 */
    fun sell(id: Long, price: Int) = runWrite(itemId = id, failureLabel = "出售失败") {
        repo.sell(id, price)
    }

    /** 挂售：按 [price] 挂到商店，[useRepu] 对应官方 `use_repu`（§9）。 */
    fun storeSell(id: Long, price: Int, useRepu: Boolean) =
        runWrite(itemId = id, failureLabel = "挂售失败") {
            repo.storeSell(id, price, useRepu)
        }

    /** 兑换码使用：`code` + 可选 `arg`（§8 `codeUse`）。 */
    fun codeUse(code: String, arg: String? = null) {
        if (code.isBlank()) {
            _message.value = "请输入兑换码"
            return
        }
        runWrite(failureLabel = "兑换失败") { repo.codeUse(code.trim(), arg) }
    }

    /**
     * 兑换码操作：[id]（短数字 ID）与 [code] 二选一；[multi] 为真连同 [count] 一起传
     * （§8 `codeExchange`）。
     */
    fun codeExchange(
        id: String? = null,
        code: String? = null,
        multi: Int? = null,
        count: Int? = null,
    ) {
        if (id.isNullOrBlank() && code.isNullOrBlank()) {
            _message.value = "请输入兑换码或道具 ID"
            return
        }
        runWrite(failureLabel = "兑换失败") { repo.codeExchange(id, code, multi, count) }
    }

    /** 解锁库存：[uid] 非空且 > 0 时带上，否则不传（§16）。 */
    fun unlock(uid: Long? = null) = runWrite(failureLabel = "解锁库存失败") {
        repo.unlock(uid)
    }

    /** 消费一次性回执文案（UI 弹完 Snackbar 后调）。 */
    fun consumeMessage() {
        _message.value = null
    }

    /**
     * 写操作统一执行：进行中防重复提交；成功后重拉背包并透出服务端文案，失败只挂错误文案。
     *
     * @param itemId 目标条目 ID；页面级写操作传 null（[busyId] 保持 null）
     * @param failureLabel 失败兜底文案（服务端无 detail 时使用）
     */
    private fun runWrite(
        itemId: Long? = null,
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
