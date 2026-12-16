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
 * 道具背包页状态（B2.9，只读浏览）。
 *
 * 四态由 [loading] / [items] / [error] / [needLogin] 组合。条目按状态位拆成
 * [available]（可用）与 [unavailable]（锁定 / 使用中 / 出售中 / 等待兑换）两段展示。
 * 背包只做列表与详情浏览，**使用 / 赠送不在本 VM 提供动作**（写操作本轮排除）。
 */
data class ItemInventoryUiState(
    val loading: Boolean = true,
    val items: List<InventoryItem> = emptyList(),
    val currentPage: Int = 1,
    val morePage: Boolean = false,
    val error: String? = null,
    val needLogin: Boolean = false,
) {
    /** 可用：未命中锁定 / 使用中 / 出售中 / 等待兑换。 */
    val available: List<InventoryItem> get() = items.filter { it.available }

    /** 不可用：命中任一状态标记。 */
    val unavailable: List<InventoryItem> get() = items.filterNot { it.available }
}

/**
 * 道具背包 VM（B2.9）。
 *
 * 仅调用仓库的只读分页接口；不持有任何写操作入口：使用 / 购买并使用 / 赠送 / 堆叠 /
 * 拆分 / 出售 / 挂售 / 兑换 / 解锁一律不触发请求。
 */
class ItemInventoryViewModel(
    private val repo: ItemRepository,
    private val selfUid: () -> Long?,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ItemInventoryUiState())
    val uiState: StateFlow<ItemInventoryUiState> = _uiState.asStateFlow()

    private var loadingMore = false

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
}
