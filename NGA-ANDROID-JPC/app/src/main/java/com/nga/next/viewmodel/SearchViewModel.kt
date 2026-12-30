package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.SearchHistoryKind
import com.nga.next.data.SearchHistoryRepository
import com.nga.next.data.SearchRepository
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.ForumSearchItem
import com.nga.webapi.model.TopicSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 搜索范围命中档位（11.1，官方三按钮）：标题 / 标题+正文 / 回复。 */
enum class SearchContent(val bits: Int, val label: String) {
    TITLE(4, "标题"),
    TITLE_AND_BODY(5, "标题+正文"),
    REPLY(8, "回复"),
}

/** 搜索范围候选类型：版面（可多选，最多 5 个）/ 合集（单选且独占）。 */
enum class SearchScopeKind { FORUM, SET }

/** 搜索范围候选项（对齐 web-vite `SearchScopeOption`）：id 可能是负的版面号，统一用 Long。 */
data class SearchScopeOption(
    val id: Long,
    val name: String,
    val kind: SearchScopeKind,
)

/**
 * 搜贴范围（对齐 web-vite `TopicSearchScope`）：
 * - 多选版面 `fids`（最多 [MAX_FIDS] 个）；
 * - 单选合集 `stid`，且独占——有 stid 时 fids 必须为空。
 * 范围必选，不再提供「全站」。
 */
data class TopicSearchScope(
    val fids: List<Long> = emptyList(),
    val stid: Long? = null,
) {
    val isValid: Boolean get() = stid != null || fids.isNotEmpty()

    /** 归一化：stid 非空时清空 fids；否则去重并截取前 5 个。 */
    fun normalized(): TopicSearchScope =
        if (stid != null) TopicSearchScope(fids = emptyList(), stid = stid)
        else TopicSearchScope(fids = fids.distinct().take(MAX_FIDS), stid = null)

    companion object {
        const val MAX_FIDS = 5

        fun forum(fid: Long): TopicSearchScope = TopicSearchScope(fids = listOf(fid))
        fun collection(stid: Long): TopicSearchScope = TopicSearchScope(stid = stid)
    }
}

/** 搜人方式（11.6）：显式选择，不做形态判断——用户名允许纯数字、可与 uid 重叠。 */
enum class PeopleMode { UID, USERNAME }

/**
 * 搜贴表单（关键词 / 命中档 / 范围 / 范围候选）。
 *
 * 放在 VM 里而不是 Composable 的 `remember` 里：从搜索结果点进正文再返回时，SearchScreen 的
 * VM key（`search-<uid>-<requestId>`）没变、还是同一个 VM 实例，表单参数（尤其是用户勾选的
 * 搜索范围与「添加版面」加进来的候选）才不会随 Composition 销毁而丢；每次新入口
 * requestId 递增 → 新 VM → 由 [SearchViewModel.seedTopicForm] 重新按入口默认值播种。
 */
data class TopicSearchForm(
    val keyword: String = "",
    val content: SearchContent = SearchContent.TITLE,
    val scope: TopicSearchScope = TopicSearchScope(),
    val options: List<SearchScopeOption> = emptyList(),
)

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
 * 搜索 VM（11.1–11.6）。无结果（410/NoResult）是合法终态，不是异常。
 *
 * 搜贴范围对齐 web-vite：至少选 1 个版面或合集；多版面走 `fids`（最多 5 个），
 * 合集走 `stid` 且独占。三类搜索实际发起时都会写入同一张 `search_history` 表对应类型。
 */
class SearchViewModel(
    private val repo: SearchRepository,
    private val history: SearchHistoryRepository? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow<SearchUiState>(SearchUiState.Idle)
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private val _topicForm = MutableStateFlow(TopicSearchForm())
    val topicForm: StateFlow<TopicSearchForm> = _topicForm.asStateFlow()
    private var topicFormSeeded = false

    private var lastTopicQuery: TopicQuery? = null
    private var lastForumQuery: String? = null

    /**
     * 入口播种搜贴表单（入口带入的范围 + 候选）。每个 VM = 一次搜索入口，只播种一次：
     * 从搜索结果返回重挂时 [seedTopicForm] 会被再次调到，此时不能再覆盖用户改过的选择。
     */
    fun seedTopicForm(scope: TopicSearchScope, options: List<SearchScopeOption>) {
        if (topicFormSeeded) return
        topicFormSeeded = true
        _topicForm.value = TopicSearchForm(
            keyword = _topicForm.value.keyword,
            content = _topicForm.value.content,
            scope = scope,
            options = mergeScopeOptions(_topicForm.value.options, options),
        )
    }

    fun setTopicKeyword(keyword: String) {
        _topicForm.value = _topicForm.value.copy(keyword = keyword)
    }

    fun setTopicContent(content: SearchContent) {
        _topicForm.value = _topicForm.value.copy(content = content)
    }

    fun setTopicScope(scope: TopicSearchScope) {
        _topicForm.value = _topicForm.value.copy(scope = scope)
    }

    /** 追加范围候选（添加版面 / 收藏版面）：按 (kind, id) 去重，不覆盖已有候选。 */
    fun addTopicScopeOptions(options: List<SearchScopeOption>) {
        if (options.isEmpty()) return
        val merged = mergeScopeOptions(_topicForm.value.options, options)
        if (merged != _topicForm.value.options) {
            _topicForm.value = _topicForm.value.copy(options = merged)
        }
    }

    private fun mergeScopeOptions(
        old: List<SearchScopeOption>,
        new: List<SearchScopeOption>,
    ): List<SearchScopeOption> {
        val out = old.toMutableList()
        for (o in new) {
            if (out.none { it.id == o.id && it.kind == o.kind }) out += o
        }
        return out
    }

    fun searchTopics(
        keyword: String,
        content: SearchContent,
        fids: List<Long> = emptyList(),
        stid: Long? = null,
        page: Int = 1,
    ) {
        val kw = keyword.trim()
        if (kw.isEmpty()) return
        val scope = TopicSearchScope(fids = fids, stid = stid).normalized()
        if (!scope.isValid) {
            _uiState.value = SearchUiState.Error("请至少选择一个搜索版面或合集")
            return
        }
        val query = TopicQuery(kw, content, scope.fids, scope.stid)
        lastTopicQuery = query
        if (page == 1) recordHistory(SearchHistoryKind.TOPIC, kw)
        _uiState.value = SearchUiState.Loading
        viewModelScope.launch {
            runCatching { repo.topics(query.keyword, query.content.bits, query.fids, query.stid, page) }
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
        searchTopics(q.keyword, q.content, q.fids, q.stid, current.page + 1)
    }

    fun prevPage() {
        val q = lastTopicQuery ?: return
        val current = _uiState.value as? SearchUiState.Topics ?: return
        if (current.page > 1) searchTopics(q.keyword, q.content, q.fids, q.stid, current.page - 1)
    }

    fun searchForums(keyword: String, page: Int = 1) {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return
        lastForumQuery = trimmed
        if (page == 1) recordHistory(SearchHistoryKind.FORUM, trimmed)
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
                    recordHistory(SearchHistoryKind.USER, text)
                    SearchUiState.Person(uid)
                } else {
                    SearchUiState.Error("UID 只能是纯数字")
                }
            }

            PeopleMode.USERNAME -> {
                recordHistory(SearchHistoryKind.USER, text)
                _uiState.value = SearchUiState.Loading
                viewModelScope.launch {
                    runCatching { repo.resolveUidByUsername(text) }
                        .onSuccess { _uiState.value = SearchUiState.Person(it) }
                        .onFailure { _uiState.value = it.toSearchState() }
                }
            }
        }
    }

    /**
     * 消费搜人命中态：搜索页拿到 [SearchUiState.Person] 后直接跳用户中心，
     * 这里把状态清回 Idle，避免从用户中心返回时再次自动跳转。
     */
    fun consumePersonResult() {
        if (_uiState.value is SearchUiState.Person) {
            _uiState.value = SearchUiState.Idle
        }
    }

    private fun recordHistory(kind: SearchHistoryKind, keyword: String) {
        val store = history ?: return
        viewModelScope.launch {
            try {
                store.record(kind, keyword)
            } catch (_: Exception) {
                // 历史写入失败不影响搜索主流程
            }
        }
    }

    private data class TopicQuery(
        val keyword: String,
        val content: SearchContent,
        val fids: List<Long>,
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