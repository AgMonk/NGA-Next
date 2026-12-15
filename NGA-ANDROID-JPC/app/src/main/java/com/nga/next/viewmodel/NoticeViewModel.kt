package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.NoticeRepository
import com.nga.next.mmkv.NoticeWatermarkStore
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.NoticeBox
import com.nga.webapi.model.NoticeItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 提醒页三 tab（9.1，官方 notification.js 的 tab 归并：私信事件并入回复栏）。 */
enum class NoticeTab { REPLY, MESSAGE, SYSTEM }

sealed interface NoticeUiState {
    data object Loading : NoticeUiState

    /** 水位过滤后的三分类信箱（§9.24.1：`time <= 水位` 的条目不再展示）。 */
    data class Loaded(
        val box: NoticeBox,
        val watermark: Long,
    ) : NoticeUiState

    data class Error(val message: String, val needLogin: Boolean = false) : NoticeUiState
}

/**
 * 提醒消息 VM（9.1–9.4）：
 * - 拉取即展示（服务端无增量，`unread` 拉取即归零，§9.21.1）；
 * - 「清空」（本地/远程）= 推进水位到当前最大时间戳（§9.24.1，**空列表不推进**）；
 *   「清空远程」在水位推进之上再发 `__act=del`（不可逆，报错透传，§9.24.2）；
 * - 9.4 开关：对条目所属主题设 `no_hint`（pid 取 field 7 仅当它是**我的**楼层——
 *   type 15/17；回复类条目的 field 7 是**对方**的 pid，不能拿来关提醒，一律用 0 主题级）。
 */
class NoticeViewModel(
    private val repo: NoticeRepository,
    private val watermark: NoticeWatermarkStore,
    private val selfUidProvider: () -> Long?,
) : ViewModel() {

    private val _uiState = MutableStateFlow<NoticeUiState>(NoticeUiState.Loading)
    val uiState: StateFlow<NoticeUiState> = _uiState.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private var busy: Boolean = false

    init {
        load()
    }

    fun reload() = load()

    /**
     * 清空提醒（9.2）。`remote=true` 追加 `__act=del`（不可逆）。
     * 水位推进不依赖远程结果：远程失败只提示，本地清空意图已经落地。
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
            _uiState.value = loaded.copy(box = loaded.box.filterBy(maxTime), watermark = maxTime)
            busy = false
        }
    }

    /**
     * 9.4：关闭 / 开启某主题的回复提醒（pid=0 主题级；无读状态接口，由用户菜单显式选）。
     * 成功后给一次性消息提示。
     */
    fun togglePostNotice(item: NoticeItem, noHint: Boolean) {
        if (busy) return
        if (item.tid <= 0) {
            _message.value = "该提醒没有关联的主题，无法设置"
            return
        }
        busy = true
        viewModelScope.launch {
            runCatching { repo.setPostNotice(tid = item.tid, pid = 0, noHint = noHint) }
                .onSuccess {
                    _message.value = if (noHint) "已关闭该主题的回复提醒" else "已开启该主题的回复提醒"
                }
                .onFailure { _message.value = it.userMessage() }
            busy = false
        }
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
        viewModelScope.launch {
            runCatching {
                val box = repo.getAll()
                val wm = watermark.get(uid)
                NoticeUiState.Loaded(box = box.filterBy(wm), watermark = wm)
            }
                .onSuccess { _uiState.value = it }
                .onFailure { _uiState.value = it.toNoticeError() }
        }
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
