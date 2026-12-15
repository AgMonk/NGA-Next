package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.TopicListRepository
import com.nga.webapi.api.TopicOrder
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.TopicSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 版面主题列表的界面状态。
 *
 * 跟 [HomeUiState] 的四态不同，列表页是「内容 + 分页 + 错误」并存：**已有内容时刷新失败**
 * 应该保留旧数据只弹错误条，而不是把整页清空（`开发计划` §4.1 的列表页约定）。
 */
data class TopicListUiState(
    val fid: Long = 0,
    val forumName: String? = null,
    val items: List<TopicSummary> = emptyList(),
    /** 当前页号，从 1 起；0 表示还没加载。 */
    val page: Int = 0,
    val totalRows: Int = 0,
    val rowsPage: Int = 35,
    /** 本页 `__T` 原始行数（含被模型丢弃的行），0 表示这页是空的。 */
    val rawRows: Int = 0,
    val loading: Boolean = false,
    val error: String? = null,
    /** 403 未登录：UI 要引导去账号页，而不是当成普通错误重试。 */
    val needLogin: Boolean = false,
    /** 当前生效的排序，顶栏按钮直接读它显示状态。 */
    val order: TopicOrder? = null,
    /** 4.3 / 4.7 精华模式：版面走 `recommend=1`，合集走 `content=36`。 */
    val digestOnly: Boolean = false,
    /** 4.4 / 4.6 列表内搜索；非空时列表区改渲染搜索结果。 */
    val search: TopicSearchState? = null,
) {
    val isEmpty: Boolean get() = items.isEmpty() && !loading && error == null

    val hasPrev: Boolean get() = page > 1 && !loading

    /**
     * 是否还有下一页。
     *
     * 服务端**不给可翻页总数**：`__ROWS` 是版面主题总数（实测 `fid=7` 为 3770576），
     * 用它算页数会得到十万页；本页行数也会在 34/35 之间浮动，不能拿「不满一页」当末页。
     * 所以只用「上一页请求返回了 0 行」当末页信号（`00-conventions.md` §9.52）。
     */
    val hasNext: Boolean get() = page > 0 && rawRows > 0 && !loading

    val title: String get() = forumName ?: "版面 $fid"

    /**
     * 页码 chip / 跳页弹窗的总页上界（对齐旧 App 右下角 `float_button_pager` 的 `当前页/总页`）。
     *
     * 服务端**不给可翻页总数**（见 [hasNext] 注释），这里沿用旧 App 口径按
     * `ceil(totalRows / rowsPage)` 估算：**只用于 chip 展示和跳页夹值**，不能用它判断末页；
     * 是否还有下一页仍以 [hasNext]（`rawRows > 0`）为准。
     */
    val totalPages: Int
        get() {
            if (rowsPage <= 0 || totalRows <= 0) return page.coerceAtLeast(1)
            val estimate = (totalRows + rowsPage - 1) / rowsPage
            return estimate.coerceAtLeast(page.coerceAtLeast(1))
        }
}

/**
 * 列表内搜索结果（4.4 版面 / 4.6 合集）。
 *
 * 与列表态分开存：退出搜索要能原样回到列表（页码、排序、精华开关都不能丢）。
 * 无结果（HTTP 410 + `2048:没有符合条件的结果`）是合法终态，走 [noResult] 而不是 [error]。
 */
data class TopicSearchState(
    val keyword: String,
    val content: SearchContent,
    val page: Int = 0,
    val items: List<TopicSummary> = emptyList(),
    /** `__T` 原始行数；0 才是真正翻到底（与列表同口径）。 */
    val rawRows: Int = 0,
    val loading: Boolean = false,
    val error: String? = null,
    val needLogin: Boolean = false,
    val noResult: Boolean = false,
) {
    val hasPrev: Boolean get() = page > 1 && !loading

    val hasNext: Boolean get() = page > 0 && rawRows > 0 && !loading
}

/**
 * 版面主题列表（`thread.php?fid=&__output=11`）+ 合集列表（`stid=`）。
 *
 * **翻页模式照旧客户端**：一次取一页、整页替换、显式「上一页 / 下一页」，
 * 不做无限滚动、也不做多页拼接（用户决策：不要滚到底自动续页）。
 * 服务端能接受的 page 很深，靠 [TopicListUiState.hasNext] 的「返回 0 行」收尾。
 */
class TopicListViewModel(
    private val repo: TopicListRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(TopicListUiState())
    val uiState: StateFlow<TopicListUiState> = _uiState.asStateFlow()

    /** 首次进入 / 切版面用。
     *
     * [fallbackTitle] 是入口格上的显示名：合集（`stid` 有值、`fid` 为 0）拿不到版面名，
     * 不传就会在顶栏显示「版面 0」（2026-12-15 真机踩到）。
     */
    fun open(fid: Long, stid: Long? = null, fallbackTitle: String? = null) {
        _uiState.value = TopicListUiState(
            fid = fid,
            forumName = fallbackTitle,
            loading = true,
        )
        load(page = 1, stid = stid)
    }

    /** 手动刷新（D20：每个展示页都要有，语义 force=true），保持当前页。 */
    fun refresh(stid: Long? = null) {
        val s = _uiState.value
        if (s.loading) return
        _uiState.value = s.copy(loading = true, error = null, needLogin = false)
        load(page = s.page.coerceAtLeast(1), stid = stid)
    }

    fun goto(page: Int, stid: Long? = null) {
        val s = _uiState.value
        if (s.loading || page < 1) return
        _uiState.value = s.copy(loading = true, error = null, needLogin = false)
        load(page = page, stid = stid)
    }

    fun next(stid: Long? = null) = goto(_uiState.value.page + 1, stid)

    fun prev(stid: Long? = null) = goto(_uiState.value.page - 1, stid)

    fun setOrder(next: TopicOrder?) {
        _uiState.value = _uiState.value.copy(order = next, page = 1)
        refresh()
    }

    /** 顶栏排序按钮：默认 → 按最后回复 → 按发帖时间 → 默认，循环。 */
    fun cycleOrder() {
        val next = when (_uiState.value.order) {
            null -> TopicOrder.LAST_POST_DESC
            TopicOrder.LAST_POST_DESC -> TopicOrder.POST_DATE_DESC
            TopicOrder.POST_DATE_DESC -> null
        }
        setOrder(next)
    }

    /** 4.3 / 4.7 精华区开关：换入口即回第一页，并退出搜索态。 */
    fun toggleDigest(stid: Long? = null) {
        val s = _uiState.value
        if (s.loading) return
        _uiState.value = s.copy(digestOnly = !s.digestOnly, page = 1, search = null, error = null, needLogin = false)
        load(page = 1, stid = stid)
    }

    /** 4.4 / 4.6 搜索：范围由当前视图决定（版面 fid / 合集 stid），不发全站搜索。 */
    fun search(keyword: String, content: SearchContent, stid: Long? = null) {
        val kw = keyword.trim()
        if (kw.isEmpty()) return
        _uiState.value = _uiState.value.copy(
            search = TopicSearchState(keyword = kw, content = content, loading = true),
        )
        loadSearch(page = 1, stid = stid)
    }

    fun searchNext(stid: Long? = null) {
        val s = _uiState.value.search ?: return
        if (s.loading) return
        loadSearch(page = s.page + 1, stid = stid)
    }

    fun searchPrev(stid: Long? = null) {
        val s = _uiState.value.search ?: return
        if (s.loading || s.page <= 1) return
        loadSearch(page = s.page - 1, stid = stid)
    }

    /** 退出搜索，原样回到列表（列表态在搜索期间一直保留）。 */
    fun exitSearch() {
        _uiState.value = _uiState.value.copy(search = null)
    }

    private fun load(page: Int, stid: Long?) {
        viewModelScope.launch {
            val current = _uiState.value
            val order = current.order
            val digest = current.digestOnly
            try {
                val result = repo.list(
                    fid = current.fid,
                    stid = stid,
                    page = page,
                    orderBy = order,
                    digestOnly = digest,
                )
                // 同一页内也可能有重复 tid（置顶 + 合集镜像），去重以保住 LazyColumn 的 key
                _uiState.value = current.copy(
                    forumName = result.forumName ?: current.forumName,
                    items = result.items.distinctBy { it.tid },
                    page = page,
                    totalRows = result.totalRows,
                    rowsPage = result.rowsPage,
                    rawRows = result.rawRowCount,
                    loading = false,
                    error = null,
                    needLogin = false,
                )
            } catch (e: NgaApiException.NotLoggedIn) {
                _uiState.value = current.copy(
                    loading = false,
                    needLogin = true,
                    error = e.detail ?: "该版面需要登录后浏览",
                )
            } catch (e: NgaApiException) {
                _uiState.value = current.copy(loading = false, error = e.message ?: "加载失败")
            } catch (e: Exception) {
                _uiState.value = current.copy(loading = false, error = e.message ?: "加载失败")
            }
        }
    }

    private fun loadSearch(page: Int, stid: Long?) {
        val current = _uiState.value
        val started = current.search ?: return
        _uiState.value = current.copy(
            search = started.copy(page = page, loading = true, error = null, needLogin = false, noResult = false),
        )
        viewModelScope.launch {
            try {
                val result = repo.search(
                    keyword = started.keyword,
                    content = started.content.bits,
                    fid = current.fid,
                    stid = stid,
                    page = page,
                )
                val now = _uiState.value.search ?: return@launch
                // 期间用户退出搜索或换了关键词：旧响应直接丢弃
                if (now.keyword != started.keyword || now.content != started.content) return@launch
                _uiState.value = _uiState.value.copy(
                    search = now.copy(
                        page = page,
                        items = result.items,
                        rawRows = result.rawRowCount,
                        loading = false,
                    ),
                )
            } catch (e: NgaApiException.NoResult) {
                updateSearch(started) {
                    it.copy(
                        page = page,
                        items = emptyList(),
                        rawRows = 0,
                        loading = false,
                        noResult = true,
                    )
                }
            } catch (e: NgaApiException.NotLoggedIn) {
                updateSearch(started) {
                    it.copy(loading = false, needLogin = true, error = e.detail ?: "搜索需要登录")
                }
            } catch (e: NgaApiException) {
                updateSearch(started) { it.copy(loading = false, error = e.message ?: "搜索失败") }
            } catch (e: Exception) {
                updateSearch(started) { it.copy(loading = false, error = e.message ?: "搜索失败") }
            }
        }
    }

    /** 只更新同一个关键词/范围的搜索态，避免旧请求把新搜索覆盖。 */
    private inline fun updateSearch(
        started: TopicSearchState,
        transform: (TopicSearchState) -> TopicSearchState,
    ) {
        val now = _uiState.value.search ?: return
        if (now.keyword != started.keyword || now.content != started.content) return
        _uiState.value = _uiState.value.copy(search = transform(now))
    }
}
