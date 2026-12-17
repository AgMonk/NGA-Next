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

/** 道具商店页状态（B2.8 浏览 + 13.2 购买 / 购买并使用）。 */
data class ItemStoreUiState(
    val loading: Boolean = true,
    val items: List<StoreItem> = emptyList(),
    val currentPage: Int = 1,
    val morePage: Boolean = false,
    /** 大类筛选：0 = 全部；取值见 `ItemType`。 */
    val selectedType: Int = 0,
    val error: String? = null,
    val needLogin: Boolean = false,
    /** 写操作进行中（全局防重复提交）。 */
    val busy: Boolean = false,
    /** 当前正在操作的商店条目 ID。 */
    val busyId: Long? = null,
)

/**
 * 道具商店 VM（B2.8）。
 *
 * 只读：[refresh] / [loadMore] / [selectType]。
 * 13.2 写操作：[buy] 单独购买（激活码 / 徽章），[buyAndUse] 购买并使用（对人 / 对贴）。
 * 成功后重拉当前筛选第一页并透出服务端文案；失败只挂一次性文案。
 */
class ItemStoreViewModel(
    private val repo: ItemRepository,
    private val selfUid: () -> Long?,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ItemStoreUiState())
    val uiState: StateFlow<ItemStoreUiState> = _uiState.asStateFlow()

    /** 一次性回执文案（成功服务端文案 / 失败原因）；UI 弹完后调 [consumeMessage]。 */
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private var loadingMore = false
    private var busy = false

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

    // ------------------------------------------------------------ 13.2 写操作

    /** 购买道具：[count] 必须 ≥ 1；成功后重拉当前筛选第一页。 */
    fun buy(itemId: Long, count: Int) {
        if (count <= 0) {
            _message.value = "购买数量至少为 1"
            return
        }
        runWrite(itemId, "购买失败") { repo.buy(itemId, count) }
    }

    /** 购买并使用：对人 / 对贴道具的 [arg] 已由 [ItemUseLogic.resolveArg] 校验拼装。 */
    fun buyAndUse(itemId: Long, arg: String) {
        if (arg.isBlank()) {
            _message.value = "请先填写使用目标"
            return
        }
        runWrite(itemId, "购买并使用失败") { repo.buyAndUse(itemId, arg) }
    }

    /** 消费一次性回执文案（UI 弹完 Snackbar 后调）。 */
    fun consumeMessage() {
        _message.value = null
    }

    private fun runWrite(itemId: Long, failureLabel: String, block: suspend () -> String) {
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
