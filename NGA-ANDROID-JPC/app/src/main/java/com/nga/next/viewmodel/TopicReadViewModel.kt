package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.IpLocationLookup
import com.nga.next.data.ReportHistoryRepository
import com.nga.next.data.ReplyHistoryRepository
import com.nga.next.data.TopicHistoryRepository
import com.nga.next.data.reportHistoryRecordOf
import com.nga.next.data.TopicReadCacheRepository
import com.nga.next.network.NgaNetworkException
import com.nga.next.data.TopicReadFlags
import com.nga.next.data.TopicReadViewMode
import com.nga.next.mmkv.ReputationKindStore
import com.nga.webapi.api.InvisibleReason
import com.nga.webapi.api.ReplyDiagnosisApi
import com.nga.webapi.api.TopicReadApi
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.EditHistoryItem
import com.nga.webapi.model.MedalInfo
import com.nga.webapi.model.NgaUser
import com.nga.webapi.model.TopicHeader
import com.nga.webapi.model.TopicPage
import com.nga.webapi.model.TopicPost
import com.nga.webapi.model.TopicUserMeta
import com.nga.webapi.model.VoteData
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 正文筛选视角（5.4 只看作者 / 5.5 只看我 / 只看楼主 / 5.6 只看匿名）。
 *
 * 前三种走同一个接口参数 `authorid`（`read.php?authorid=`），区别只在取谁的 uid：
 * 楼主取 `__T.authorid`，只看 TA 取点中的那层楼作者，只看我取当前登录 uid。
 *
 * [ANON] 是另一条通道（5.6）：`read.php?tid=&page=&pid=<该楼pid>&opt=512`。`pid` 只是
 * 入口锚点，服务端返回的是**主题内全部匿名楼**，`__ROWS` 变成该视图的总行数
 * （`TopicReadApi.md` §17 / `00-conventions.md` §9.47），与 `authorid` 互斥。
 */
enum class TopicReadFilter(val label: String) {
    ALL("全部楼层"),
    TOPIC_AUTHOR("只看楼主"),
    AUTHOR("只看 TA"),
    ME("只看我"),
    ANON("只看匿名"),
}

/**
 * 主题正文**单页**状态：楼层、用户表、分页信息、加载/错误态以及页内定位标记。
 *
 * 主题级元数据（标题、版面、附件基址、筛选视角等）放在 [TopicReadUiState] 上，
 * 按页码存进 `pages` 后供 `HorizontalPager` 预组合的相邻页直接读取。
 */
data class TopicReadPageState(
    val page: Int = 1,
    val posts: List<TopicPost> = emptyList(),
    val users: Map<Long, NgaUser> = emptyMap(),
    val totalRows: Int = 0,
    val rowsPage: Int = 20,
    val loading: Boolean = false,
    /** 手动刷新进行中（下拉刷新 / 刷新按钮 / 错误条重试），只驱动刷新指示器。 */
    val refreshing: Boolean = false,
    val error: String? = null,
    val needLogin: Boolean = false,
    /**
     * 命中缓存时带回（D22）：位 1=locked 2=canReply 4=needLogin 8=hiddenFloor。
     * 决定回复/编辑入口是否出现，避免「缓存里能回复、点进去 403」。
     */
    val flags: Int = 0,
    val fromCache: Boolean = false,
    /** 是否已经拿到过服务端/缓存结果；空列表也可能是合法终态（例如只看匿名为空）。 */
    val loaded: Boolean = false,
    val pendingFloor: Int? = null,
    val pendingPid: Long? = null,
    val highlightPid: Long? = null,
) {
    val totalPages: Int get() = if (rowsPage <= 0) 1 else ((totalRows + rowsPage - 1) / rowsPage).coerceAtLeast(1)
    val locked: Boolean get() = flags and TopicReadFlags.LOCKED != 0
    val canReply: Boolean get() = flags and TopicReadFlags.CAN_REPLY != 0
    val hasHiddenFloor: Boolean get() = flags and TopicReadFlags.HIDDEN_FLOOR != 0
}

private const val TOPIC_PAGE_CACHE_LIMIT = 5

/**
 * 主题正文页状态。
 *
 * 楼层**只保留服务端实际返回的行**：审核中/隐藏的楼层整行不返回但 `lou` 槽位保留；
 * UI 用 [com.nga.webapi.model.floorSlots] 按槽位补占位（5.20），楼层号不跳号。
 *
 * [pages] 按页码缓存最近访问与预加载的页面；[TopicReadUiState] 上的楼层字段始终是
 * 当前页 [page] 的派生视图，界面旧读取口径无需区分「当前页 / 其它页」。
 */
data class TopicReadUiState(
    val tid: Long = 0,
    /** 主题所在版面（`__T.fid`），7.17 的「本版主题」用它跳版面列表。 */
    val fid: Long = 0,
    val title: String = "",
    val forumName: String? = null,
    /** 当前页码（1 起）。 */
    val page: Int = 1,
    /** 当前视角已知总页数；至少不小于 [page]，便于跳页/尾页校正时临时占位。 */
    val totalPages: Int = 1,
    val pages: Map<Int, TopicReadPageState> = emptyMap(),
    /** 当前筛选视角；[TopicReadFilter.ALL] 时 `authorid` 不传。 */
    val filter: TopicReadFilter = TopicReadFilter.ALL,
    /** 筛选目标 uid（[TopicReadFilter.AUTHOR] 时是点中的作者，[ME] 时是当前登录 uid）。 */
    val filterAuthorId: Long = 0L,
    /**
     * 5.6 只看匿名楼层的入口锚点 `pid`（[TopicReadFilter.ANON] 时有效）。
     *
     * 服务端只把它当入口：返回的是**整个主题的全部匿名楼**，所以翻页时这个值保持不变，
     * 不能按「该 pid 那一层」过滤。
     */
    val filterAnonPid: Long = 0L,
    /** 主题作者 uid（`__T.authorid`），「只看楼主」用它，翻到第 2 页也不会丢。 */
    val topicAuthorId: Long = 0L,
    /**
     * 主题投票 / 投注 / 评分（5.10）。主题级数据（`__T.post_misc_var.vote`），
     * 某一页回包缺少该字段时沿用已拿到的值。
     */
    val vote: VoteData? = null,
    /** 附件基址（`__GLOBAL._ATTACH_BASE_VIEW`），正文里 `[img]./mon_…` 相对路径要靠它拼。 */
    val attachBase: String? = null,
    /**
     * 用户组 / 徽章 / 声望 / 自定义等级（`__U.__GROUPS`、`__U.__MEDALS`、`__U.__REPUTATIONS`、
     * `__F.custom_level`）。游客视角或老缓存命中时可能为空，此时楼层只显示基础信息。
     */
    val userMeta: TopicUserMeta = TopicUserMeta(),
    /**
     * 7.7 作者 IP 属地（uid → 省级名）。**只放已查过的 uid**：值为 null 表示查过但没有数据，
     * 键不存在表示还没查（或设置没开）。数据源见 [com.nga.next.data.IpLocationLookup]。
     */
    val ipLocations: Map<Long, String?> = emptyMap(),
    /**
     * 主题头 `__T`（作者 / 最后回复者 / 发帖时间 / 回复数）。
     *
     * 主题历史表要记作者 uid、作者用户名、最后回复者与发帖时间（历史页复用主题列表行），
     * 这些字段只在 `__T` 里有，所以把整份 header 挂在状态上，写历史时直接取；
     * 分页回包缺 `__T` 时沿用上一次的（同 `vote` 口径）。
     */
    val header: TopicHeader? = null,
) {
    /** 指定页状态；尚未加载/预取的页返回加载中占位，避免相邻页先闪空态。 */
    fun pageOf(target: Int): TopicReadPageState =
        pages[target] ?: TopicReadPageState(page = target, loading = tid > 0L)

    val currentPage: TopicReadPageState get() = pageOf(page)
    val posts: List<TopicPost> get() = currentPage.posts
    val users: Map<Long, NgaUser> get() = currentPage.users
    val totalRows: Int get() = currentPage.totalRows
    val rowsPage: Int get() = currentPage.rowsPage
    val loading: Boolean get() = currentPage.loading
    val refreshing: Boolean get() = currentPage.refreshing
    val error: String? get() = currentPage.error
    val needLogin: Boolean get() = currentPage.needLogin
    val flags: Int get() = currentPage.flags
    val fromCache: Boolean get() = currentPage.fromCache
    val pendingFloor: Int? get() = currentPage.pendingFloor
    val pendingPid: Long? get() = currentPage.pendingPid
    val highlightPid: Long? get() = currentPage.highlightPid

    val hasPrev: Boolean get() = page > 1
    val hasNext: Boolean get() = page < totalPages
    val locked: Boolean get() = flags and TopicReadFlags.LOCKED != 0
    val canReply: Boolean get() = flags and TopicReadFlags.CAN_REPLY != 0
    val hasHiddenFloor: Boolean get() = flags and TopicReadFlags.HIDDEN_FLOOR != 0

    /** 顶栏「视图」按钮上的短标签。 */
    val filterLabel: String
        get() = when (filter) {
            TopicReadFilter.ALL -> "全部"
            TopicReadFilter.TOPIC_AUTHOR -> "只看楼主"
            TopicReadFilter.AUTHOR -> filterAuthorId.let { if (it > 0) "只看 ${userNameOf(it)}" else "只看 TA" }
            TopicReadFilter.ME -> "只看我"
            TopicReadFilter.ANON -> "只看匿名"
        }

    val isFiltered: Boolean get() = filter != TopicReadFilter.ALL

    /** 筛选态下所有视角（含作者/匿名）仍按绝对 lou 槽位分页，总行数/页码口径一致。 */
    val filterHint: String?
        get() = when (filter) {
            TopicReadFilter.ALL -> null
            TopicReadFilter.TOPIC_AUTHOR -> "只看楼主 · 共 ${totalRows} 层"
            TopicReadFilter.AUTHOR -> "只看 ${userNameOf(filterAuthorId)} · 共 ${totalRows} 层"
            TopicReadFilter.ME -> "只看我 · 共 ${totalRows} 层"
            // 5.6：`__ROWS` 是「只看匿名」这个视图的总行数，不是全帖楼层数（§9.47 第 1 条）
            TopicReadFilter.ANON -> "只看匿名楼层 · 共 ${totalRows} 层"
        }

    private fun userNameOf(uid: Long): String =
        users[uid]?.username?.takeIf { it.isNotBlank() } ?: "UID:$uid"

    fun groupNameOf(user: NgaUser?): String? = userMeta.groupNameOf(user)

    fun medalsOf(user: NgaUser?): List<MedalInfo> = userMeta.medalsOf(user)

    /** 写入某页状态；[select] 为 true 时同时切到该页。只保留当前页附近最多 5 页。 */
    internal fun withPageState(
        pageState: TopicReadPageState,
        select: Boolean = false,
        totalPages: Int = this.totalPages,
    ): TopicReadUiState {
        val merged = pages + (pageState.page to pageState)
        val nextPage = if (select) pageState.page else page
        val kept = if (merged.size <= TOPIC_PAGE_CACHE_LIMIT) {
            merged
        } else {
            merged.entries
                .sortedBy { kotlin.math.abs(it.key - nextPage) }
                .take(TOPIC_PAGE_CACHE_LIMIT)
                .associate { it.key to it.value }
        }
        return copy(
            pages = kept,
            page = nextPage,
            totalPages = maxOf(totalPages, nextPage, 1),
        )
    }

    internal fun updateCurrentPage(
        page: Int = this.page,
        select: Boolean = false,
        transform: (TopicReadPageState) -> TopicReadPageState,
    ): TopicReadUiState {
        val base = pageOf(page)
        val updated = transform(base.copy(page = page))
        return withPageState(updated, select = select)
    }
}

/**
 * 手动刷新的起始状态：置当前页 [TopicReadPageState.loading] 与 [TopicReadPageState.refreshing]，
 * 同时清掉错误条与楼层定位高亮；已经在加载中时原样返回（连点不重置）。
 *
 * 下拉刷新与右下刷新按钮都走同一个 [TopicReadViewModel.refresh]，指示器动画只认
 * [TopicReadPageState.refreshing]，不会被翻页 / 切筛选的 [TopicReadPageState.loading] 误触发。
 */
internal fun TopicReadUiState.beginManualRefresh(): TopicReadUiState {
    if (loading) return this
    val current = currentPage.copy(
        page = page,
        loading = true,
        refreshing = true,
        error = null,
        highlightPid = null,
    )
    return withPageState(current)
}

/**
 * 5.12 编辑历史弹窗：版本列表 + 选中版本的正文。
 *
 * `versionContent` 是服务端原文，**带 `[beforeeditby]<uid>` 前缀**，剥离在 UI 侧
 * （`ui/floor/EditHistoryDialog.kt`），这里保持契约层原样。
 */
data class EditHistoryState(
    val tid: Long = 0,
    val pid: Long = 0,
    val loading: Boolean = false,
    val items: List<EditHistoryItem> = emptyList(),
    val error: String? = null,
    val selected: EditHistoryItem? = null,
    val versionLoading: Boolean = false,
    val versionContent: String? = null,
    val versionError: String? = null,
) {
    /** 「真的没有备份」：备份要距发布/上次编辑 >5 分钟才产生，空列表 ≠ 没编辑过。 */
    val empty: Boolean get() = !loading && error == null && items.isEmpty()
}

/**
 * 5.13 举报弹窗。
 *
 * [reasons] 为空表示预定义理由没取到（游客/接口异常），UI 用内置词表兜底——
 * 举报本身仍然可以手写理由提交，所以这里不当错误处理。
 */
data class ReportState(
    val tid: Long = 0,
    val pid: Long = 0,
    val loading: Boolean = false,
    val reasons: List<String> = emptyList(),
    val submitting: Boolean = false,
    val error: String? = null,
    /** 成功回执文案（服务端原文，如「操作成功」）。 */
    val receipt: String? = null,
    /** A10 / B1.7 举报落库用快照：目标主题标题（openReport 时带入，避免提交前翻页/刷新丢上下文）。 */
    val targetTitle: String? = null,
    /** A10 / B1.7 举报落库用快照：目标楼层正文（BBCode 原文）。 */
    val targetContent: String? = null,
    /** A10 / B1.7 举报落库用快照：目标楼层用户名。 */
    val targetUsername: String? = null,
    /** A10 / B1.7 举报落库用快照：目标楼层作者 uid（匿名/无 uid 为 null）。 */
    val targetUserId: Long? = null,
)

/**
 * 把一次赞 / 踩的服务端增量落到楼层列表上。
 *
 * - `value = 1` 改 `score`（赞数），`value = -1` 改 `score2`（踩数）；
 * - 取消时服务端回 -1，计数下限为 0（旧缓存/并发脏数据也不显示负数）；
 * - 只替换命中 `pid` 的那一层，其余楼层保持原对象；
 * - 热评 / 评论（贴条）也带独立 pid，可单独赞踩，递归命中的子项一并更新。
 */
internal fun applyRateDelta(
    posts: List<TopicPost>,
    pid: Long,
    value: Int,
    delta: Int,
): List<TopicPost> {
    if (delta == 0) return posts
    return posts.map { post -> applyRateDeltaToPost(post, pid, value, delta) }
}

private fun postContainsPid(post: TopicPost, pid: Long): Boolean =
    post.pid == pid ||
        post.comments.any { postContainsPid(it, pid) } ||
        post.hotReplies.any { postContainsPid(it, pid) }

private fun applyRateDeltaToPost(
    post: TopicPost,
    pid: Long,
    value: Int,
    delta: Int,
): TopicPost {
    if (!postContainsPid(post, pid)) return post
    val updated = if (post.pid == pid) {
        when (value) {
            1 -> post.copy(score = (post.score + delta).coerceAtLeast(0))
            -1 -> post.copy(score2 = (post.score2 + delta).coerceAtLeast(0))
            else -> post
        }
    } else {
        post
    }
    val comments = if (updated.comments.any { postContainsPid(it, pid) }) {
        updated.comments.map { applyRateDeltaToPost(it, pid, value, delta) }
    } else {
        updated.comments
    }
    val hotReplies = if (updated.hotReplies.any { postContainsPid(it, pid) }) {
        updated.hotReplies.map { applyRateDeltaToPost(it, pid, value, delta) }
    } else {
        updated.hotReplies
    }
    if (comments === updated.comments && hotReplies === updated.hotReplies) return updated
    return updated.copy(comments = comments, hotReplies = hotReplies)
}

/**
 * 主题正文（`read.php?__output=8`）。
 *
 * 一页一取，不做 Paging3：正文页的翻页是**显式跳页**（顶栏上一页/下一页）。
 *
 * 缓存口径（`topic_read_cache`，D22）：
 * - 键 = `tid + page + view_mode + anon_key + uid`，本类只负责一个视图的读写；
 * - TTL 2 分钟，过期当未命中；[refresh] 走 `force=true` 跳过缓存并覆盖；
 * - 未登录/只读时 `uid = 0`、`view_mode = read_only`，不会读到登录态的 `canReply`。
 */
class TopicReadViewModel(
    private val api: TopicReadApi,
    private val cache: TopicReadCacheRepository,
    private val uidProvider: () -> Long?,
    private val viewMode: TopicReadViewMode = TopicReadViewMode.NORMAL,
    private val anonKey: String = "",
    /** 7.7 IP 属地查询；为 null 时不查（测试/只读场景）。 */
    private val ipLocation: IpLocationLookup? = null,
    /**
     * 5.21 「这楼为什么不可见」诊断（只读 prepare）；为 null 时不诊断（测试 / 游客场景）。
     *
     * 只在读不到某层楼时问一次，结果按 pid 记住，翻页/重组不会重复请求。
     */
    private val diagnosis: ReplyDiagnosisApi? = null,
    /**
     * B1.5 / A11 主题浏览历史；为 null 时不记录（测试 / 只读演示场景）。
     *
     * 只在「全部楼层」视角下记录：筛选视角的页码是过滤后的偏移，恢复回去会错位。
     */
    private val history: TopicHistoryRepository? = null,
    /** A10 / B1.7 举报历史（本地 Room 表 `report_history`）；为 null 时不记录（测试场景）。 */
    private val reportHistory: ReportHistoryRepository? = null,
    /** A09 / B1.6 回复历史；为 null 时不记录（测试场景）。仅「全部楼层」视角落库。 */
    private val replyHistory: ReplyHistoryRepository? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(TopicReadUiState())
    val uiState: StateFlow<TopicReadUiState> = _uiState.asStateFlow()

    /** 主题/筛选代际：切主题或切视角时递增，旧请求返回后直接丢弃。 */
    private var pageGeneration = 0L
    /** 当前在途的分页请求：当前页、预取相邻页与 pid 锚点请求可并行，但同 key 不重复。 */
    private val pageJobs = mutableMapOf<String, Job>()

    private fun resetPageRequests() {
        pageGeneration++
        pageJobs.values.forEach { it.cancel() }
        pageJobs.clear()
    }

    /** 已经发起过查询的 uid：翻页/重组会反复触发请求，这里去重（结果仍在 [ipLocation] 的缓存里）。 */
    private val ipRequested = mutableSetOf<Long>()
    /** 空结果（无属地/失败）自动重查次数：避免限流或瞬时失败被当成最终结果永久不显示 */
    private val ipNullRetries = mutableMapOf<Long, Int>()

    /** 本 VM 是否已完成首次进入；同实例回退（二级页返回）重复 open() 不再按默认参数重新定位。 */
    private var entered = false

    /**
     * 上一次进入本主题时宿主给的入口序号（见 [open] 的 `entryId`）。
     *
     * 视图按 tid 在 Activity 级 ViewModelStore 里常驻：从列表再点同一个主题时 VM 还活着，
     * 只有序号变了才说明这是「重新点进来」，必须按当前入口参数（行为设置 / 历史恢复）重新定位，
     * 不能沿用上次停在 VM 里的页；序号不变才是「从二级页返回重挂」，保持当前页（bug②）。
     */
    private var lastEntryId = 0L

    /** 宿主返回刷新令牌：编辑 / 回复成功回到正文页时递增，同令牌只强制刷新一次。 */
    private var lastRefreshId = 0L

    /** 编辑成功等场景返回正文页：令牌变化时按当前页 force 重拉（保留当前页码）。 */
    fun refreshOnReturn(refreshId: Long) {
        if (refreshId <= 0L || refreshId == lastRefreshId) return
        lastRefreshId = refreshId
        refresh()
    }

    /**
     * 7.7：给当前页楼层的作者拉 IP 属地。**串行**逐个查（并发会撞 `ucp` 限流），
     * 命中缓存时立即回填。调用方负责按设置开关决定要不要调。
     */
    fun requestIpLocations(authors: Collection<Long>) {
        val lookup = ipLocation ?: return
        val known = _uiState.value.ipLocations
        val targets = authors.asSequence()
            .filter { it > 0L && it !in known && it !in ipRequested }
            .distinct()
            .toList()
        if (targets.isEmpty()) return
        ipRequested += targets
        viewModelScope.launch {
            val retryLater = mutableListOf<Long>()
            for (uid in targets) {
                val location = lookup.lookup(uid)
                if (location != null) {
                    _uiState.value = _uiState.value.copy(
                        ipLocations = _uiState.value.ipLocations + (uid to location),
                    )
                } else {
                    // 不把 null 写成终态（503/瞬时失败时以后仍要能补查）；无属地由仓库会话内 missing 兜底
                    val tries = ipNullRetries.getOrDefault(uid, 0)
                    if (tries < 1) {
                        ipNullRetries[uid] = tries + 1
                        retryLater += uid
                    } else {
                        ipRequested.remove(uid)
                    }
                }
            }
            if (retryLater.isNotEmpty()) {
                ipRequested -= retryLater.toSet()
                delay(2_000)
                requestIpLocations(retryLater)
            }
        }
    }

    // ---------------------------------------------------------------- 5.8 单楼速览

    private val _peek = MutableStateFlow<ReplyPeekState?>(null)

    /** 非空即弹「回复内容」链式速览；正文里点 `[pid]` 的「+」按钮时进来。 */
    val peek: StateFlow<ReplyPeekState?> = _peek.asStateFlow()

    /** 速览块 key 单调递增（同一个 pid 去重后由 [ReplyPeekState.lastInsertedKey] 定位）。 */
    private var peekKeySeq = 0L

    /**
     * 速览一层楼：`read.php?pid=`（与当前页码、筛选视角无关）。
     *
     * 不写正文缓存：速览是一次性的旁路查询，落缓存只会让「同一 pid 两种数据源」不同步。
     * 打开新速览会重置为单块；之后在弹窗里点其它 `[pid]` 的「+」由 [expandPeekAbove] 链式插入。
     */
    fun peekReply(pid: Long) {
        if (pid <= 0) return
        val key = ++peekKeySeq
        _peek.value = ReplyPeekState(
            blocks = listOf(ReplyPeekBlock(key = key, pid = pid, loading = true)),
            lastInsertedKey = key,
        )
        loadPeekBlock(key, pid)
    }

    /** 在速览弹窗内点 `[pid]` 的「+」：把新块插到 [aboveKey] 块上方（同 pid 去重并定位）。 */
    fun expandPeekAbove(aboveKey: Long, pid: Long) {
        if (pid <= 0) return
        val current = _peek.value ?: return
        val candidateKey = peekKeySeq + 1
        val result = insertPidPeekBlock(current.blocks, aboveKey, pid, candidateKey)
        if (!result.inserted) {
            _peek.value = current.copy(lastInsertedKey = result.targetKey)
            return
        }
        peekKeySeq = candidateKey
        _peek.value = ReplyPeekState(blocks = result.blocks, lastInsertedKey = result.targetKey)
        loadPeekBlock(result.targetKey, pid)
    }

    /** 速览块加载失败后的重试。 */
    fun retryPeek(key: Long) {
        val current = _peek.value ?: return
        val block = current.blocks.firstOrNull { it.key == key } ?: return
        _peek.value = current.copy(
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
                val page = api.readReplyByPid(pid)
                if (page.userMeta.reputationNames.isNotEmpty()) {
                    runCatching { ReputationKindStore.merge(page.userMeta.reputationNames) }
                }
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
        val current = _peek.value ?: return
        _peek.value = current.copy(blocks = updatePidPeekBlock(current.blocks, key, transform))
    }

    /**
     * 通过 `read.php?pid=` 反查 pid 所属主题 tid（web-vite `fetchReplyLocation` 的安卓等价能力，
     * 复用既有 `readReplyByPid`）；查不到返回 null，由调用方提示「楼层定位失败：…」。
     */
    suspend fun resolveReplyTid(pid: Long): Long? {
        if (pid <= 0L) return null
        val page = api.readReplyByPid(pid)
        val post = pickPeekedPost(page.posts, pid) ?: page.posts.firstOrNull()
        return post?.tid?.takeIf { it > 0L }
            ?: page.header?.tid?.takeIf { it > 0L }
    }

    /**
     * 5.21 反查「这楼为什么不可见」。
     *
     * 每个 pid 只探测一次（[invisibleReasons]），失败一律当「问不出结论」——
     * 诊断是旁路信息，不能把页面自己的错误态搞坏。
     */
    private val invisibleReasons = mutableMapOf<Long, InvisibleReason?>()

    suspend fun explainInvisible(pid: Long): InvisibleReason? {
        val api = diagnosis ?: return null
        if (invisibleReasons.containsKey(pid)) return invisibleReasons[pid]
        val state = _uiState.value
        val reason = runCatching {
            api.explain(
                pid = pid,
                tid = state.tid.takeIf { it > 0L },
                fid = state.fid.takeIf { it != 0L },
            )
        }.getOrNull()
        invisibleReasons[pid] = reason
        return reason
    }

    fun dismissPeek() {
        _peek.value = null
    }

    // ---------------------------------------------------------------- 5.12 编辑历史

    private val _editHistory = MutableStateFlow<EditHistoryState?>(null)

    /** 非空即弹「编辑历史」对话框。 */
    val editHistory: StateFlow<EditHistoryState?> = _editHistory.asStateFlow()

    /**
     * 查编辑历史：`nuke.php?__lib=edit_history`。
     *
     * 服务端只允许**作者本人 / 版主**查，他人楼层回「权限不够」——照原样透出文案，
     * 不要改写成「没有编辑记录」（两者语义完全不同）。
     */
    fun openEditHistory(tid: Long, pid: Long) {
        if (tid <= 0) return
        _editHistory.value = EditHistoryState(tid = tid, pid = pid, loading = true)
        viewModelScope.launch {
            try {
                val items = api.editHistory(tid = tid, pid = pid)
                _editHistory.value = EditHistoryState(tid = tid, pid = pid, items = items)
            } catch (e: Exception) {
                _editHistory.value = EditHistoryState(
                    tid = tid,
                    pid = pid,
                    error = e.userMessage("编辑历史查询失败"),
                )
            }
        }
    }

    /** 取某个历史版本的正文（`read.php?view_edit_bakup=`）。 */
    fun selectEditVersion(item: EditHistoryItem) {
        val current = _editHistory.value ?: return
        _editHistory.value = current.copy(
            selected = item,
            versionLoading = true,
            versionContent = null,
            versionError = null,
        )
        viewModelScope.launch {
            try {
                val page = api.editVersion(current.tid, current.pid, item.backupId)
                _editHistory.value = _editHistory.value?.copy(
                    versionLoading = false,
                    versionContent = page.posts.firstOrNull()?.content.orEmpty(),
                )
            } catch (e: Exception) {
                _editHistory.value = _editHistory.value?.copy(
                    versionLoading = false,
                    versionError = e.userMessage("历史版本读取失败"),
                )
            }
        }
    }

    fun dismissEditHistory() {
        _editHistory.value = null
    }

    // ---------------------------------------------------------------- 5.13 举报

    private val _report = MutableStateFlow<ReportState?>(null)

    /** 非空即弹「举报」对话框。 */
    val report: StateFlow<ReportState?> = _report.asStateFlow()

    /**
     * 打开举报弹窗并拉预定义理由（`log_post&__act=get_report_predef`）。
     *
     * @param fid 主题所在版面，理由表按版面给；@param stid 合集 id（没有传 0）
     */
    fun openReport(
        tid: Long,
        pid: Long,
        fid: Long,
        stid: Long = 0,
        targetTitle: String? = null,
        targetContent: String? = null,
        targetUsername: String? = null,
        targetUserId: Long? = null,
    ) {
        if (tid <= 0) return
        _report.value = ReportState(
            tid = tid,
            pid = pid,
            loading = true,
            targetTitle = targetTitle,
            targetContent = targetContent,
            targetUsername = targetUsername,
            targetUserId = targetUserId,
        )
        viewModelScope.launch {
            val reasons = runCatching { api.reportReasons(fid = fid, stid = stid) }.getOrDefault(emptyList())
            _report.value = _report.value?.copy(
                tid = tid,
                pid = pid,
                reasons = reasons,
                loading = false,
            )
        }
    }

    /** 提交举报：`pid = 0` 表示举报主楼。 */
    fun submitReport(info: String) {
        val current = _report.value ?: return
        if (current.submitting || current.receipt != null) return
        _report.value = current.copy(submitting = true, error = null)
        viewModelScope.launch {
            try {
                val receipt = api.report(tid = current.tid, pid = current.pid, info = info)
                _report.value = _report.value?.copy(
                    submitting = false,
                    receipt = receipt.ifBlank { "举报已提交" },
                )
                // A10 / B1.7 举报成功 → 本地留存一条（服务端无举报历史查询接口，仅本机记录）
                val st = _uiState.value
                val post = st.posts.firstOrNull { it.pid == current.pid }
                val record = reportHistoryRecordOf(
                    tid = current.tid,
                    pid = current.pid,
                    title = current.targetTitle ?: st.title,
                    content = current.targetContent ?: post?.content,
                    username = current.targetUsername ?: post?.let { st.users[it.authorid]?.username },
                    userId = current.targetUserId ?: post?.authorid,
                    reason = info,
                    now = System.currentTimeMillis(),
                )
                runCatching { reportHistory?.record(record) }
            } catch (e: Exception) {
                _report.value = _report.value?.copy(
                    submitting = false,
                    error = e.userMessage("举报失败"),
                )
            }
        }
    }

    fun dismissReport() {
        _report.value = null
    }

    // ---------------------------------------------------------------- 7.17 赞 / 踩

    /** 同一楼同时只允许一个赞踩请求在途：服务端是 toggle，连点会互相抵消。 */
    private val rateGate = Any()
    private val ratingInFlight = mutableSetOf<String>()

    /**
     * 赞 / 踩当前页的某一楼（`value = 1` 赞、`-1` 踩）。
     *
     * 成功后按接口返回的 `delta`（`data[1]`：+1 生效 / -1 取消）更新 `_uiState.posts`
     * 中对应楼层的 `score` / `score2`，并返回服务端提示文案供 UI 展示。
     * 同一楼请求在途时返回 null（调用方忽略即可）。
     */
    suspend fun rateReply(tid: Long, pid: Long, value: Int): TopicReadApi.RateResult? {
        if (tid <= 0L || (value != 1 && value != -1)) return null
        val key = "$tid:$pid"
        synchronized(rateGate) {
            if (!ratingInFlight.add(key)) return null
        }
        return try {
            val result = api.rateReply(tid = tid, pid = pid, value = value)
            val current = _uiState.value
            if (current.tid == tid) {
                val updated = current.copy(
                    pages = current.pages.mapValues { (_, pageState) ->
                        if (pageState.posts.any { postContainsPid(it, pid) }) {
                            pageState.copy(
                                posts = applyRateDelta(pageState.posts, pid = pid, value = value, delta = result.delta),
                            )
                        } else {
                            pageState
                        }
                    },
                )
                _uiState.value = updated
            }
            result
        } finally {
            synchronized(rateGate) { ratingInFlight.remove(key) }
        }
    }

    /** 当前视图的账号维度：未登录一律 0，与登录态严格隔离。 */
    private val cacheUid: Long get() = uidProvider() ?: 0L

    /** 贴条占位楼已尝试回填的 pid：避免同一页反复请求同一个 pid。 */
    private val commentBackfillAttempted = mutableSetOf<Long>()

    /**
     * 缓存里的视图维度：未登录一律 `read_only`（D22），登录后按筛选视角区分
     * normal / author（带目标 uid，见 `TopicReadCacheRepository.viewKey`）/ me。
     */
    private fun cacheViewMode(state: TopicReadUiState): TopicReadViewMode = when {
        uidProvider() == null -> TopicReadViewMode.READ_ONLY
        state.filter == TopicReadFilter.ME -> TopicReadViewMode.ME
        state.filter == TopicReadFilter.ANON -> TopicReadViewMode.ANON
        state.filter != TopicReadFilter.ALL -> TopicReadViewMode.AUTHOR
        else -> viewMode
    }

/**
     * 打开主题。
     *
     * [startPage] / [startFloor] 来自「主题历史」恢复（B1.5 / A11）：从历史条目进来时上次读到第几页、
     * 第几楼；普通入口传默认值即从第 1 页开始。
     *
     * [entryId] 是宿主给**每次从列表 / 链接新点进来**分配的递增序号（从二级页返回时沿路由原样带回）：
     * 同序号 = 同一次进入的返回重挂，跳过保持当前页（bug②）；不同序号 = 重新点进来，
     * 必须按本次入口参数（点按主题时设置 / 历史恢复 / 指定页）重新定位，否则会沿用上次留在 VM 里的页。
     */
    fun open(
        tid: Long,
        startPage: Int = 1,
        startFloor: Int = 0,
        entryId: Long = 0L,
        filter: TopicReadFilter = TopicReadFilter.ALL,
        filterAuthorId: Long = 0L,
        filterAnonPid: Long = 0L,
        /**
         * 列表带入的主题标题占位（同 [open] 的入口参数 `title`）。
         *
         * 只用于首帧顶栏与浏览历史的标题兜底：公告/置顶这类 `read.php` 回包不带 `__T` 的主题
         * 拿不到 `state.title`，历史记录若只认回包标题会留空，历史页行就没有标题可显示。
         */
        titleHint: String? = null,
    ) {
        val targetPage = startPage.coerceAtLeast(1)
        val s = _uiState.value
        // 同一次进入（同一 entryId）从二级页返回：已加载过本主题且有内容，保持当前页/楼层与已加载列表，
        // 不重拉、不重新定位；重新点进来（entryId 变了）则按本次参数重置。
        if (shouldSkipReadOpen(entered, s.tid, tid, s.posts.isNotEmpty(), lastEntryId, entryId)) return
        entered = true
        lastEntryId = entryId
        resetPageRequests()
        // open 会重置 uiState（含 ipLocations）；已请求集合也要一起清，
        // 否则命中缓存快速回填时同一作者被去重掉，IP 属地永远不再查。
        ipRequested.clear()
        ipNullRetries.clear()
        val initial = TopicReadPageState(
            page = targetPage,
            loading = true,
            pendingFloor = startFloor.takeIf { it > 0 },
        )
        _uiState.value = TopicReadUiState(
            tid = tid,
            title = titleHint.orEmpty(),
            page = targetPage,
            totalPages = targetPage,
            pages = mapOf(targetPage to initial),
            filter = filter,
            filterAuthorId = filterAuthorId,
            filterAnonPid = filterAnonPid,
        )
        loadPage(
            tid = tid,
            pageParam = targetPage.toString(),
            pageHint = targetPage,
            force = false,
            selectOnArrival = true,
        )
    }

    /**
     * 5.7 按 pid 打开主题（外部链接 `read.php?tid=&pid=`）。
     *
     * 同主题且已有内容时只做页内定位；否则发一次 `pid + to=1` 让服务端指页
     * （见 [loadPage] 的 `pidAnchor`），拿到 302 的 page 后再按正常口径读那一页。
     * [entryId] 口径同 [open]：只有同一次进入的返回重挂才走页内定位，重新点进来要重新定位。
     */
    fun openAtPid(tid: Long, pid: Long, entryId: Long = 0L, titleHint: String? = null) {
        if (pid <= 0L) {
            open(tid, entryId = entryId, titleHint = titleHint)
            return
        }
        val s = _uiState.value
        if (entered && s.tid == tid && s.posts.isNotEmpty() && lastEntryId == entryId) {
            locatePid(pid)
            return
        }
        entered = true
        lastEntryId = entryId
        resetPageRequests()
        ipRequested.clear()
        ipNullRetries.clear()
        val highlight = locatedHighlightPid(pid)
        val initial = TopicReadPageState(
            page = 1,
            loading = true,
            pendingPid = pid,
            highlightPid = highlight,
        )
        _uiState.value = TopicReadUiState(
            tid = tid,
            title = titleHint.orEmpty(),
            page = 1,
            totalPages = 1,
            pages = mapOf(1 to initial),
        )
        loadPage(
            tid = tid,
            pageParam = "1",
            pageHint = 1,
            force = true,
            pidAnchor = pid,
            selectOnArrival = true,
            anchorPendingPid = pid,
            anchorHighlightPid = highlight,
        )
    }

    /**
     * 5.7 在当前主题里定位 pid。
     *
     * 已缓存的页里能找到就切到那一页并置 target 滚动标记；找不到（链接指向别的页）才发
     * `pid + to=1` 定位请求，由服务端 302 指页。
     */
    fun locatePid(pid: Long) {
        val s = _uiState.value
        if (s.tid <= 0L || pid <= 0L || s.loading) return
        val found = s.pages.entries.firstOrNull { (_, pageState) ->
            pageState.posts.any { it.pid == pid }
        }
        if (found != null) {
            var next = s
            if (found.key != s.page) {
                s.pages[s.page]?.let { old ->
                    next = next.withPageState(old.copy(highlightPid = null))
                }
            }
            val target = found.value.copy(
                page = found.key,
                pendingPid = pid,
                highlightPid = locatedHighlightPid(pid),
            )
            next = next.withPageState(
                target,
                select = true,
                totalPages = maxOf(next.totalPages, found.key),
            )
            _uiState.value = next
            recordHistory(next)
            preloadAround(found.key)
            return
        }
        val highlight = locatedHighlightPid(pid)
        val current = s.currentPage.copy(
            page = s.page,
            loading = true,
            pendingPid = pid,
            highlightPid = highlight,
            error = null,
            needLogin = false,
        )
        _uiState.value = s.withPageState(current)
        loadPage(
            tid = s.tid,
            pageParam = s.page.toString(),
            pageHint = s.page,
            force = true,
            pidAnchor = pid,
            selectOnArrival = true,
            anchorPendingPid = pid,
            anchorHighlightPid = highlight,
        )
    }

    /** UI 滚到目标楼层后清位（与 [consumePendingFloor] 同口径）。 */
    fun consumePendingPid() {
        val s = _uiState.value
        if (s.pendingPid != null) {
            _uiState.value = s.withPageState(s.currentPage.copy(pendingPid = null))
        }
    }

    /**
     * B1.5 记录浏览历史（只在「全部楼层」视角、且已拿到标题时写）。
     *
     * 楼层取当前页 [TopicReadPageState.pendingFloor]（跳转进来的目标楼），没有就记 0 = 只记到页；
     * 同 tid 覆盖更新，条数上限由仓库裁剪。
     *
     * v14 起一并记主题作者 / 最后回复者 / 发帖时间（历史页复用主题列表行需要）：取 `__T`，
     * 缺 `__T` 时用「只看楼主」的 `topicAuthorId` 与本页用户表兜底作者名，其余留空由仓库沿用旧值。
     */
    private fun recordHistory(state: TopicReadUiState) {
        if (state.tid <= 0L || state.page <= 0) return
        if (state.filter != TopicReadFilter.ALL) return
        if (history == null && replyHistory == null) return
        val header = state.header
        viewModelScope.launch {
            runCatching {
                history?.record(
                    tid = state.tid,
                    fid = state.fid,
                    title = state.title,
                    forumName = state.forumName,
                    page = state.page,
                    floor = state.pendingFloor ?: 0,
                    replyCount = header?.replies ?: state.totalRows,
                    authorUid = header?.authorid ?: state.topicAuthorId,
                    authorName = header?.author
                        ?: state.users[state.topicAuthorId]?.username.orEmpty(),
                    lastPoster = header?.lastposter.orEmpty(),
                    postDate = header?.postdate ?: 0,
                )
            }
            // A09 / B1.6 回复历史：仅当主题在观察列表，或本页楼层作者在观察用户列表时按过滤口径存入本地表
            runCatching {
                replyHistory?.recordBrowsed(
                    topicId = state.tid,
                    topicTitle = state.title,
                    posts = state.posts,
                    users = state.users,
                    now = System.currentTimeMillis(),
                )
            }
        }
    }

    /** 5.4 只看楼主：取 `__T.authorid`，翻到第 2 页也不会丢目标。 */
    fun showTopicAuthor() {
        val author = _uiState.value.topicAuthorId
        if (author > 0L) setFilter(TopicReadFilter.TOPIC_AUTHOR, author)
    }

    /** 只看 TA：点某个楼层用户名时进来。 */
    fun showAuthor(uid: Long) {
        if (uid > 0L) setFilter(TopicReadFilter.AUTHOR, uid)
    }

    /** 5.5 只看我：未登录不能筛（服务端会按游客处理），返回 false 让 UI 提示去登录。 */
    fun showMine(): Boolean {
        val uid = uidProvider() ?: return false
        setFilter(TopicReadFilter.ME, uid)
        return true
    }

    /**
     * 5.6 只看匿名楼层（`read.php?pid=&opt=512`）。
     *
     * 走入口那层楼的 `pid` 当锚点；服务端回的是**主题内全部匿名楼**，所以之后翻页/刷新
     * 都带着同一个 `pid`。未登录不在这里拦——该视图对游客同样开放，真的被服务端拒绝时
     * 由 [TopicReadPageState.needLogin] / [TopicReadPageState.error] 透出可读文案。
     */
    fun showAnonymous(pid: Long) {
        if (pid > 0L) setFilter(TopicReadFilter.ANON, 0L, pid)
    }

    /** 退出筛选回全部楼层。 */
    fun showAll() = setFilter(TopicReadFilter.ALL, 0L)

    private fun setFilter(filter: TopicReadFilter, authorId: Long = 0L, anonPid: Long = 0L) {
        val s = _uiState.value
        if (s.tid == 0L || s.loading) return
        if (s.filter == filter && s.filterAuthorId == authorId && s.filterAnonPid == anonPid) return
        resetPageRequests()
        // 视角一换，楼层集合、总数、页数全变：清空页面缓存并回到第 1 页，
        // 否则会拿旧列表配新 totalRows，页脚页码当场错乱
        val placeholder = TopicReadPageState(page = 1, loading = true)
        _uiState.value = s.copy(
            filter = filter,
            filterAuthorId = authorId,
            filterAnonPid = anonPid,
            page = 1,
            totalPages = 1,
            pages = mapOf(1 to placeholder),
        )
        loadPage(
            tid = s.tid,
            pageParam = "1",
            pageHint = 1,
            force = false,
            selectOnArrival = true,
        )
    }

    /** 滑动落页回调：当前页立即跟手切换，目标页没有缓存时再发请求。 */
    fun onPageSettled(page: Int) {
        val s = _uiState.value
        if (s.tid <= 0L || page < 1 || page == s.page) return
        switchToPage(page)
    }

    /** 预组合的相邻页调用：只保证开始加载，不改变当前页。 */
    fun ensurePage(page: Int) {
        val s = _uiState.value
        if (s.tid <= 0L || page < 1 || page > maxOf(s.totalPages, s.page)) return
        val existing = s.pages[page]
        if (existing != null && (existing.loaded || existing.loading || existing.error != null || existing.needLogin)) {
            return
        }
        val placeholder = (existing ?: TopicReadPageState(page = page)).copy(
            page = page,
            loading = true,
            error = null,
            needLogin = false,
        )
        _uiState.value = s.withPageState(placeholder, select = false)
        loadPage(
            tid = s.tid,
            pageParam = page.toString(),
            pageHint = page,
            force = false,
            selectOnArrival = false,
        )
    }

    /** 相邻页预加载：当前页稳定后补上一页/下一页，不阻塞当前页。 */
    fun preloadAround(page: Int) {
        val s = _uiState.value
        if (s.tid <= 0L) return
        if (page > 1) ensurePage(page - 1)
        if (page < s.totalPages) ensurePage(page + 1)
    }

    /** 某页失败后的显式重试。 */
    fun retryPage(page: Int) {
        val s = _uiState.value
        if (s.tid <= 0L || page < 1) return
        val base = s.pages[page] ?: s.pageOf(page)
        val retrying = base.copy(
            page = page,
            loading = true,
            refreshing = false,
            error = null,
            needLogin = false,
        )
        _uiState.value = s.withPageState(retrying, totalPages = maxOf(s.totalPages, page))
        loadPage(
            tid = s.tid,
            pageParam = page.toString(),
            pageHint = page,
            force = true,
            selectOnArrival = s.page == page,
        )
    }

    private fun switchToPage(
        page: Int,
        force: Boolean = false,
        pageParam: String = page.toString(),
        pendingFloor: Int? = null,
        pendingPid: Long? = null,
        highlightPid: Long? = null,
        clearOldHighlight: Boolean = true,
    ) {
        val s = _uiState.value
        if (s.tid <= 0L || page < 1) return
        val moving = page != s.page
        var next = s
        if (moving && clearOldHighlight) {
            s.pages[s.page]?.let { old ->
                next = next.withPageState(old.copy(highlightPid = null))
            }
        }
        val existing = next.pages[page]
        var selected = existing ?: TopicReadPageState(page = page, loading = true)
        if (moving && clearOldHighlight && highlightPid == null) {
            selected = selected.copy(highlightPid = null)
        }
        if (pendingFloor != null) selected = selected.copy(pendingFloor = pendingFloor)
        if (pendingPid != null) selected = selected.copy(pendingPid = pendingPid)
        if (highlightPid != null) selected = selected.copy(highlightPid = highlightPid)
        next = next.withPageState(
            selected,
            select = true,
            totalPages = maxOf(next.totalPages, page),
        )
        if (!force && existing != null &&
            (existing.loaded || existing.loading || existing.error != null || existing.needLogin)
        ) {
            _uiState.value = next
            if (existing.loaded) {
                recordHistory(next)
                preloadAround(page)
            }
            return
        }
        val loadingState = next.pageOf(page).copy(
            page = page,
            loading = true,
            refreshing = false,
            error = null,
            needLogin = false,
        )
        next = next.withPageState(loadingState, select = true)
        _uiState.value = next
        loadPage(
            tid = s.tid,
            pageParam = pageParam,
            pageHint = page,
            force = force,
            selectOnArrival = true,
        )
    }

    fun goto(page: Int) {
        val s = _uiState.value
        if (s.loading || page < 1) return
        switchToPage(page)
    }

    /**
     * 5.3 末页：走服务端 `page=e` 语义（旧 App 尾页按钮发的就是 `e`，见 `TopicReadApi.md` §1）。
     *
     * 为什么不直接 [goto]`(totalPages)`：本地总页数是 `__ROWS / rowsPage` 算出来的，
     * 只看某作者 / 只看匿名这类筛选视角、以及服务端少返回行时都会和服务端最后一页对不上，
     * 按猜的页码翻过去会落到倒数第二页或空页。`page=e` 让服务端给最后一页，回包里的
     * `page` 才是真页码（[TopicPage.page]），后续翻页用这个真页码算，不会越界。
     */
    fun gotoLast() {
        val s = _uiState.value
        if (!shouldGotoLast(s.loading, s.tid, s.isFiltered, s.page, s.totalPages)) return
        switchToPage(
            page = s.totalPages.coerceAtLeast(1),
            force = true,
            pageParam = "e",
        )
    }

    fun next() = goto(_uiState.value.page + 1)

    fun prev() = goto(_uiState.value.page - 1)

    /** 手动刷新（D20）：忽略缓存强制重取当前页。下拉刷新与右下刷新按钮共用这一入口。 */
    fun refresh() {
        val s = _uiState.value
        if (s.loading) return
        // 手动刷新后不再维持定位高亮（回包含目标楼也不自动恢复，定位入口只在跳转时置位）
        val refreshed = s.beginManualRefresh()
        _uiState.value = refreshed
        loadPage(
            tid = s.tid,
            pageParam = s.page.toString(),
            pageHint = s.page,
            force = true,
            selectOnArrival = true,
        )
    }

    /**
     * 楼层跳转（旧 App 菜单「楼层跳转」）：`lou` 从 0 起，页号 = `lou / 每页行数 + 1`。
     *
     * 目标页已在内存缓存时不重新请求，只置当前页 [TopicReadPageState.pendingFloor] 让 UI 滚动；
     * 否则切到目标页并加载（磁盘缓存 2 分钟内直接命中）。
     */
    fun jumpToFloor(floor: Int) {
        val s = _uiState.value
        if (s.loading) return
        val rows = s.rowsPage.takeIf { it > 0 } ?: 20
        val target = floor.coerceAtLeast(0)
        val page = target / rows + 1
        if (page == s.page) {
            if (s.currentPage.loaded) {
                // 普通按楼层号跳楼不视为定位：不置目标高亮，原有定位高亮一并退出
                _uiState.value = s.withPageState(
                    s.currentPage.copy(pendingFloor = target, highlightPid = null),
                )
            } else {
                switchToPage(page, pendingFloor = target)
            }
            return
        }
        switchToPage(page, pendingFloor = target)
    }

    /** UI 滚动到位（或确认目标楼层不存在）后清位，避免重组时重复滚动。 */
    fun consumePendingFloor() {
        val s = _uiState.value
        if (s.pendingFloor != null) {
            _uiState.value = s.withPageState(s.currentPage.copy(pendingFloor = null))
        }
    }

    /**
     * 按页加载（内存缓存未命中时走磁盘缓存 / 网络）。
     *
     * @param pageParam 传给 `read.php` 的 page 原样串（正常是页码，5.3 末页是 `e`）
     * @param pageHint 本地页码提示：用于读缓存与请求失败时的兜底页号；
     *   请求成功且回包带 `__T.page` 时以回包为准（见 [applyLoadedPage]）
     * @param pidAnchor 5.7 楼层定位：非空时带 `pid=<pid>&to=1`，服务端 302 到
     *   `read.php?tid=…&page=N#pid…`，由 RedirectInterceptor 抛 Redirect 交给这里重读该页；
     *   **这类请求必须跳过缓存**（缓存里没有「哪一页含 pid」的信息）
     */
    private fun loadPage(
        tid: Long,
        pageParam: String,
        pageHint: Int,
        force: Boolean,
        pidAnchor: Long? = null,
        selectOnArrival: Boolean = true,
        anchorPendingPid: Long? = null,
        anchorHighlightPid: Long? = null,
    ) {
        val requestKey = if (pidAnchor != null) "anchor:$pidAnchor" else "page:$pageParam"
        val snapshot = _uiState.value
        if (snapshot.tid != tid) return
        val generation = pageGeneration
        if (!force && pageJobs.containsKey(requestKey)) return
        if (!force && pidAnchor == null && pageParam.toIntOrNull()?.let { snapshot.pages[it]?.loaded == true } == true) {
            return
        }
        if (force) pageJobs[requestKey]?.cancel()

        val uid = cacheUid
        val mode = cacheViewMode(snapshot)
        // AUTHOR 视图按目标 uid 分键；ME 的目标就是自己，已经在 uid 维度里了，不必重编
        val cacheAuthorId = if (snapshot.filter == TopicReadFilter.AUTHOR) snapshot.filterAuthorId else 0L
        val apiAuthorId = when (snapshot.filter) {
            TopicReadFilter.ALL -> null
            TopicReadFilter.TOPIC_AUTHOR, TopicReadFilter.AUTHOR ->
                snapshot.filterAuthorId.takeIf { it > 0 }
            TopicReadFilter.ME -> snapshot.filterAuthorId.takeIf { it > 0 && uid > 0 }
            // 5.6 只看匿名走 `pid + opt=512`，绝不能同时带 authorid（两个筛选通道互斥）
            TopicReadFilter.ANON -> null
        }
        // 5.6：入口锚点 pid 翻页保持不变（服务端回的是整个主题的匿名楼）
        val anonymPid = if (snapshot.filter == TopicReadFilter.ANON) snapshot.filterAnonPid else 0L
        // 5.6：匿名视图的缓存再按入口 pid 分一档（pid 非法时服务端会回别的视图，
        // 不能让它写进正常匿名视图的缓存行）
        val cacheAnonKey = anonKey.ifEmpty { if (anonymPid > 0L) "anon#$anonymPid" else "" }

        var jobRef: Job? = null
        jobRef = viewModelScope.launch {
            try {
                if (!force && pidAnchor == null) {
                    val hit = runCatching {
                        cache.load(tid, pageHint, mode, cacheAnonKey, uid, cacheAuthorId)
                    }.getOrNull()
                    if (hit != null) {
                        val flags = cache.flags(tid, pageHint, mode, cacheAnonKey, uid, cacheAuthorId)
                        applyLoadedPage(
                            tid = tid,
                            generation = generation,
                            requestedPage = pageHint,
                            result = hit,
                            flags = flags,
                            fromCache = true,
                            selectOnArrival = selectOnArrival,
                            anchorPendingPid = anchorPendingPid,
                            anchorHighlightPid = anchorHighlightPid,
                        )
                        return@launch
                    }
                }
                try {
                    val result = api.readTopic(
                        tid = tid,
                        page = pageParam,
                        authorId = apiAuthorId,
                        anonymPid = anonymPid,
                        // 5.7 楼层定位锚点（ANON 视图的锚点是另一套 `opt=512`，两者互斥）
                        pidAnchor = pidAnchor.takeIf { anonymPid <= 0L && apiAuthorId == null },
                    )
                    // 能回复 = 登录态 + 未锁帖；锁帖/只读版面下回复入口必须藏起来
                    val canReply = uid != 0L && (result.header?.locked ?: 0) == 0
                    val flags = TopicReadFlags.of(result, canReply = canReply)
                    applyLoadedPage(
                        tid = tid,
                        generation = generation,
                        requestedPage = pageHint,
                        result = result,
                        flags = flags,
                        fromCache = false,
                        selectOnArrival = selectOnArrival,
                        anchorPendingPid = anchorPendingPid,
                        anchorHighlightPid = anchorHighlightPid,
                    )
                    runCatching {
                        cache.save(
                            tid = tid,
                            page = result,
                            viewMode = mode,
                            anonKey = cacheAnonKey,
                            uid = uid,
                            authorId = cacheAuthorId,
                            flags = flags,
                        )
                    }
                } catch (e: NgaNetworkException.Redirect) {
                    // 5.7 `pid + to=1` 的定位结果：服务端给了 page 就按它重读一次（这一次不带 pid，
                    // 避免又吃一次 302）；没给 page 就退回第 1 页，pid 留着让 UI 提示「没找到」
                    reloadAtAnchorPage(tid, e.page, anchorPendingPid, anchorHighlightPid)
                } catch (e: NgaApiException.NotLoggedIn) {
                    markPageError(
                        tid = tid,
                        generation = generation,
                        page = pageHint,
                        message = e.detail ?: "该主题需要登录后查看",
                        needLogin = true,
                    )
                } catch (e: NgaApiException) {
                    // 5.7 真机实测（2026-12-16，`read.php?tid=&pid=&to=1`）：302 在 OkHttp 拦截器里抛的是
                    // `NgaNetworkException.Redirect`（IOException 子类），到 `NgaClient` 被统一包成
                    // `NgaApiException.Network`，于是这里拿到的不是 Redirect 本身。所以必须顺着 cause 链找。
                    val redirect = generateSequence<Throwable>(e) { it.cause }
                        .filterIsInstance<NgaNetworkException.Redirect>()
                        .firstOrNull()
                    if (redirect != null) {
                        reloadAtAnchorPage(tid, redirect.page, anchorPendingPid, anchorHighlightPid)
                    } else {
                        markPageError(
                            tid = tid,
                            generation = generation,
                            page = pageHint,
                            message = e.message ?: "加载失败",
                            needLogin = false,
                        )
                    }
                } catch (e: Exception) {
                    markPageError(
                        tid = tid,
                        generation = generation,
                        page = pageHint,
                        message = e.message ?: "加载失败",
                        needLogin = false,
                    )
                }
            } finally {
                if (pageJobs[requestKey] === jobRef) pageJobs.remove(requestKey)
            }
        }
        pageJobs[requestKey] = jobRef
    }

    /**
     * 5.7 楼层定位的第二步：按服务端 302 给出的页码重新读一次（这一次不带 pid，避免二次跳转）。
     *
     * @param page 302 的 `page`；拿不到就留在原页，pendingPid 保留，由 UI 提示「不在本页或已删除」
     */
    private fun reloadAtAnchorPage(tid: Long, page: Int?, pendingPid: Long?, highlightPid: Long?) {
        val current = _uiState.value
        if (current.tid != tid) return
        val target = page?.takeIf { it > 0 } ?: current.page.coerceAtLeast(1)
        var next = current
        if (current.page != target) {
            current.pages[current.page]?.let { old ->
                next = next.withPageState(old.copy(highlightPid = null))
            }
        }
        val existing = next.pages[target]
        val carried = (existing ?: TopicReadPageState(page = target)).let { base ->
            base.copy(
                page = target,
                loading = true,
                refreshing = false,
                error = null,
                needLogin = false,
                pendingPid = pendingPid ?: base.pendingPid,
                highlightPid = highlightPid ?: base.highlightPid,
            )
        }
        next = next.withPageState(
            carried,
            select = true,
            totalPages = maxOf(next.totalPages, target),
        )
        _uiState.value = next
        loadPage(
            tid = tid,
            pageParam = target.toString(),
            pageHint = target,
            force = true,
            selectOnArrival = true,
            anchorPendingPid = pendingPid,
            anchorHighlightPid = highlightPid,
        )
    }

    /** 把一次成功回包写到对应页：保留页内定位标记，并按主题更新元数据与共享字段。 */
    private fun applyLoadedPage(
        tid: Long,
        generation: Long,
        requestedPage: Int,
        result: TopicPage,
        flags: Int,
        fromCache: Boolean,
        selectOnArrival: Boolean,
        anchorPendingPid: Long?,
        anchorHighlightPid: Long?,
    ) {
        val current = _uiState.value
        if (generation != pageGeneration || current.tid != tid) return
        // 主题详情解析（JSON / HTML 降级同路径）产出的 __REPUTATIONS 全量种类名写入本地缓存
        if (result.userMeta.reputationNames.isNotEmpty()) {
            runCatching { ReputationKindStore.merge(result.userMeta.reputationNames) }
        }
        val actualPage = if (result.page > 0) result.page else requestedPage
        val existing = current.pages[actualPage]
        val pendingPid = existing?.pendingPid ?: anchorPendingPid
        val targetHighlight = existing?.highlightPid ?: anchorHighlightPid
        val pageState = TopicReadPageState(
            page = actualPage,
            posts = result.posts,
            users = result.users,
            totalRows = result.totalRows,
            rowsPage = result.rowsPage,
            loading = false,
            refreshing = false,
            error = null,
            needLogin = false,
            flags = flags,
            fromCache = fromCache,
            loaded = true,
            pendingFloor = existing?.pendingFloor,
            pendingPid = pendingPid,
            highlightPid = retainedHighlightPid(targetHighlight, result.posts),
        )
        val cleanedPages = if (actualPage != requestedPage) {
            val requested = current.pages[requestedPage]
            if (requested == null || !requested.loaded) current.pages - requestedPage else current.pages
        } else {
            current.pages
        }
        // 用户已经滑走时（当前页不再是被请求页）只把回包缓存进页表，不把 Pager 抢回旧目标页。
        val shouldSelect = selectOnArrival && (current.page == requestedPage || current.page == actualPage)
        // 当前页或本次要切换到的页以回包为准更新总页数；后台预取只增不减，避免旧缓存把页数改小。
        val totalPages = if (shouldSelect || actualPage == current.page) {
            maxOf(pageState.totalPages, actualPage, current.page, 1)
        } else {
            maxOf(current.totalPages, pageState.totalPages, actualPage, current.page, 1)
        }
        val base = current.copy(
            fid = result.header?.fid?.takeIf { it != 0L } ?: current.fid,
            title = result.header?.subject ?: current.title,
            forumName = result.forumName ?: current.forumName,
            attachBase = result.attachBase ?: current.attachBase,
            userMeta = current.userMeta.merge(result.userMeta),
            topicAuthorId = result.header?.authorid?.takeIf { it > 0 } ?: current.topicAuthorId,
            vote = result.vote ?: current.vote,
            header = result.header ?: current.header,
            pages = cleanedPages,
            totalPages = totalPages,
        )
        val next = base.withPageState(
            pageState,
            select = shouldSelect,
            totalPages = totalPages,
        )
        _uiState.value = next
        if (next.page == actualPage) {
            recordHistory(next)
            backfillEmptyContent(actualPage)
            preloadAround(actualPage)
        }
    }

    /** 单页失败：保留已有内容（刷新失败时不把整页清空），只把该页置错误态。 */
    private fun markPageError(
        tid: Long,
        generation: Long,
        page: Int,
        message: String,
        needLogin: Boolean,
    ) {
        val current = _uiState.value
        if (generation != pageGeneration || current.tid != tid) return
        val existing = current.pages[page]
        if (existing == null && current.page != page) return
        val base = existing ?: TopicReadPageState(page = page, loading = true)
        val failed = base.copy(
            page = page,
            loading = false,
            refreshing = false,
            error = message,
            needLogin = needLogin,
            flags = if (needLogin) base.flags or TopicReadFlags.NEED_LOGIN else base.flags,
        )
        _uiState.value = current.withPageState(failed)
    }

    /**
     * 贴条占位楼层回填：服务端对楼中楼评论会额外下发一条 `content` 为空的占位楼层
     * （`subject` 形如「对主题发表了一条评论」/「对回复(<pid>)发表了一条评论」），
     * 评论正文不在这层里。这里用**非 `to=1`** 的单帖查询 `readReplyByPid(pid)` 取回该贴条，
     * 拿到正文后按 pid 回填对应页面状态。
     */
    private fun backfillEmptyContent(page: Int) {
        val tid = _uiState.value.tid
        val pageState = _uiState.value.pages[page] ?: return
        val targets = pageState.posts
            .filter { it.content.isBlank() && it.pid > 0L && it.pid !in commentBackfillAttempted }
            .map { it.pid }
            .distinct()
        if (targets.isEmpty()) return
        commentBackfillAttempted += targets
        viewModelScope.launch {
            for (pid in targets) {
                val result = runCatching { api.readReplyByPid(pid) }.getOrNull() ?: continue
                val resolved = pickPeekedPost(result.posts, pid) ?: continue
                if (resolved.content.isBlank()) continue
                val current = _uiState.value
                if (current.tid != tid) continue
                val targetPage = current.pages[page] ?: continue
                if (targetPage.posts.none { it.pid == pid && it.content.isBlank() }) continue
                _uiState.value = current.withPageState(
                    targetPage.copy(posts = fillPostContent(targetPage.posts, pid, resolved.content)),
                )
            }
        }
    }
}

/**
 * 从 `read.php?pid=` 的返回里挑出目标楼层。
 *
 * JSON 形态只有 1 行，HTML 降级形态是**包含该楼的整页**（`TopicReadApi.md` §1），
 * 所以必须按 `pid` 挑；挑不到不能拿第一行凑数——那会展示一层完全无关的楼。
 */
internal fun pickPeekedPost(posts: List<TopicPost>, pid: Long): TopicPost? =
    posts.firstOrNull { it.pid == pid }

/** 贴条占位楼层回填：只改正文仍为空的目标 pid，内容已有则不覆盖。 */
internal fun fillPostContent(posts: List<TopicPost>, pid: Long, content: String): List<TopicPost> =
    posts.map { post ->
        if (post.pid == pid && post.content.isBlank()) post.copy(content = content) else post
    }

/**
 * 正文页重复进入是否跳过本次 open：已进入过 + 同一 tid + 列表非空 + **同一次进入**（[lastEntryId] == [entryId]）。
 *
 * - 同一次进入（同一 entryId）：从二级页返回时保持当前页/楼层与列表，不按路由保留的初始参数重新定位；
 * - 不同 entryId：宿主重新从列表 / 链接点进来，必须按新的入口参数重置（否则「点按主题时」设置、
 *   主题历史恢复、长按指定页都会被上次停在 VM 里的页盖掉）。
 *
 * 抽成纯函数便于单测——VM 依赖 API / 缓存仓，不便在纯 JVM 环境构造。
 */
internal fun shouldSkipReadOpen(
    entered: Boolean,
    currentTid: Long,
    tid: Long,
    postsNonEmpty: Boolean,
    lastEntryId: Long = 0L,
    entryId: Long = 0L,
): Boolean = entered && currentTid == tid && postsNonEmpty && lastEntryId == entryId

/**
 * 需求 5：定位请求的目标 pid 是否可用于高亮；`pid <= 0`（主楼 / 非法）不置位。
 */
internal fun locatedHighlightPid(requestedPid: Long?): Long? =
    requestedPid?.takeIf { it > 0L }

/**
 * 需求 5：回包后已有的高亮 pid 是否保留——当前页楼层里还能找到该 pid 才保留，
 * 翻到不含目标楼的页 / 筛选重组后自然清掉；当前没有高亮则保持 null。
 */
internal fun retainedHighlightPid(current: Long?, posts: List<TopicPost>): Long? =
    current?.takeIf { pid -> posts.any { it.pid == pid } }

/**
 * 5.3 末页是否还要请求一次（抽成纯函数便于单测，VM 依赖 API / 缓存仓不便构造）。
 *
 * - 加载中 / 还没进主题 → 不发；
 * - **筛选视角永远发**：只看楼主 / 只看某作者 / 只看匿名的分页是「过滤后偏移」，
 *   本地 `totalPages` 是按过滤前的 `__ROWS` 算的，和服务端最后一页对不上，
 *   发一次 `page=e` 才能拿到真末页；
 * - 正常视角下已经在末页就不发，避免点一下多一次请求。
 */
internal fun shouldGotoLast(
    loading: Boolean,
    tid: Long,
    isFiltered: Boolean,
    page: Int,
    totalPages: Int,
): Boolean {
    if (loading || tid == 0L) return false
    if (isFiltered) return true
    return page < totalPages
}
