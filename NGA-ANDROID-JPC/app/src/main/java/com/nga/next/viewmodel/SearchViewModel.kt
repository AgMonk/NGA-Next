package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.SearchRepository
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.ForumSearchItem
import com.nga.webapi.model.TopicSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 搜索范围三档（11.1，官方三按钮）。 */
enum class SearchContent(val bits: Int, val label: String) {
    TITLE(4, "标题"),
    TITLE_AND_BODY(5, "标题+正文"),
    REPLY(8, "回复"),
}

/**
 * 搜索范围（11.2）：三档互斥——全站 / 单版面 `fid` / 合集 `stid`。
 * 服务端 `fid` 与 `stid` 互斥，故 UI 只让用户选一档，不让两者同时填。
 */
enum class SearchScope(val label: String) {
    ALL("全站"),
    FORUM("版面"),
    COLLECTION("合集"),
}

/** 搜人方式（11.6）：显式选择，不做形态判断——用户名允许纯数字、可与 uid 重叠。 */
enum class PeopleMode { UID, USERNAME }

sealed interface SearchUiState {
    data object Idle : SearchUiState
    data object Loading : SearchUiState

    /** 搜贴结果（显式翻页；回复档每行带命中回复）。 */
    data class Topics(
        val keyword: String,
        val content: SearchContent,
        val page: Int,
        val items: List<TopicSummary>,
        val hasNext: Boolean,
        val hasPrev: Boolean,
    ) : SearchUiState

    /** 搜版面结果（11.5：旧 APP 式显式翻页，`page` 契约未复测，以返回 0 行判到底）。 */
    data class Forums(
        val keyword: String,
        val page: Int,
        val items: List<ForumSearchItem>,
        val hasNext: Boolean,
        val hasPrev: Boolean,
    ) : SearchUiState

    /** 找人结果。 */
    data class Person(val uid: Long) : SearchUiState

    /** 无结果（HTTP 410 + 2048）：官方文案展示，不算失败。 */
    data class NoResult(val text: String) : SearchUiState

    data class Error(val message: String, val needLogin: Boolean = false) : SearchUiState
}

/**
 * 搜索 VM（11.1–11.6）。无结果（410/NoResult）是合法终态，不是异常；
 * 范围要么多版面要么单合集（契约互斥），v1 UI 只给「全站 / 指定版面 fid」两档。
 */
class SearchViewModel(private val repo: SearchRepository) : ViewModel() {

    private val _uiState = MutableStateFlow<SearchUiState>(SearchUiState.Idle)
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private var lastTopicQuery: TopicQuery? = null
    private var lastForumQuery: String? = null

    fun searchTopics(keyword: String, content: SearchContent, fid: Long?, stid: Long? = null, page: Int = 1) {
        if (keyword.isBlank()) return
        val query = TopicQuery(keyword.trim(), content, fid, stid)
        lastTopicQuery = query
        _uiState.value = SearchUiState.Loading
        viewModelScope.launch {
            runCatching { repo.topics(query.keyword, query.content.bits, query.fid, query.stid, page) }
                .onSuccess { page_ ->
                    _uiState.value = SearchUiState.Topics(
                        keyword = query.keyword,
                        content = query.content,
                        page = page_.page,
                        items = page_.items,
                        hasNext = page_.rawRowCount > 0,
                        hasPrev = page_.page > 1,
                    )
                }
                .onFailure { _uiState.value = it.toSearchState() }
        }
    }

    fun nextPage() {
        val q = lastTopicQuery ?: return
        val current = _uiState.value as? SearchUiState.Topics ?: return
        searchTopics(q.keyword, q.content, q.fid, q.stid, current.page + 1)
    }

    fun prevPage() {
        val q = lastTopicQuery ?: return
        val current = _uiState.value as? SearchUiState.Topics ?: return
        if (current.page > 1) searchTopics(q.keyword, q.content, q.fid, q.stid, current.page - 1)
    }

    fun searchForums(keyword: String, page: Int = 1) {
        if (keyword.isBlank()) return
        val trimmed = keyword.trim()
        lastForumQuery = trimmed
        _uiState.value = SearchUiState.Loading
        viewModelScope.launch {
            runCatching { repo.forums(trimmed, page) }
                .onSuccess { items ->
                    if (items.isEmpty()) {
                        // 空数组 = 没有匹配版面（§9.59：合法空形态，不是失败）；翻页空页即到底
                        _uiState.value = SearchUiState.NoResult(if (page > 1) "已到最后一页" else "没有匹配的版面")
                    } else {
                        _uiState.value = SearchUiState.Forums(
                            keyword = trimmed,
                            page = page,
                            items = items,
                            hasNext = items.isNotEmpty(),
                            hasPrev = page > 1,
                        )
                    }
                }
                .onFailure { _uiState.value = it.toSearchState() }
        }
    }

    fun nextForumsPage() {
        val kw = lastForumQuery ?: return
        val current = _uiState.value as? SearchUiState.Forums ?: return
        searchForums(kw, current.page + 1)
    }

    fun prevForumsPage() {
        val kw = lastForumQuery ?: return
        val current = _uiState.value as? SearchUiState.Forums ?: return
        if (current.page > 1) searchForums(kw, current.page - 1)
    }

    /** 搜人：UID 只校验纯数字直接用（不反查）；用户名走 ucp get 反查（需登录态）。 */
    fun findPeople(mode: PeopleMode, input: String) {
        val text = input.trim()
        if (text.isEmpty()) return
        when (mode) {
            PeopleMode.UID -> {
                val uid = text.toLongOrNull()
                _uiState.value = if (uid != null) {
                    SearchUiState.Person(uid)
                } else {
                    SearchUiState.Error("UID 只能是纯数字")
                }
            }

            PeopleMode.USERNAME -> {
                _uiState.value = SearchUiState.Loading
                viewModelScope.launch {
                    runCatching { repo.resolveUidByUsername(text) }
                        .onSuccess { _uiState.value = SearchUiState.Person(it) }
                        .onFailure { _uiState.value = it.toSearchState() }
                }
            }
        }
    }

    private data class TopicQuery(
        val keyword: String,
        val content: SearchContent,
        val fid: Long?,
        val stid: Long?,
    )

    /** 失败分支的落点：410 无结果走 [SearchUiState.NoResult]（合法终态），其余才报错。 */
    private fun Throwable.toSearchState(): SearchUiState = when (this) {
        is NgaApiException.NoResult -> SearchUiState.NoResult(message ?: "没有符合条件的结果")
        is NgaApiException.NotLoggedIn -> SearchUiState.Error(detail ?: "未登录", needLogin = true)
        is NgaApiException.ApiError -> {
            // 搜版面游客态实测（2026-12-14）：200 + `2048:必须登录才能使用此功能`——按需登录引导，不当错误页
            val needLogin = detail?.contains("登录") == true
            SearchUiState.Error(detail ?: userMessage("搜索失败"), needLogin = needLogin)
        }
        is NgaApiException -> SearchUiState.Error(userMessage("搜索失败"))
        else -> SearchUiState.Error(userMessage())
    }
}
