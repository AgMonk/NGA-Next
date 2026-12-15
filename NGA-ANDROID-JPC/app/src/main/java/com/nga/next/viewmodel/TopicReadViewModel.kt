package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.next.data.IpLocationLookup
import com.nga.next.data.TopicReadCacheRepository
import com.nga.next.data.TopicReadFlags
import com.nga.next.data.TopicReadViewMode
import com.nga.webapi.api.TopicReadApi
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.model.EditHistoryItem
import com.nga.webapi.model.MedalInfo
import com.nga.webapi.model.NgaUser
import com.nga.webapi.model.TopicPage
import com.nga.webapi.model.TopicPost
import com.nga.webapi.model.TopicUserMeta
import com.nga.webapi.model.VoteData
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 正文筛选视角（5.4 只看作者 / 5.5 只看我 / 只看楼主）。
 *
 * 三者走的是同一个接口参数 `authorid`（`read.php?authorid=`），区别只在取谁的 uid：
 * 楼主取 `__T.authorid`，只看 TA 取点中的那层楼作者，只看我取当前登录 uid。
 */
enum class TopicReadFilter(val label: String) {
    ALL("全部楼层"),
    TOPIC_AUTHOR("只看楼主"),
    AUTHOR("只看 TA"),
    ME("只看我"),
}

/**
 * 主题正文页状态。
 *
 * 楼层**只保留服务端实际返回的行**：审核中/隐藏的楼层整行不返回但 `lou` 槽位保留；
 * UI 用 [com.nga.webapi.model.floorSlots] 按槽位补占位（5.20），楼层号不跳号。
 *
 * [flags] 命中缓存时带回（D22）：位 1=locked 2=canReply 4=needLogin 8=hiddenFloor，
 * 用来决定回复框/编辑入口是否出现，避免「缓存里能回复、点进去 403」。
 */
data class TopicReadUiState(
    val tid: Long = 0,
    /** 主题所在版面（`__T.fid`），7.17 的「本版主题」用它跳版面列表。 */
    val fid: Long = 0,
    val title: String = "",
    val forumName: String? = null,
    val posts: List<TopicPost> = emptyList(),
    val users: Map<Long, NgaUser> = emptyMap(),
    val page: Int = 1,
    val totalRows: Int = 0,
    val rowsPage: Int = 20,
    val loading: Boolean = false,
    val error: String? = null,
    val needLogin: Boolean = false,
    val flags: Int = 0,
    val fromCache: Boolean = false,
    /** 附件基址（`__GLOBAL._ATTACH_BASE_VIEW`），正文里 `[img]./mon_…` 相对路径要靠它拼。 */
    val attachBase: String? = null,
    /**
     * 用户组 / 徽章 / 声望 / 自定义等级（`__U.__GROUPS`、`__U.__MEDALS`、`__U.__REPUTATIONS`、
     * `__F.custom_level`）。游客视角或老缓存命中时可能为空，此时楼层只显示基础信息。
     */
    val userMeta: TopicUserMeta = TopicUserMeta(),
    /**
     * 待滚动到的楼层号（`lou`）。楼层跳转时先置位、翻到目标页后由 UI 滚动到位并清空；
     * 目标楼层被审核（整行不返回）时 UI 找不到就只清位并提示。
     */
    val pendingFloor: Int? = null,
    /** 当前筛选视角；[TopicReadFilter.ALL] 时 `authorid` 不传。 */
    val filter: TopicReadFilter = TopicReadFilter.ALL,
    /** 筛选目标 uid（[TopicReadFilter.AUTHOR] 时是点中的作者，[ME] 时是当前登录 uid）。 */
    val filterAuthorId: Long = 0L,
    /** 主题作者 uid（`__T.authorid`），「只看楼主」用它，翻到第 2 页也不会丢。 */
    val topicAuthorId: Long = 0L,
    /**
     * 主题投票 / 投注 / 评分（5.10）。
     *
     * 投票是**主题级**数据（`__T.post_misc_var.vote`，page 级都会下发），所以翻页时
     * 缺值就沿用上一页的；没有投票的主题为 null。
     */
    val vote: VoteData? = null,
    /**
     * 7.7 作者 IP 属地（uid → 省级名）。**只放已查过的 uid**：值为 null 表示查过但没有数据，
     * 键不存在表示还没查（或设置没开）。数据源见 [com.nga.next.data.IpLocationLookup]。
     */
    val ipLocations: Map<Long, String?> = emptyMap(),
) {
    val totalPages: Int get() = if (rowsPage <= 0) 1 else ((totalRows + rowsPage - 1) / rowsPage).coerceAtLeast(1)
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
        }

    val isFiltered: Boolean get() = filter != TopicReadFilter.ALL

    /** 筛选态下 `authorid` 是**过滤后的偏移**，楼层号不再连续，提示里要说清楚。 */
    val filterHint: String?
        get() = when (filter) {
            TopicReadFilter.ALL -> null
            TopicReadFilter.TOPIC_AUTHOR -> "只看楼主 · 共 ${totalRows} 层"
            TopicReadFilter.AUTHOR -> "只看 ${userNameOf(filterAuthorId)} · 共 ${totalRows} 层"
            TopicReadFilter.ME -> "只看我 · 共 ${totalRows} 层"
        }

    private fun userNameOf(uid: Long): String =
        users[uid]?.username?.takeIf { it.isNotBlank() } ?: "UID:$uid"

    fun groupNameOf(user: NgaUser?): String? = userMeta.groupNameOf(user)

    fun reputationOf(user: NgaUser?): Int? = userMeta.reputationOf(user)

    fun medalsOf(user: NgaUser?): List<MedalInfo> = userMeta.medalsOf(user)

    fun levelNameOf(value: Int): String? = userMeta.levelNameOf(value)
}

/**
 * 5.8 单楼速览：`read.php?pid=` 取回的那一层。
 *
 * 数据只有一层楼 + 一个作者，所以不套 [TopicReadUiState]（那套带分页/筛选/缓存，
 * 速览弹窗一条都用不上）。
 */
data class ReplyPeekState(
    val pid: Long = 0,
    val loading: Boolean = false,
    val post: TopicPost? = null,
    val user: NgaUser? = null,
    /** 附件/正文相对图片路径的基址（`__GLOBAL._ATTACH_BASE_VIEW`）。 */
    val attachBase: String? = null,
    val error: String? = null,
)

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
)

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
) : ViewModel() {

    private val _uiState = MutableStateFlow(TopicReadUiState())
    val uiState: StateFlow<TopicReadUiState> = _uiState.asStateFlow()

    /** 已经发起过查询的 uid：翻页/重组会反复触发请求，这里去重（结果仍在 [ipLocation] 的缓存里）。 */
    private val ipRequested = mutableSetOf<Long>()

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
            for (uid in targets) {
                val location = lookup.lookup(uid)
                _uiState.value = _uiState.value.copy(
                    ipLocations = _uiState.value.ipLocations + (uid to location),
                )
            }
        }
    }

    // ---------------------------------------------------------------- 5.8 单楼速览

    private val _peek = MutableStateFlow<ReplyPeekState?>(null)

    /** 非空即弹「单楼速览」；正文里点跨页 / 跨帖的 `[pid]` 时进来。 */
    val peek: StateFlow<ReplyPeekState?> = _peek.asStateFlow()

    /**
     * 速览一层楼：`read.php?pid=`（与当前页码、筛选视角无关）。
     *
     * 不写正文缓存：速览是一次性的旁路查询，落缓存只会让「同一 pid 两种数据源」不同步。
     */
    fun peekReply(pid: Long) {
        if (pid <= 0) return
        _peek.value = ReplyPeekState(pid = pid, loading = true)
        viewModelScope.launch {
            try {
                val page = api.readReplyByPid(pid)
                val post = pickPeekedPost(page.posts, pid)
                _peek.value = ReplyPeekState(
                    pid = pid,
                    post = post,
                    user = post?.let { page.users[it.authorid] },
                    attachBase = page.attachBase,
                    error = if (post == null) "该楼层不存在、审核中或已删除" else null,
                )
            } catch (e: NgaApiException) {
                _peek.value = ReplyPeekState(pid = pid, error = e.userMessage("速览失败"))
            } catch (e: Exception) {
                _peek.value = ReplyPeekState(pid = pid, error = e.userMessage("速览失败"))
            }
        }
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
    fun openReport(tid: Long, pid: Long, fid: Long, stid: Long = 0) {
        if (tid <= 0) return
        _report.value = ReportState(tid = tid, pid = pid, loading = true)
        viewModelScope.launch {
            val reasons = runCatching { api.reportReasons(fid = fid, stid = stid) }.getOrDefault(emptyList())
            _report.value = ReportState(tid = tid, pid = pid, reasons = reasons)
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

    /** 当前视图的账号维度：未登录一律 0，与登录态严格隔离。 */
    private val cacheUid: Long get() = uidProvider() ?: 0L

    /**
     * 缓存里的视图维度：未登录一律 `read_only`（D22），登录后按筛选视角区分
     * normal / author（带目标 uid，见 `TopicReadCacheRepository.viewKey`）/ me。
     */
    private fun cacheViewMode(state: TopicReadUiState): TopicReadViewMode = when {
        uidProvider() == null -> TopicReadViewMode.READ_ONLY
        state.filter == TopicReadFilter.ME -> TopicReadViewMode.ME
        state.filter != TopicReadFilter.ALL -> TopicReadViewMode.AUTHOR
        else -> viewMode
    }

    fun open(tid: Long) {
        if (_uiState.value.tid == tid && _uiState.value.posts.isNotEmpty()) return
        _uiState.value = TopicReadUiState(tid = tid, loading = true)
        load(tid = tid, page = 1, force = false)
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

    /** 退出筛选回全部楼层。 */
    fun showAll() = setFilter(TopicReadFilter.ALL, 0L)

    private fun setFilter(filter: TopicReadFilter, authorId: Long) {
        val s = _uiState.value
        if (s.tid == 0L || s.loading) return
        if (s.filter == filter && s.filterAuthorId == authorId) return
        // 视角一换，楼层集合、总数、页数全变：清空旧行并回到第 1 页，
        // 否则会拿旧列表配新 totalRows，页脚页码当场错乱
        _uiState.value = s.copy(
            filter = filter,
            filterAuthorId = authorId,
            posts = emptyList(),
            page = 1,
            totalRows = 0,
            pendingFloor = null,
            error = null,
            loading = true,
        )
        load(tid = s.tid, page = 1, force = false)
    }

    fun goto(page: Int) {
        val s = _uiState.value
        if (s.loading || page < 1) return
        _uiState.value = s.copy(loading = true, error = null, pendingFloor = null)
        load(tid = s.tid, page = page, force = false)
    }

    fun next() = goto(_uiState.value.page + 1)

    fun prev() = goto(_uiState.value.page - 1)

    /** 手动刷新（D20）：忽略缓存强制重取。 */
    fun refresh() {
        val s = _uiState.value
        if (s.loading) return
        _uiState.value = s.copy(loading = true, error = null)
        load(tid = s.tid, page = s.page, force = true)
    }

    /**
     * 楼层跳转（旧 App 菜单「楼层跳转」）：`lou` 从 0 起，页号 = `lou / 每页行数 + 1`。
     *
     * 目标页已经在手上时不重新请求，只置 [TopicReadUiState.pendingFloor] 让 UI 滚动；
     * 换页时沿用缓存（2 分钟内的页直接命中）。
     */
    fun jumpToFloor(floor: Int) {
        val s = _uiState.value
        if (s.loading) return
        val rows = s.rowsPage.takeIf { it > 0 } ?: 20
        val target = floor.coerceAtLeast(0)
        val page = target / rows + 1
        if (page == s.page && s.posts.isNotEmpty()) {
            _uiState.value = s.copy(pendingFloor = target)
            return
        }
        _uiState.value = s.copy(loading = true, error = null, pendingFloor = target)
        load(tid = s.tid, page = page, force = false)
    }

    /** UI 滚动到位（或确认目标楼层不存在）后清位，避免重组时重复滚动。 */
    fun consumePendingFloor() {
        if (_uiState.value.pendingFloor != null) {
            _uiState.value = _uiState.value.copy(pendingFloor = null)
        }
    }

    private fun load(tid: Long, page: Int, force: Boolean) {
        viewModelScope.launch {
            val current = _uiState.value
            val uid = cacheUid
            val mode = cacheViewMode(current)
            // AUTHOR 视图按目标 uid 分键；ME 的目标就是自己，已经在 uid 维度里了，不必重编
            val cacheAuthorId =
                if (current.filter == TopicReadFilter.AUTHOR) current.filterAuthorId else 0L
            val apiAuthorId = when (current.filter) {
                TopicReadFilter.ALL -> null
                TopicReadFilter.TOPIC_AUTHOR, TopicReadFilter.AUTHOR -> current.filterAuthorId.takeIf { it > 0 }
                TopicReadFilter.ME -> current.filterAuthorId.takeIf { it > 0 && uid > 0 }
            }
            if (!force) {
                val hit = runCatching {
                    cache.load(tid, page, mode, anonKey, uid, cacheAuthorId)
                }.getOrNull()
                if (hit != null) {
                    val flags = cache.flags(tid, page, mode, anonKey, uid, cacheAuthorId)
                    _uiState.value = applyPage(current, hit, page, flags, fromCache = true)
                    return@launch
                }
            }
            try {
                val result = api.readTopic(
                    tid = tid,
                    page = page.toString(),
                    authorId = apiAuthorId,
                )
                // 能回复 = 登录态 + 未锁帖；锁帖/只读版面下回复入口必须藏起来
                val canReply = uid != 0L && (result.header?.locked ?: 0) == 0
                val flags = TopicReadFlags.of(result, canReply = canReply)
                _uiState.value = applyPage(current, result, page, flags, fromCache = false)
                runCatching {
                    cache.save(
                        tid = tid,
                        page = result,
                        viewMode = mode,
                        anonKey = anonKey,
                        uid = uid,
                        authorId = cacheAuthorId,
                        flags = flags,
                    )
                }
            } catch (e: NgaApiException.NotLoggedIn) {
                _uiState.value = current.copy(
                    loading = false,
                    needLogin = true,
                    flags = current.flags or TopicReadFlags.NEED_LOGIN,
                    error = e.detail ?: "该主题需要登录后查看",
                )
            } catch (e: NgaApiException) {
                _uiState.value = current.copy(loading = false, error = e.message ?: "加载失败")
            } catch (e: Exception) {
                _uiState.value = current.copy(loading = false, error = e.message ?: "加载失败")
            }
        }
    }

    private fun applyPage(
        current: TopicReadUiState,
        page: TopicPage,
        requestedPage: Int,
        flags: Int,
        fromCache: Boolean,
    ): TopicReadUiState = current.copy(
        tid = current.tid,
        // 版面 id 只在 `__T.fid` 里给，老缓存没有就沿用上一页的值
        fid = page.header?.fid?.takeIf { it > 0 } ?: current.fid,
        title = page.header?.subject ?: current.title,
        forumName = page.forumName ?: current.forumName,
        posts = page.posts,
        users = page.users,
        page = if (page.page > 0) page.page else requestedPage,
        totalRows = page.totalRows,
        rowsPage = page.rowsPage,
        loading = false,
        error = null,
        needLogin = false,
        flags = flags,
        fromCache = fromCache,
        // 缓存命中时 attachBase 来自缓存的 payload；老缓存没有该字段就沿用上一页的值
        attachBase = page.attachBase ?: current.attachBase,
        // 用户组/徽章/声望表跟楼层同一次请求回来；缓存命中时同样来自 payload，缺了沿用旧值
        userMeta = page.userMeta.takeIf { it != TopicUserMeta() } ?: current.userMeta,
        // 作者 uid 每次请求都带回（`__T.authorid`），「只看楼主」在任何一页都拿得到
        topicAuthorId = page.header?.authorid?.takeIf { it > 0 } ?: current.topicAuthorId,
        // 投票是主题级的：本页没带（老缓存 / HTML 降级缺字段）就沿用上一页的
        vote = page.vote ?: current.vote,
    )
}

/**
 * 从 `read.php?pid=` 的返回里挑出目标楼层。
 *
 * JSON 形态只有 1 行，HTML 降级形态是**包含该楼的整页**（`TopicReadApi.md` §1），
 * 所以必须按 `pid` 挑；挑不到不能拿第一行凑数——那会展示一层完全无关的楼。
 */
internal fun pickPeekedPost(posts: List<TopicPost>, pid: Long): TopicPost? =
    posts.firstOrNull { it.pid == pid }
