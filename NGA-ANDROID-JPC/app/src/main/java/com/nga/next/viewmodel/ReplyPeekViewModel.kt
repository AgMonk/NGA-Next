package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.webapi.api.InvisibleReason
import com.nga.webapi.api.ReplyDiagnosisApi
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.TopicPage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 需求 2：`[pid]` 链式速览**独立路由页面**的 ViewModel（替代旧 `TopicReadViewModel` 里的旁路弹窗速览）。
 *
 * 加载口径对齐 5.8 旧速览：
 * - [open] 直点某层楼：重置为单块并加载；同 pid 已在列表中时不重复重置；
 * - [expandAbove] 块内点 `[pid]` 的「+」：把新块插到当前块上方（同 pid 去重并定位）；
 * - [retry] 单块失败重试；
 * - 读不到楼层才走 5.21 诊断（[ReplyDiagnosisApi.explain]），结论按 pid 缓存。
 *
 * 状态流转复用 [insertPidPeekBlock] / [updatePidPeekBlock] 纯函数，不另造一套块结构。
 *
 * @param readReply 拉取某楼所属页（生产接 `TopicReadApi.readReplyByPid`；测试用 fake 接缝）
 * @param diagnosis 5.21 不可见原因诊断；null 时不诊断（测试 / 游客场景）
 * @param tid 当前主题 id，诊断定位用；版面 fid 未知，统一传 0L 由接口反查归属
 * @param explainOverride 测试接缝：覆盖诊断结果；生产保持默认 null
 */
class ReplyPeekViewModel(
    private val readReply: suspend (pid: Long) -> TopicPage,
    private val diagnosis: ReplyDiagnosisApi? = null,
    private val tid: Long = 0L,
    private val explainOverride: suspend (pid: Long, tid: Long, fid: Long) -> InvisibleReason? = { _, _, _ -> null },
) : ViewModel() {

    private val _state = MutableStateFlow<ReplyPeekState?>(null)

    /** 非空即展示链式速览块列表；页面进入后由 `open(initialPid)` 拉起。 */
    val state: StateFlow<ReplyPeekState?> = _state.asStateFlow()

    /** 速览块 key 单调递增（同一个 pid 去重后由 [ReplyPeekState.lastInsertedKey] 定位）。 */
    private var peekKeySeq = 0L

    /** 5.21 诊断结论按 pid 缓存：诊断是旁路信息，失败一律当「问不出结论」。 */
    private val invisibleReasons = mutableMapOf<Long, InvisibleReason?>()

    /**
     * 打开一层楼：重置为单块并加载。
     *
     * 同 pid 已在列表中时不重复重置——页面重建 / 回退命中同一个 VM 实例时，保留现有块与定位，
     * 不重拉、不把链式展开清掉。
     */
    fun open(pid: Long) {
        if (pid <= 0L) return
        val current = _state.value
        if (current != null && current.blocks.any { it.pid == pid }) return
        val key = ++peekKeySeq
        _state.value = ReplyPeekState(
            blocks = listOf(ReplyPeekBlock(key = key, pid = pid, loading = true)),
            lastInsertedKey = key,
        )
        loadPeekBlock(key, pid)
    }

    /** 块内点 `[pid]` 的「+」：把新块插到 [aboveKey] 块上方（同 pid 去重并定位）。 */
    fun expandAbove(aboveKey: Long, pid: Long) {
        if (pid <= 0L) return
        val current = _state.value ?: return
        val candidateKey = peekKeySeq + 1
        val result = insertPidPeekBlock(current.blocks, aboveKey, pid, candidateKey)
        if (!result.inserted) {
            _state.value = current.copy(lastInsertedKey = result.targetKey)
            return
        }
        peekKeySeq = candidateKey
        _state.value = ReplyPeekState(blocks = result.blocks, lastInsertedKey = result.targetKey)
        loadPeekBlock(result.targetKey, pid)
    }

    /** 单块加载失败后的重试：清掉错误 / 原因并重新加载该块。 */
    fun retry(key: Long) {
        val current = _state.value ?: return
        val block = current.blocks.firstOrNull { it.key == key } ?: return
        _state.value = current.copy(
            blocks = updatePidPeekBlock(current.blocks, key) {
                it.copy(loading = true, error = null, reason = null)
            },
            lastInsertedKey = key,
        )
        loadPeekBlock(key, block.pid)
    }

    private fun loadPeekBlock(key: Long, pid: Long) {
        viewModelScope.launch {
            try {
                val page = readReply(pid)
                val post = pickPeekedPost(page.posts, pid)
                val user = post?.let { page.users[it.authorid] }
                val reason = if (post == null) explainInvisible(pid) else null
                updatePeekBlock(key) {
                    it.copy(
                        loading = false,
                        post = post,
                        user = user,
                        groupName = page.groupNameOf(user),
                        attachBase = page.attachBase,
                        error = if (post == null) "该楼层不存在、审核中或已删除" else null,
                        // 5.21：读不到这一层才去问服务端原因（能读到就没必要多打一次 prepare）
                        reason = reason,
                    )
                }
            } catch (e: NgaApiException) {
                val reason = explainInvisible(pid)
                updatePeekBlock(key) {
                    it.copy(loading = false, error = e.userMessage("速览失败"), reason = reason)
                }
            } catch (e: Exception) {
                val reason = explainInvisible(pid)
                updatePeekBlock(key) {
                    it.copy(loading = false, error = e.userMessage("速览失败"), reason = reason)
                }
            }
        }
    }

    private fun updatePeekBlock(key: Long, transform: (ReplyPeekBlock) -> ReplyPeekBlock) {
        val current = _state.value ?: return
        _state.value = current.copy(blocks = updatePidPeekBlock(current.blocks, key, transform))
    }

    /**
     * 5.21 反查「这楼为什么不可见」。每个 pid 只探测一次；诊断失败一律返回 null，
     * 不能把页面自己的错误态搞坏。版面 fid 未知，传 0L，由接口反查归属。
     */
    private suspend fun explainInvisible(pid: Long): InvisibleReason? {
        if (invisibleReasons.containsKey(pid)) return invisibleReasons[pid]
        val reason = runCatching {
            explainOverride(pid, tid, 0L) ?: diagnosis?.explain(pid, tid.takeIf { it > 0L }, 0L)
        }.getOrNull()
        invisibleReasons[pid] = reason
        return reason
    }
}
