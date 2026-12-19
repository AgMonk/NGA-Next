package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.ForumHeaderCache
import com.nga.next.data.ForumHeaderInfo
import com.nga.next.data.ForumHeaderRepository
import com.nga.next.data.TopicListRepository
import com.nga.next.ui.forum.forumHeaderInitialExpanded
import com.nga.webapi.api.ForumApi
import com.nga.webapi.api.TopicOrder
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.PrivilegePage
import com.nga.webapi.model.SubForum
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
    /** 手动刷新中（下拉刷新 / 刷新按钮），只驱动刷新指示器；翻页/首次加载不置位。 */
    val refreshing: Boolean = false,
    val error: String? = null,
    /** 403 未登录：UI 要引导去账号页，而不是当成普通错误重试。 */
    val needLogin: Boolean = false,
    /** 当前生效的排序，顶栏按钮直接读它显示状态。 */
    val order: TopicOrder? = null,
    /** 4.3 / 4.7 精华模式：版面走 `recommend=1`，合集走 `content=36`。 */
    val digestOnly: Boolean = false,
    /** 4.4 / 4.6 列表内搜索；非空时列表区改渲染搜索结果。 */
    val search: TopicSearchState? = null,
    /** 父版面 id（`__F.fid`）；合集视图里它是父版面，不是合集 id。 */
    val parentForumFid: Long? = null,
    /** 合集名（`__F.set_topic_subject`）；普通版面视图为 null。 */
    val collectionName: String? = null,
    /** `__F.sub_forums` 子版面 / 合集入口列表。 */
    val subForums: List<SubForum> = emptyList(),
    /** `__F.topped_topic`：版头主题 tid（0/缺失为 null）。翻页不变，属版面级配置。 */
    val forumHeaderTid: Long? = null,
    /** 版头内容（标题 + 主楼 BBCode）；null 表示还没有/取不到，此时整块不显示。 */
    val forumHeader: ForumHeaderInfo? = null,
    /** 版头正文是否展开（初始值来自设置「版头折叠」）。 */
    val forumHeaderExpanded: Boolean = false,
    /** 版头主楼请求中（不阻塞列表）。 */
    val forumHeaderLoading: Boolean = false,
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
 * 版面权限弹窗状态机（`TopicListApi.md` §7）。
 *
 * - [loading] 拉取中；[page] 解析好的权限页；[error] 中文可读文案；
 * - [empty] 表示「弹窗不该有内容」：不在加载、无错误、页面为空——UI 可据此不弹空窗；
 * - [parentOfCollection] 合集视图：合集自身没有权限页，查到的是 `__F.fid` 指向的**父版面**，
 *   UI 必须据此把标题写成「父版面权限」并加一行说明（2026-12-15 用户口径）。
 */
data class PrivilegeUiState(
    val loading: Boolean = false,
    val page: PrivilegePage? = null,
    val error: String? = null,
    val parentOfCollection: Boolean = false,
) {
    val empty: Boolean get() = !loading && error == null && page?.isEmpty != false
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
    /**
     * 6.18 版头取数（`__F.topped_topic` → `read.php?tid=`）。为 null 时整块版头不出现，
     * 既有 fake / 单测不用改。
     */
    private val headerRepo: ForumHeaderRepository? = null,
    /** 版头初始折叠（设置页已移除该选项，默认 false = 展开；保留参数便于单测注入）。 */
    private val headerCollapsedByDefault: () -> Boolean = { false },
    /** 注入时钟，便于单测验证 6 小时 TTL。 */
    private val clock: () -> Long = { System.currentTimeMillis() },
    /**
     * 子版面屏蔽 / 合并写接口（`ForumApi.blockSubForumAdd/Del`）。为 null 时切换入口退化为
     * 「不可配置」；既有 fake / 单测不传也能编译。
     */
    private val forumApi: ForumApi? = null,
) : ViewModel() {

    /** 版头内容内存缓存：翻页复用，用户点刷新（force）才重取。 */
    private val headerCache = ForumHeaderCache()

    /** 当前列表由哪一次「进入版面」打开（宿主路由 entryId）；换一次进入即重置回第 1 页。 */
    private var openedEntryId: Long? = null

    private val _uiState = MutableStateFlow(TopicListUiState())
    val uiState: StateFlow<TopicListUiState> = _uiState.asStateFlow()

    private val _privileges = MutableStateFlow<PrivilegeUiState?>(null)
    /** 权限弹窗状态；null 表示弹窗未打开。 */
    val privileges: StateFlow<PrivilegeUiState?> = _privileges.asStateFlow()

    /** 首次进入 / 切版面用。
     *
     * [fallbackTitle] 是入口格上的显示名：合集（`stid` 有值、`fid` 为 0）拿不到版面名，
     * 不传就会在顶栏显示「版面 0」（2026-12-15 真机踩到）。
     */
    fun open(
        fid: Long,
        stid: Long? = null,
        fallbackTitle: String? = null,
        digestOnly: Boolean = false,
        /** 宿主分配的进入序号：同一序号=从二级页返回重挂（保留页码）；新序号=重新进入版面（回第 1 页）。 */
        entryId: Long = 0L,
    ) {
        val current = _uiState.value
        // 同一路由实例回退：VM 已持有同一版面/合集的数据时，重复 open() 不重置页码、不清列表
        // （页面 LaunchedEffect 重入会再调一次 open；下拉刷新走 refresh()，不走这里）。
        // 只有同一 entryId 才保留；退出后重新进入版面会分配新 entryId，要求从第 1 页重新开始。
        if (current.fid == fid && current.items.isNotEmpty() && current.page > 0 &&
            current.digestOnly == digestOnly && openedEntryId == entryId
        ) return
        openedEntryId = entryId
        _uiState.value = TopicListUiState(
            fid = fid,
            forumName = fallbackTitle,
            loading = true,
            digestOnly = digestOnly,
        )
        // 切版面后旧权限弹窗不能残留
        _privileges.value = null
        load(page = 1, stid = stid)
    }

    /** 手动刷新（D20：每个展示页都要有，语义 force=true），保持当前页。
     *
     * 6.18：`force` 同时透给版头——用户点刷新是唯一会重取版头的路径（翻页只吃缓存）。
     */
    fun refresh(stid: Long? = null) {
        val s = _uiState.value
        if (s.loading) return
        // 版头跟着一起刷新，避免「列表更新了、版头还是旧内容」
        s.forumHeaderTid?.let { loadHeader(it, force = true) }
        _uiState.value = s.copy(loading = true, refreshing = true, error = null, needLogin = false)
        load(page = s.page.coerceAtLeast(1), stid = stid, force = true)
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

    /**
     * 打开权限弹窗：用当前 `fid` 拉取（`TopicListApi.md` §7）。
     *
     * [isCollection] = 合集视图：合集**没有**自己的权限页，`__F.fid` 在合集里指的是它所属的
     * **父版面**（`__F.name` 是父版面名、合集名在 `set_topic_subject`），所以合集下查
     * [TopicListUiState.parentForumFid]，并把「这是父版面权限」写进状态供 UI 标注。
     *
     * `fid == 0`（未定位版面 / 合集拿不到父版面）**不发请求**，只在状态里给可读错误；
     * 注意版面号**可以是负数**（游戏版、网事杂谈 -7 等），不能按 `<= 0` 判无效——
     * 2026-12-15 模拟器实测：`少前2：追放` 进权限弹窗直接报了「合集没有版面权限页」。
     * 异常一律转成中文可读文案（[userMessage]），不向上抛。
     */
    fun openPrivileges(isCollection: Boolean = false) {
        val s = _uiState.value
        val parentOfCollection = isCollection || s.collectionName != null
        val fid = if (parentOfCollection) s.parentForumFid ?: 0L else s.fid
        if (fid == 0L) {
            _privileges.value = PrivilegeUiState(
                error = if (parentOfCollection) "合集没有可查询权限的父版面" else "这个版面没有权限页",
                parentOfCollection = parentOfCollection,
            )
            return
        }
        _privileges.value = PrivilegeUiState(loading = true, parentOfCollection = parentOfCollection)
        viewModelScope.launch {
            try {
                val page = repo.privileges(fid)
                _privileges.value = PrivilegeUiState(
                    loading = false,
                    page = page,
                    parentOfCollection = parentOfCollection,
                )
            } catch (e: Exception) {
                _privileges.value = PrivilegeUiState(
                    loading = false,
                    error = e.userMessage("权限信息加载失败"),
                    parentOfCollection = parentOfCollection,
                )
            }
        }
    }

    /** 关闭权限弹窗：状态回到未打开。 */
    fun dismissPrivileges() {
        _privileges.value = null
    }

    /**
     * 子版面屏蔽 / 合并切换（对齐 web-vite `SubForumsDialog.onSwitch`）。
     *
     * [merged] 是切换后的「合并显示中」新状态：`true` → 取消屏蔽（`blockSubForumDel`，恢复合并）；
     * `false` → 屏蔽（`blockSubForumAdd`，不再合并显示）。服务端无已屏蔽列表读取契约，
     * 成功后先在本地同步该条目状态，下次拉列表再由 bit 刷新。
     *
     * @return 服务端文案（如「操作成功 请刷新页面」）；异常向上抛，由 UI 兜可读文案。
     */
    suspend fun toggleSubForum(fid: Long, sub: SubForum, merged: Boolean): String {
        val api = forumApi ?: return "当前环境不可配置子版面"
        val msg = if (merged) {
            api.blockSubForumDel(fid = fid, mirrorId = sub.mirrorId)
        } else {
            api.blockSubForumAdd(fid = fid, mirrorId = sub.mirrorId)
        }
        _uiState.value = _uiState.value.copy(
            subForums = _uiState.value.subForums.map {
                if (it.id == sub.id && it.mirrorId == sub.mirrorId) it.copy(mergedOverride = merged) else it
            },
        )
        return msg
    }

    private fun load(page: Int, stid: Long?, force: Boolean = false) {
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
                    force = force,
                )
                // 同一页内也可能有重复 tid（置顶 + 合集镜像），去重以保住 LazyColumn 的 key
                _uiState.value = current.copy(
                    forumName = result.forumName ?: current.forumName,
                    // 面包屑 / 子版面：成功分支从页面对象填；失败与翻页不清空，沿用当前值
                    parentForumFid = result.forumFid ?: current.parentForumFid,
                    collectionName = result.collectionName ?: current.collectionName,
                    subForums = result.subForums.ifEmpty { current.subForums },
                    items = result.items.distinctBy { it.tid },
                    page = page,
                    totalRows = result.totalRows,
                    rowsPage = result.rowsPage,
                    rawRows = result.rawRowCount,
                    loading = false,
                    refreshing = false,
                    error = null,
                    needLogin = false,
                )
                // 6.18 版头：tid 变了先撤掉旧版头（避免上一版内容短暂留在新版面），再按需取
                val headerTid = result.forumHeaderTid
                if (headerTid != current.forumHeaderTid) {
                    _uiState.value = _uiState.value.copy(
                        forumHeaderTid = headerTid,
                        forumHeader = null,
                        forumHeaderExpanded = false,
                    )
                }
                if (headerTid != null) loadHeader(headerTid, force = false)
            } catch (e: NgaApiException.NotLoggedIn) {
                _uiState.value = current.copy(
                    loading = false,
                    refreshing = false,
                    needLogin = true,
                    error = e.detail ?: "该版面需要登录后浏览",
                )
            } catch (e: NgaApiException) {
                _uiState.value = current.copy(loading = false, refreshing = false, error = e.message ?: "加载失败")
            } catch (e: Exception) {
                _uiState.value = current.copy(loading = false, refreshing = false, error = e.message ?: "加载失败")
            }
        }
    }

    /** 版头正文展开/收起（只切 UI 态，不重发请求）。 */
    fun toggleForumHeader() {
        val header = _uiState.value.forumHeader ?: return
        if (header.content.isBlank()) return
        _uiState.value = _uiState.value.copy(forumHeaderExpanded = !_uiState.value.forumHeaderExpanded)
    }

    /**
     * 取版头主题主楼（6.18）。
     *
     * 口径（对齐 web-vite `loadForumHeader`）：
     * - 缓存命中且非 [force] → 直接用，不发请求（翻页/切排序都不该重取）；
     * - 失败**静默**：有旧缓存保留旧内容，没有就整块不显示——版头是附加信息，不能拖垮列表；
     * - 换版面时 `load` 会把 [TopicListUiState.forumHeader] 置空，迟到响应按 tid 比对丢弃。
     */
    private fun loadHeader(tid: Long, force: Boolean) {
        val repo = headerRepo ?: return
        val cached = if (force) null else headerCache.get(tid, clock())
        if (cached != null) {
            _uiState.value = _uiState.value.copy(
                forumHeader = cached,
                forumHeaderLoading = false,
                forumHeaderExpanded = forumHeaderInitialExpanded(headerCollapsedByDefault()),
            )
            return
        }
        _uiState.value = _uiState.value.copy(forumHeaderLoading = true)
        viewModelScope.launch {
            try {
                val info = repo.load(tid)
                if (_uiState.value.forumHeaderTid != tid) return@launch // 已切版面，丢弃
                if (info == null) {
                    _uiState.value = _uiState.value.copy(
                        forumHeader = headerCache.get(tid, clock()),
                        forumHeaderLoading = false,
                    )
                    return@launch
                }
                headerCache.put(info, clock())
                _uiState.value = _uiState.value.copy(
                    forumHeader = info,
                    forumHeaderLoading = false,
                    forumHeaderExpanded = forumHeaderInitialExpanded(headerCollapsedByDefault()),
                )
            } catch (e: Exception) {
                if (_uiState.value.forumHeaderTid != tid) return@launch
                // 静默降级：有旧缓存就留着，没有就不显示
                _uiState.value = _uiState.value.copy(
                    forumHeader = headerCache.get(tid, clock()),
                    forumHeaderLoading = false,
                )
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
