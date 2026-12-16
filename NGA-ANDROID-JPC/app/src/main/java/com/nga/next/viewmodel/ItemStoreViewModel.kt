package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.ItemRepository
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.StoreItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 道具商店页状态（B2.8，只读浏览）。
 *
 * 四态由 [loading] / [items] / [error] / [needLogin] 组合：首屏转圈、内容、空列表、错误+重试。
 * 商店只提供列表与详情浏览，**购买 / 购买并使用不在本 VM 提供动作**（写操作本轮排除）。
 */
data class ItemStoreUiState(
    val loading: Boolean = true,
    val items: List<StoreItem> = emptyList(),
    val currentPage: Int = 1,
    val morePage: Boolean = false,
    /** 大类筛选：0 = 全部；取值见 `ItemType`。 */
    val selectedType: Int = 0,
    val error: String? = null,
    val needLogin: Boolean = false,
)

/**
 * 道具商店 VM（B2.8）。
 *
 * 仅调用仓库的只读分页接口；筛选切换重拉第 1 页，[loadMore] 续拉下一页。
 * 不持有任何写操作入口：购买 / 使用 / 赠送 / 堆叠 / 拆分 / 出售 / 挂售 / 兑换 / 解锁
 * 一律不触发请求。
 */
class ItemStoreViewModel(
    private val repo: ItemRepository,
    private val selfUid: () -> Long?,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ItemStoreUiState())
    val uiState: StateFlow<ItemStoreUiState> = _uiState.asStateFlow()

    private var loadingMore = false

    init {
        refresh()
    }

    /** 下拉 / 重试：重拉第 1 页（沿用当前大类筛选）。 */
    fun refresh() {
        if ((selfUid() ?: 0L) <= 0L) {
            _uiState.value = ItemStoreUiState(loading = false, needLogin = true)
            return
        }
        _uiState.value = _uiState.value.copy(loading = true, error = null)
        viewModelScope.launch {
            runCatching { repo.store(page = 1, type = _uiState.value.selectedType.takeIf { it > 0 }) }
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
                        error = it.userMessage("商店加载失败"),
                    )
                }
        }
    }

    /** 切换大类：重拉第 1 页。 */
    fun selectType(type: Int) {
        if (type == _uiState.value.selectedType) return
        _uiState.value = _uiState.value.copy(selectedType = type)
        refresh()
    }

    /** 加载更多：追加下一页条目；无下一页 / 首屏加载中时忽略。 */
    fun loadMore() {
        val cur = _uiState.value
        if (!cur.morePage || cur.loading || loadingMore) return
        loadingMore = true
        viewModelScope.launch {
            runCatching {
                repo.store(page = cur.currentPage + 1, type = cur.selectedType.takeIf { it > 0 })
            }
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
