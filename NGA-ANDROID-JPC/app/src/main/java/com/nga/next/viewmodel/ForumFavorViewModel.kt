package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.FavoriteForumOrderStore
import com.nga.next.data.applyLocalOrder
import com.nga.next.data.favorForumKey
import com.nga.next.data.moveItem
import com.nga.next.data.moveItemDown
import com.nga.next.data.moveItemUp
import com.nga.next.mmkv.FavoriteForumOrderPrefs
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.FavorForum
import com.nga.webapi.model.FavorGroup
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 社区页「收藏版面」tab 的三态（15.1）；空列表由 UI 出文案，不当错误。 */
sealed interface ForumFavorUiState {
    data object Loading : ForumFavorUiState
    data class Ready(val forums: List<FavorForum>) : ForumFavorUiState
    data class Error(val message: String, val needLogin: Boolean = false) : ForumFavorUiState
}

/**
 * 社区页第一个 tab「收藏版面」（旧 App 的 `MainFavorForumFragment`）。
 *
 * 数据源是 3.4/10.7 的 `nuke.php?__lib=forum_favor2&action=get`：服务端按「数组的数组」
 * 返回分组，App 侧按 `index` 排序后铺平成一行一个版面——旧 App 也只展示一层，不显分组名。
 *
 * 14：铺平后再按 [FavoriteForumOrderStore] 里的本地自定义顺序重排（本地无记录的新项补末尾、
 * 已删除的旧项忽略）；拖拽移动 / 重置默认改动即时写回本地存储，不调服务端写接口。
 *
 * `loadFavor` 用函数注入而不是塞 `ForumApi`，单测可以直接喂假数据；顺序存储走接口注入，
 * 单测用内存 fake，不碰 MMKV。
 *
 * 未登录短路：[selfUidProvider] 返回 null / <=0 时直接落 [ForumFavorUiState.Error]（needLogin），
 * **不发 `forum_favor2` 请求**——该接口对游客必然失败，没必要打一次再做错误映射。
 * 登录态变化由宿主换 VM key（参考 `FavoriteScreen` 的 `favorite-${uid}` 写法）重新拉取。
 */
class ForumFavorViewModel(
    private val loadFavor: suspend () -> List<FavorGroup>,
    orderStore: FavoriteForumOrderStore? = null,
    private val selfUidProvider: () -> Long? = { null },
) : ViewModel() {

    /** 顺序存储：生产用 [FavoriteForumOrderPrefs]；单测传内存 fake。 */
    private val orderStore: FavoriteForumOrderStore = orderStore ?: FavoriteForumOrderPrefs

    private val _uiState = MutableStateFlow<ForumFavorUiState>(ForumFavorUiState.Loading)
    val uiState: StateFlow<ForumFavorUiState> = _uiState.asStateFlow()

    /** 服务端原始顺序快照：重置自定义顺序时回退用，避免为此再发一次请求。 */
    private var serverForums: List<FavorForum> = emptyList()

    init {
        load()
    }

    fun load() {
        val uid = selfUidProvider()
        if (uid == null || uid <= 0) {
            // 未登录：不发请求，直接提示去登录
            _uiState.value = ForumFavorUiState.Error("收藏版面需要登录后查看", needLogin = true)
            return
        }
        _uiState.value = ForumFavorUiState.Loading
        viewModelScope.launch {
            runCatching { loadFavor() }
                .onSuccess { groups ->
                    serverForums = groups.sortedBy { it.index }.flatMap { it.forums }
                    _uiState.value = ForumFavorUiState.Ready(
                        applyLocalOrder(serverForums, orderStore.orderedKeys(), ::favorForumKey),
                    )
                }
                .onFailure { e ->
                    val needLogin = e is NgaApiException.NotLoggedIn
                    val message = if (needLogin) {
                        "收藏版面需要登录后查看"
                    } else {
                        e.message ?: "收藏版面加载失败"
                    }
                    _uiState.value = ForumFavorUiState.Error(message, needLogin)
                }
        }
    }

    /** 上移收藏版面（旧按钮式排序保留入口）；已是第一项 / key 找不到时 no-op，改动即时持久化。 */
    fun moveUp(key: String) = moveKey(key, up = true)

    /** 下移收藏版面（旧按钮式排序保留入口）；已是末项 / key 找不到时 no-op。 */
    fun moveDown(key: String) = moveKey(key, up = false)

    /**
     * 拖拽排序入口（按当前列表索引）：把 [fromIndex] 项移到 [toIndex] 槽位；越界 / 同槽 no-op，
     * 改动即时写回本地顺序存储并刷新 UI 状态。
     */
    fun moveForum(fromIndex: Int, toIndex: Int) = reorderByIndex(fromIndex, toIndex)

    /**
     * 拖拽排序入口（按稳定 key）：把 [fromKey] 项移到 [toKey] 所在槽位；任一 key 找不到 /
     * 同一项时 no-op，改动即时持久化。
     */
    fun moveForum(fromKey: String, toKey: String) {
        val ready = _uiState.value as? ForumFavorUiState.Ready ?: return
        val keys = ready.forums.map(::favorForumKey)
        val from = keys.indexOf(fromKey)
        val to = keys.indexOf(toKey)
        if (from < 0 || to < 0 || from == to) return
        reorderByIndex(from, to)
    }

    private fun reorderByIndex(from: Int, to: Int) {
        val ready = _uiState.value as? ForumFavorUiState.Ready ?: return
        if (from == to) return
        val keys = ready.forums.map(::favorForumKey)
        val nextKeys = moveItem(keys, from, to)
        if (nextKeys == keys) return
        orderStore.replaceAll(nextKeys)
        val byKey = ready.forums.associateBy(::favorForumKey)
        _uiState.value = ForumFavorUiState.Ready(nextKeys.mapNotNull(byKey::get))
    }

    private fun moveKey(key: String, up: Boolean) {
        val ready = _uiState.value as? ForumFavorUiState.Ready ?: return
        val keys = ready.forums.map(::favorForumKey)
        val index = keys.indexOf(key)
        if (index < 0) return
        val nextKeys = if (up) moveItemUp(keys, index) else moveItemDown(keys, index)
        if (nextKeys == keys) return
        orderStore.replaceAll(nextKeys)
        val byKey = ready.forums.associateBy(::favorForumKey)
        _uiState.value = ForumFavorUiState.Ready(nextKeys.mapNotNull(byKey::get))
    }

    /** 重置为服务端默认顺序：清掉本地记录，按服务端快照回排，不重新发请求。 */
    fun resetOrder() {
        orderStore.replaceAll(emptyList())
        _uiState.value = ForumFavorUiState.Ready(serverForums)
    }
}
