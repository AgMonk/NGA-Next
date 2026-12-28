package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import com.nga.next.data.BlockEntry
import com.nga.next.data.BlockMode
import com.nga.next.data.BlockStore
import com.nga.next.data.BlockTargetType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 屏蔽管理页状态（B2.7 / B3.5）。
 *
 * @property entries 当前全部本地规则（按类型分组展示由 UI 负责）
 * @property message 一次性回执文案；null = 无待提示
 */
data class BlockListUiState(
    val entries: List<BlockEntry> = emptyList(),
    val message: String? = null,
    /** 默认屏蔽方式（官方/额外屏蔽以及新增本地规则使用；本地持久化）。 */
    val defaultMode: BlockMode = BlockMode.HIDE,
) {
    /** 列表是否为空（空态文案以此为准）。 */
    val empty: Boolean get() = entries.isEmpty()
}

/**
 * 屏蔽管理 VM：规则只存本地（[BlockStore]），不发服务端写接口、不改服务端状态。
 *
 * 状态机：init 重读 → 增 / 删 / 清空后整份回写并刷新；重复键忽略并给回执；
 * 清空必须由 UI 二次确认后调 [clearAll]，VM 自身不弹确认框。
 */
class BlockListViewModel(
    private val store: BlockStore,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        BlockListUiState(entries = store.rules(), defaultMode = store.defaultMode()),
    )
    val uiState: StateFlow<BlockListUiState> = _uiState.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    /** 重新从本地存储加载规则（切页返回后兜底刷新）。 */
    fun reload() {
        _uiState.value = _uiState.value.copy(
            entries = store.rules(),
            defaultMode = store.defaultMode(),
        )
    }

    /** 新增规则的预选展示方式（读取本地默认，弹窗默认选中）。 */
    fun defaultMode(): BlockMode = store.defaultMode()

    /** 修改默认屏蔽方式（写本地并立即反映到页面）。 */
    fun setDefaultMode(mode: BlockMode) {
        store.setDefaultMode(mode)
        _uiState.value = _uiState.value.copy(defaultMode = store.defaultMode())
        notify("默认屏蔽方式：${mode.label}")
    }

    /** 屏蔽主题（tid 必须为正）；标题快照可空。重复 tid 忽略。 */
    fun addTopic(tid: Long, title: String? = null, mode: BlockMode = store.defaultMode()) {
        if (tid <= 0L) {
            notify("主题 ID 不合法")
            return
        }
        add(
            BlockEntry(
                type = BlockTargetType.TOPIC,
                targetId = tid,
                targetName = title?.trim()?.ifBlank { null },
                mode = mode,
                createdAt = now(),
            ),
        )
    }

    /** 屏蔽版面 / 子版块：fid 与版面名至少给一个；合集 stid 放 [BlockEntry.targetId]。 */
    fun addForum(fid: Long?, stid: Long?, name: String?, mode: BlockMode = store.defaultMode()) {
        val id = stid ?: fid ?: 0L
        val display = name?.trim()?.ifBlank { null }
        if (id == 0L && display == null) {
            notify("版面 ID 或名称不能都为空")
            return
        }
        add(
            BlockEntry(
                type = BlockTargetType.FORUM,
                targetId = id,
                targetName = display,
                mode = mode,
                createdAt = now(),
            ),
        )
    }

    /** 屏蔽关键词；空白忽略。 */
    fun addKeyword(keyword: String, mode: BlockMode = store.defaultMode()) {
        val kw = keyword.trim()
        if (kw.isEmpty()) {
            notify("关键词不能为空")
            return
        }
        add(
            BlockEntry(
                type = BlockTargetType.KEYWORD,
                targetId = 0L,
                targetName = kw,
                mode = mode,
                createdAt = now(),
            ),
        )
    }

    /** 逐条解除：按 [BlockEntry.key] 定位。 */
    fun remove(entry: BlockEntry) {
        val next = _uiState.value.entries.filterNot { it.key == entry.key }
        persist(next)
        notify("已解除屏蔽")
    }

    /** 一键清空（UI 已二次确认）。 */
    fun clearAll() {
        persist(emptyList())
        notify("已清空全部屏蔽规则")
    }

    /** 消费一次性回执文案（UI 弹完 Snackbar 后调）。 */
    fun consumeMessage() {
        _message.value = null
    }

    private fun add(entry: BlockEntry) {
        val cur = _uiState.value.entries
        if (cur.any { it.key == entry.key }) {
            notify("该对象已在屏蔽名单中")
            return
        }
        persist(cur + entry)
    }

    private fun persist(next: List<BlockEntry>) {
        store.replaceAll(next)
        _uiState.value = _uiState.value.copy(entries = store.rules())
    }

    private fun notify(text: String) {
        _message.value = text
    }

    private fun now(): Long = System.currentTimeMillis()
}
