package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.NoticeRepository
import com.nga.next.data.noticeKey
import com.nga.next.mmkv.NoticeCacheStore
import com.nga.next.mmkv.NoticeReadStore
import com.nga.next.mmkv.NoticeWatermarkStore
import com.nga.next.mmkv.trimNoticeReadMap
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.NoticeBox
import com.nga.webapi.model.NoticeItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface NoticeUiState {
    data object Loading : NoticeUiState

    /**
     * 水位过滤后的三分类信箱（§9.24.1：`time <= 水位` 的条目不再展示）。
     *
     * [readKeys] 是本地已读条目 key 集合（§9.21.1：服务端拉取即已读，未读只能本地判定）；
     * key 不在集合中的条目即未读。
     */
    data class Loaded(
        val box: NoticeBox,
        val watermark: Long,
        val readKeys: Set<String> = emptySet(),
    ) : NoticeUiState

    data class Error(val message: String, val needLogin: Boolean = false) : NoticeUiState
}

/**
 * 提醒消息 VM（9.1–9.4）：
 * - 对齐 nga-kot `NoticeActivity`：**单列表无 tab**，三分类信箱在展示层合并按时间倒序；
 * - 拉取即展示（服务端无增量，`unread` 拉取即归零，§9.21.1）；
 * - 本地未读（§9.21.1）：按账号记录「已读 key → 消息时间」，未读 = 展示条目里不在已读表的那些；
 *   点条目跳转时标已读、支持「全部已读」，已读表上限 500 条且保留最新记录；
 * - 「清空」（本地/远程）= 推进水位到当前最大时间戳（§9.24.1，**空列表不推进**），
 *   并清掉本地已读记录（消息已清空，旧标记失去意义，对齐 web-vite `clearLocal`）；
 *   「清空远程」在水位推进之上再发 `__act=del`（不可逆，报错透传，§9.24.2）。
 *
 * 9.4 的「更多 → 关闭/开启该主题回复提醒」入口已按用户要求取消，本 VM 不再暴露该写操作。
 */
class NoticeViewModel(
    private val repo: NoticeRepository,
    private val watermark: NoticeWatermarkStore,
    private val cache: NoticeCacheStore,
    private val readStore: NoticeReadStore,
    private val selfUidProvider: () -> Long?,
    /** 本地缓存/已读/水位发生变化后通知顶栏角标刷新（独立可测，默认不触发）。 */
    private val onUnreadChanged: (Long) -> Unit = {},
    /** 当前展示的提醒全部已读（含清空后无提醒）时移除系统通知（独立可测，默认不触发）。 */
    private val onAllRead: () -> Unit = {},
) : ViewModel() {

    private val _uiState = MutableStateFlow<NoticeUiState>(NoticeUiState.Loading)
    val uiState: StateFlow<NoticeUiState> = _uiState.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private var busy: Boolean = false

    /** 当前账号的已读记录内存副本：key → 消息时间戳（权重）。 */
    private var readMap: MutableMap<String, Long> = mutableMapOf()

    init {
        load()
    }

    fun reload() = load()

    /**
     * 页面打开时调用：VM 可能因 activity 级 key 复用而保留上次数据，
     * 重新进入提醒页需要再查询一次；首次进入仍在 Loading 时复用进行中的请求，避免重复拉取。
     */
    fun onOpen() {
        if (_uiState.value is NoticeUiState.Loading) return
        load()
    }

    /**
     * 清空提醒（9.2）。`remote=true` 追加 `__act=del`（不可逆）。
     * 水位推进不依赖远程结果：远程失败只提示，本地清空意图已经落地。
     * 本地已读记录一并清掉，避免重新出现的新提醒被旧已读标记误伤。
     */
    fun clearAll(remote: Boolean) {
        val uid = selfUidProvider() ?: return
        val loaded = _uiState.value as? NoticeUiState.Loaded ?: return
        val maxTime = loaded.box.maxTime()
        if (maxTime <= 0) {
            // §9.24.1：无消息可清时水位保持原值，不归零
            _message.value = "当前没有可清空的提醒"
            return
        }
        if (busy) return
        busy = true
        viewModelScope.launch {
            if (remote) {
                runCatching { repo.clearRemote() }
                    .onSuccess { _message.value = "已清空本地与服务端的提醒" }
                    .onFailure { _message.value = "远程清空失败：${it.userMessage()}（本地已隐藏旧提醒）" }
            } else {
                _message.value = "已清空本地提醒"
            }
            watermark.advance(uid, maxTime)
            cache.clear(uid)
            readStore.clear(uid)
            readMap.clear()
            val newState = loaded.copy(
                box = loaded.box.filterBy(maxTime),
                watermark = maxTime,
                readKeys = emptySet(),
            )
            _uiState.value = newState
            onUnreadChanged(uid)
            cancelSystemNotificationIfAllRead(newState)
            busy = false
        }
    }

    /**
     * 标记单条已读（点条目/楼层/查看私信等确认能跳转时调用）。
     *
     * 已读记录按账号持久化；重复标记幂等。未登录或条目缺 uid 时忽略。
     */
    fun markRead(item: NoticeItem) {
        val uid = selfUidProvider() ?: return
        if (uid <= 0) return
        val key = noticeKey(item)
        if (key in readMap) return
        readMap[key] = item.time
        readMap = trimNoticeReadMap(readMap).toMutableMap()
        readStore.save(uid, readMap)
        onUnreadChanged(uid)
        val loaded = _uiState.value as? NoticeUiState.Loaded ?: return
        val newState = loaded.copy(readKeys = readMap.keys.toSet())
        _uiState.value = newState
        cancelSystemNotificationIfAllRead(newState)
    }

    /** 一键全部已读：把当前展示的全部条目写入已读记录。 */
    fun markAllRead() {
        val uid = selfUidProvider() ?: return
        if (uid <= 0) return
        val loaded = _uiState.value as? NoticeUiState.Loaded ?: return
        val items = loaded.box.reply + loaded.box.message + loaded.box.system
        if (items.isEmpty()) {
            _message.value = "当前没有可标记的提醒"
            return
        }
        if (items.none { noticeKey(it) !in readMap }) {
            _message.value = "当前没有未读提醒"
            return
        }
        items.forEach { readMap[noticeKey(it)] = it.time }
        readMap = trimNoticeReadMap(readMap).toMutableMap()
        readStore.save(uid, readMap)
        onUnreadChanged(uid)
        val newState = loaded.copy(readKeys = readMap.keys.toSet())
        _uiState.value = newState
        cancelSystemNotificationIfAllRead(newState)
        _message.value = "已全部标为已读"
    }

    fun consumeMessage() {
        _message.value = null
    }

    private fun load() {
        val uid = selfUidProvider()
        if (uid == null || uid <= 0) {
            _uiState.value = NoticeUiState.Error("提醒需要登录后查看", needLogin = true)
            return
        }
        _uiState.value = NoticeUiState.Loading
        readMap = readStore.load(uid).toMutableMap()
        onUnreadChanged(uid)
        viewModelScope.launch {
            runCatching {
                val fetched = repo.getAll()
                val merged = cache.merge(uid, fetched)
                onUnreadChanged(uid)
                val wm = watermark.get(uid)
                NoticeUiState.Loaded(
                    box = merged.filterBy(wm),
                    watermark = wm,
                    readKeys = readMap.keys.toSet(),
                )
            }
                .onSuccess { state ->
                    _uiState.value = state
                    // 进入提醒页时若当前已无未读（含全部已读/已清空），兜底移除残留系统通知。
                    cancelSystemNotificationIfAllRead(state)
                }
                .onFailure { _uiState.value = it.toNoticeError() }
        }
    }

    private fun cancelSystemNotificationIfAllRead(state: NoticeUiState.Loaded) {
        val items = state.box.reply + state.box.message + state.box.system
        if (items.all { noticeKey(it) in readMap }) onAllRead()
    }

    private fun Throwable.toNoticeError(): NoticeUiState.Error = when (this) {
        is NgaApiException.NotLoggedIn -> NoticeUiState.Error(detail ?: "未登录", needLogin = true)
        is NgaApiException -> NoticeUiState.Error(userMessage())
        else -> NoticeUiState.Error(userMessage())
    }
}

/** 三分类同时按水位过滤（§9.24.3：过滤在展示层，计数/分组同步生效）。 */
fun NoticeBox.filterBy(watermark: Long): NoticeBox = if (watermark <= 0) this else NoticeBox(
    reply = reply.filter { it.time > watermark },
    message = message.filter { it.time > watermark },
    system = system.filter { it.time > watermark },
    unread = unread,
    lasttime = lasttime,
)

/** 当前信箱的最大时间戳（清空水位的取值依据；空信箱返回 0 = 不推进）。 */
fun NoticeBox.maxTime(): Long =
    (reply + message + system).maxOfOrNull { it.time } ?: 0L