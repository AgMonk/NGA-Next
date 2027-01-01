package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.TopicHistoryEntry
import com.nga.next.data.TopicHistoryRepository
import com.nga.next.data.matchesKeyword
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 主题浏览历史页状态（B1.5 / A11）。
 *
 * @param loading 是否正在拉取列表
 * @param entries 历史记录（按最近阅读时间倒序）
 * @param error 可读错误文案；null = 无错误
 * @param keyword 关键字（匹配主题标题或作者用户名）；空串 = 不过滤。放在状态里而不是页面
 *   `remember`，因为「点开一条主题 → 返回」时页面会重进组合，关键字必须跟着留下。
 */
data class TopicHistoryUiState(
    val loading: Boolean = false,
    val entries: List<TopicHistoryEntry> = emptyList(),
    val error: String? = null,
    val keyword: String = "",
) {
    /** 列表是否为空（空态文案以此为准；与关键字无关）。 */
    val empty: Boolean get() = entries.isEmpty()

    /** 过滤后真正展示的列表（复用主题列表行渲染的就是这一份）。 */
    val visibleEntries: List<TopicHistoryEntry>
        get() = if (keyword.isBlank()) entries else entries.filter { it.matchesKeyword(keyword) }

    /** 有记录但当前关键字一条都没命中——与「还没有任何浏览记录」是两种空态。 */
    val noMatch: Boolean get() = entries.isNotEmpty() && visibleEntries.isEmpty()
}

/**
 * 主题浏览历史 VM：本地仓库只读列表 + 单条删除 + 清空。
 *
 * 所有仓库异常都在 VM 内吞成可读文案落到 [TopicHistoryUiState.error]，不向上抛；
 * 写操作成功后刷新列表，失败保留现有列表并在 `error` 里提示。
 */
class TopicHistoryViewModel(private val repo: TopicHistoryRepository) : ViewModel() {

    private val _uiState = MutableStateFlow(TopicHistoryUiState())
    val uiState: StateFlow<TopicHistoryUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    /**
     * 重新拉取历史列表。
     *
     * 已经有列表时走**静默刷新**（不置 `loading`）：本页每次回到前台都会 refresh 一次更新
     * 「上次读到第几页」，若置 `loading = true`，页面会先被「加载中」占一帧，`LazyColumn`
     * 随之短暂移出组合，滚动位置就回顶了（点一条主题再返回必然命中）。
     */
    fun refresh() {
        val current = _uiState.value
        val silent = current.entries.isNotEmpty()
        _uiState.value = current.copy(loading = !silent, error = null)
        viewModelScope.launch {
            runCatching { repo.list() }
                .onSuccess { entries ->
                    // 保留关键字：整体重建会把用户输入的关键字清掉（返回本页时搜索态要留着）
                    _uiState.value = _uiState.value.copy(loading = false, entries = entries, error = null)
                }
                .onFailure {
                    val keep = _uiState.value.entries
                    _uiState.value = if (keep.isEmpty()) {
                        _uiState.value.copy(
                            loading = false,
                            error = it.userMessage("加载浏览记录失败"),
                        )
                    } else {
                        // 静默刷新失败：保留现有列表，不把整页换成错误文案
                        _uiState.value.copy(loading = false, entries = keep, error = null)
                    }
                }
        }
    }

    /** 关键字搜索（本地过滤，匹配主题标题或作者用户名）；空串 = 恢复全量。 */
    fun setKeyword(keyword: String) {
        _uiState.value = _uiState.value.copy(keyword = keyword)
    }

    /**
     * 单条删除；成功后刷新列表。
     *
     * 2026-12-31 用户口径：历史页行尾的删除按钮已移除，界面暂时没有入口调用这里，
     * 保留能力（有单测覆盖），后续改成长按 / 侧滑删除时直接用。
     */
    fun remove(tid: Long) {
        viewModelScope.launch {
            runCatching { repo.remove(tid) }
                .onSuccess { refresh() }
                .onFailure {
                    _uiState.value = _uiState.value.copy(error = it.userMessage("删除浏览记录失败"))
                }
        }
    }

    /** 清空全部历史（连同当前关键字一起清掉，回到真正的空态）。 */
    fun clearAll() {
        viewModelScope.launch {
            runCatching { repo.clear() }
                .onSuccess { _uiState.value = _uiState.value.copy(entries = emptyList(), keyword = "") }
                .onFailure {
                    _uiState.value = _uiState.value.copy(error = it.userMessage("清空浏览记录失败"))
                }
        }
    }
}
