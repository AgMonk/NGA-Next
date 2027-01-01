package com.nga.next.routes

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.items
import com.nga.next.ui.bbcode.BbCodeLite
import com.nga.next.ui.bbcode.ReplyTemplate
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.selection.rememberSelectionState
import androidx.compose.foundation.text.contextmenu.builder.item
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuKeys
import androidx.compose.foundation.text.contextmenu.modifier.appendTextContextMenuComponents
import androidx.compose.foundation.text.contextmenu.modifier.filterTextContextMenuComponents
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.nga.next.app.AppContainer
import com.nga.next.data.DisplayBlockResolver
import com.nga.next.data.ExtraBlockConfig
import com.nga.next.data.OfficialBlockRules
import com.nga.next.ui.block.BlockedReplyNotice
import com.nga.next.ui.bbcode.markdownCompatEnabled
import com.nga.next.ui.bbcode.parseBbCode
// 12.12：源码弹窗统一实体还原（库内纯函数，命名/十进制/十六进制实体一起解）
import com.nga.bbscode.decodeHtmlEntities
import com.nga.next.data.AppIpLocations
import com.nga.next.data.activeScannerTaskOf
import com.nga.next.data.scannerTaskDraftOf
import com.nga.next.database.ReplyHistoryObservationKind
import com.nga.next.database.ReplyHistoryTaskStatus
import com.nga.next.database.ReplyHistoryTaskType
import com.nga.next.worker.ReplyHistoryWorker
import com.nga.next.data.DefaultSearchRepository
import com.nga.next.ui.bbcode.BbCodeContext
import com.nga.next.ui.bbcode.FromClient
import com.nga.next.ui.bbcode.NgaRoute
import com.nga.next.ui.bbcode.NgaUrlRoutes
import com.nga.next.ui.favorite.FavoritePickerDialog
import com.nga.next.ui.favorite.rememberFavoritePicker
import com.nga.next.ui.floor.AlterLogBlock
import com.nga.next.ui.floor.EditHistoryDialog
import com.nga.next.ui.floor.FloorAttachmentsDialog
import com.nga.next.ui.floor.FloorGifts
import com.nga.next.ui.floor.forumReplyEnabled
import com.nga.next.ui.floor.FloorSignature
import com.nga.next.ui.floor.HiddenFloor
import com.nga.next.ui.floor.LevelTableDialog
import com.nga.next.ui.floor.floorAgreeCount
import com.nga.next.ui.floor.floorAuthorName
import com.nga.next.ui.floor.floorDisagreeLabel
import com.nga.next.ui.floor.floorLocationFailureText
import com.nga.next.ui.floor.floorRateTone
import com.nga.next.ui.floor.FloorRateTone
import com.nga.next.ui.floor.floorReputationEntryText
import com.nga.next.ui.floor.floorShowsGroupAndReputation
import com.nga.next.ui.floor.uiFloorSlots
import com.nga.next.ui.floor.PenaltyBadge
import com.nga.next.ui.floor.penaltyHighlight
import com.nga.next.ui.floor.registerDurationText
import com.nga.next.ui.floor.ReputationDetailDialog
import com.nga.next.ui.floor.ReportDialog
import com.nga.next.mmkv.ForumReputationStore
import com.nga.next.mmkv.ReputationKindStore
import com.nga.next.ui.notice.NoticeActionButton
import com.nga.next.ui.common.ShareLinks
import com.nga.next.viewmodel.QuickReplyKind
import com.nga.next.ui.bbcode.BbCodeContent
import com.nga.next.ui.bbcode.LocalBbCodeCollapseStates
import com.nga.next.ui.bbcode.rememberCollapseExpandedStates
import com.nga.next.ui.bbcode.SelectedQuote
import com.nga.next.ui.bbcode.decodeBase64Strict
import com.nga.next.ui.bbcode.escapeSelectedForQuote
import com.nga.next.ui.bbcode.isBase64Decodable
import com.nga.next.ui.bbcode.restoreSelectedText
import com.nga.next.ui.bbcode.BbCodeEngine
import com.nga.next.ui.bbcode.BbCodeEngineSetting
import com.nga.next.ui.bbcode.BbCodeRenderEngine
import com.nga.next.mmkv.SettingsStore
import com.nga.next.ui.common.FloorJumpDialog
import com.nga.next.ui.common.PageJumpDialog
import com.nga.next.ui.image.ImageViewerDialog
import com.nga.next.ui.image.mergeImageGallery
import com.nga.next.ui.image.LocalAttachBase
import com.nga.next.ui.image.LocalImageOpener
import com.nga.next.ui.image.NgaImageUrl
import com.nga.next.ui.image.collectImageUrls
import com.nga.next.ui.user.AnonymousSpyAvatar
import com.nga.next.ui.user.BuffAvatar
import com.nga.next.ui.user.UserAvatar
import com.nga.next.ui.vote.VoteBlock
import com.nga.next.ui.user.accountStatusOf
import com.nga.next.ui.webview.BbsCodeWebViewBlock
import com.nga.next.ui.components.NgaCommonMenuButton
import com.nga.next.ui.components.NgaMoreSubMenu
import com.nga.next.ui.components.NgaIcons
import com.nga.next.ui.common.NgaSectionTopBar
import com.nga.next.ui.common.rememberFloatActionsVisible
import com.nga.next.ui.read.InPageSearchBar
import com.nga.next.ui.read.TopicBookmarkDrawer
import com.nga.next.ui.read.TopicReadEndDrawer
import com.nga.next.ui.read.searchInPage
import com.nga.next.ui.read.TopicReadFloatingControls
import com.nga.next.ui.theme.AdaptiveTwoPane
import com.nga.next.viewmodel.TopicReadUiState
import com.nga.next.viewmodel.TopicReadViewModel
import com.nga.next.viewmodel.TopicBookmarkViewModel
import com.nga.next.viewmodel.TopicReadFilter
import com.nga.next.viewmodel.userMessage
import com.nga.webapi.api.SearchApi
import com.nga.webapi.model.MedalInfo
import com.nga.webapi.model.NgaUser
import com.nga.webapi.model.AlterInfoParser
import com.nga.webapi.model.TopicPost
import com.nga.webapi.model.TypeBadge
import com.nga.webapi.api.UserApi
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.random.Random
import kotlin.math.abs
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * 主题正文页（`routes/topic/read`）。
 *
 * 一次渲染一页楼层，翻页沿用旧 App 模式：顶栏/页脚显示「当前页/总页数」，点开跳页对话框
 * （输入页码 + 首页/尾页），页脚另有「跳楼」按楼层号跳转；**不做滚到底自动续页**。
 * 楼层内部布局**对齐旧 App `item_reply.xml`**（`No-Gay-Alliance-Kotlin`）：左侧 62dp 圆形头像，右侧用户名 /
 * 账号状态 / 威望 / 发帖数，楼层号与客户端靠右，正文占满整宽，底部左侧修改记录、
 * 右侧发帖时间，再下一行赞踩数。
 *
 * 正文 BBCode 走 AST 渲染（`ui/bbcode/BbCodeContent.kt`），图片/表情已在里层处理；
 * 双引擎（WebView）对照见计划 §14 任务 6–7。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopicReadScreen(
    container: AppContainer,
    tid: Long,
    onBack: () -> Unit,
    onNeedLogin: () -> Unit,
    /** 顶栏「提醒」按钮：宿主跳提醒消息页（替代原顶栏刷新按钮；刷新仍在右下浮动按钮组）。 */
    onNotices: () -> Unit = {},
    /**
     * B1.5 / A11：从「主题历史」进来时恢复上次读到的页码；null = 第 1 页。
     *
     * 只在这一屏首次进入时用一次，之后翻页由 VM 自己的 `page` 决定。
     */
    initialPage: Int? = null,
    /** B1.5 / A11：恢复上次读到的楼层 `lou`（null/0 = 只定位到页首）。 */
    initialFloor: Int? = null,
    /**
     * 5.7 楼层定位：链接带的 `pid`（`read.php?tid=&pid=`）。
     *
     * 非空时正文先发 `pid=<pid>&to=1` 让服务端 302 指到 pid 所在页（**不看链接自带的 page**），
     * 落地后再按 pid 滚到那一楼。
     */
    initialPid: Long? = null,
    /** 只看视图独立路由：进入本屏即按该筛选视角加载（ALL = 普通正文页）。 */
    initialFilter: TopicReadFilter = TopicReadFilter.ALL,
    /** 只看目标 uid（楼主 / TA / 我）。 */
    initialFilterAuthorId: Long = 0L,
    /** 只看匿名入口锚点 pid。 */
    initialFilterAnonPid: Long = 0L,
    /**
     * 宿主分配的入口序号：每次从列表 / 链接新点进来都不同，作为二级页的 `from` 返回时原样带回。
     *
     * 视图 VM 按 tid 常驻 Activity：序号变了才是「重新点进来」，要按入口参数（点按主题时设置 /
     * 历史恢复 / 指定页）重新定位；序号没变是「从二级页返回重挂」，保持当前页（bug②）。
     */
    entryId: Long = 0L,
    /**
     * 编辑成功返回刷新令牌（宿主每次编辑保存后递增）：变化时对当前页 force 重拉，
     * 同一次进入的普通返回重挂不会重复刷新。
     */
    refreshId: Long = 0L,
    /**
     * 需求 3：API 标题未返回前的占位标题（从主题列表点进来时带入该行主题标题）。
     *
     * 仅作首帧占位：`state.title` 非空后仍以 API 回包为准（见 [resolveTopicTitle]）；
     * null / 空白时回退 `主题 $tid`。
     */
    titlePlaceholder: String? = null,
    /** 6.2 正文里的 `[tid=…]` 带 pid 时用它一起跳（`onOpenTopic` 的无 pid 版本保持兼容）。 */
    onOpenTopicAtPid: (Long, Long?) -> Unit = { tid, _ -> },
    /** 7.17「本版主题」/ 更多-跳转到-当前版面：跳到主题所在版面的列表（`__T.fid`）。 */
    onOpenForum: (Long) -> Unit = {},
    /** 所有只看入口（全部 / 楼主 / TA / 我 / 匿名）统一压入新正文路由，由宿主决定返回与来源。 */
    onOpenTopicFilter: (TopicReadFilter, Long, Long) -> Unit,
    /** 8.1 用户中心：点楼层用户名菜单里的「查看资料」。 */
    onOpenUser: (Long) -> Unit = {},
    /** B1.5：通用菜单里的「主题历史」入口（宿主挂 `Screen.TopicHistory`）。 */
    onTopicHistory: () -> Unit = {},
    /** 更多菜单「跳转到 → 搜索」：跳转到搜索页（宿主挂 `Screen.Search`，搜贴标签）。 */
    onOpenSearch: () -> Unit = {},
    /** 通用菜单「私信」入口（宿主挂 `Screen.Messages`）。 */
    onMessages: (() -> Unit)? = null,
    /** 通用菜单「收藏夹」入口（宿主挂 `Screen.Favorites`）。 */
    onFavorites: (() -> Unit)? = null,
    /** A09 / B1.6：通用菜单「回复历史」入口（宿主挂 `Screen.ReplyHistory`）。 */
    onReplyHistory: (() -> Unit)? = null,
    /** A10 / B1.7：通用菜单「举报记录」入口（宿主挂 `Screen.ReportHistory`）。 */
    onReportHistory: (() -> Unit)? = null,
    /** 通用菜单「Base64转换器」入口：宿主跳独立 Base64 路由页。 */
    onOpenBase64: (() -> Unit)? = null,
    /** 6.2 正文里的 `[tid=…]`：同屏打开另一个主题（由宿主路由表提供）。 */
onOpenTopic: (Long) -> Unit = {},
    /** 12.3 编辑楼层：`(tid, pid)` 交给宿主挂 `Screen.Edit`（主楼 `pid = 0`）。 */
    onEditPost: (Long, Long, Boolean) -> Unit = { _, _, _ -> },
    /**
     * 7.18 回复 / 引用 / 评论：跳独立编辑页（`kind, tid, fid, pid`）；第六参非空表示正文选区引用。
     * 2026-12-15 用户口径：弹窗改成专门页面（参照旧 App `PostActivity`）。
     */
    onOpenReply: (QuickReplyKind, Long, Long, Long, Boolean, SelectedQuote?) -> Unit = { _, _, _, _, _, _ -> },
    /** 12.11 第三方表情包上传：`(tid, fid)` 交给宿主挂 `Screen.EmoteUpload`（入口在顶部更多菜单）。 */
    onOpenEmoteUpload: (Long, Long) -> Unit = { _, _ -> },
    /** 8.9 该用户发布的主题：跳专门列表页（用户中心不再内嵌查这类列表）。 */
    onOpenUserTopics: (Long) -> Unit = {},
    /** 8.17 该用户回复过的主题：跳专门列表页。 */
    onOpenUserReplies: (Long) -> Unit = {},
    /** 7.17「本版主题」：作者在当前版面内的主题列表（对齐 web-vite）。 */
    onOpenForumTopics: (Long, Long) -> Unit = { _, _ -> },
    /** 7.17「本版精华」：作者在当前版面内的精华主题列表（对齐 web-vite）。 */
    onOpenForumDigest: (Long, Long) -> Unit = { _, _ -> },
    /** 7.17「本版回复」：查该作者在当前版面内的回复（只读跳转）。 */
    onOpenForumReplies: (Long, Long) -> Unit = { _, _ -> },
    /**
     * 需求 2：`[pid]` 尾部「+」与目标楼不在本页时的兜底——跳独立的讨论路由页
     * （`pid` + 当前主题标题）。速览弹窗已移除，本页不再持有速览状态。
     */
    onOpenPidDiscussion: (pid: Long, topicTitle: String) -> Unit = { _, _ -> },
    /**
     * A20 匿名识破：匿名楼层用户菜单「识破匿名」→ 宿主路由到 `AnonymousRevealScreen`。
     * 参数：主题 tid、匿名楼 pid（入口锚点）、匿名显示名、楼层号、默认比对 uid（主题作者）、
     * 当前页已见实名候选（uid to 用户名，供全主题扫描）。
     */
    onOpenAnonymousReveal: (
        tid: Long,
        anonymPid: Long,
        anonymName: String,
        anonymLou: Int,
        defaultUid: Long,
        users: List<Pair<Long, String>>,
    ) -> Unit = { _, _, _, _, _, _ -> },
) {
    val vmKey = when (initialFilter) {
        TopicReadFilter.ALL -> "topic-read-$tid"
        TopicReadFilter.TOPIC_AUTHOR -> "topic-read-$tid-topic-author"
        TopicReadFilter.ME -> "topic-read-$tid-me"
        TopicReadFilter.AUTHOR -> "topic-read-$tid-author-$initialFilterAuthorId"
        TopicReadFilter.ANON -> "topic-read-$tid-anon-$initialFilterAnonPid"
    }
    val vm: TopicReadViewModel = viewModel(key = vmKey) {
        TopicReadViewModel(
            api = container.topicReadApi,
            cache = container.topicReadCache,
            uidProvider = { container.accountRepository.cachedUid },
            ipLocation = AppIpLocations,
            diagnosis = container.replyDiagnosisApi,
            // B1.5：浏览历史只在「全部楼层」视角记录，恢复时也以此为口径
            history = container.topicHistoryRepository,
            // A10 / B1.7：举报成功后本地留存（服务端无查询接口）
            reportHistory = container.reportHistoryRepository,
            // A09 / B1.6：浏览正文时把看到的回复落回复历史（仅全部楼层视角）
            replyHistory = container.replyHistoryRepository,
        )
    }
    // A02 / B4.2 楼层书签：本地 Room 表 `topic_bookmark`，抽屉列表 / 收藏 / 删除 / 清空。
    val bookmarkVm: TopicBookmarkViewModel = viewModel(key = "topic-bookmark-$tid") {
        TopicBookmarkViewModel(container.bookmarkRepository)
    }
    val bookmarkState by bookmarkVm.uiState.collectAsStateWithLifecycle()
    val state by vm.uiState.collectAsStateWithLifecycle()
    // 5.12 编辑历史 / 5.13 举报：两个独立弹窗状态（都不进正文缓存）
    val editHistoryState by vm.editHistory.collectAsStateWithLifecycle()
    val reportState by vm.report.collectAsStateWithLifecycle()
    // 顶栏标题口径（API 标题优先，未回包时用外部占位）；`[pid]` 讨论路由页也复用这份标题
    val currentTopicTitle = resolveTopicTitle(state.title, titlePlaceholder, tid)
    // 7.7 / A23 IP 属地：持久表 `ip_trace` 为唯一事实源（同一作者 3 小时内不重复请求）；
    // 是否显示由设置决定，默认关
    remember(container) {
        AppIpLocations.install(container.ipTraceRepository, container.ipTraceRepository)
    }
    val showIpLoc = remember { SettingsStore.showIpLoc }
    // 12.3 编辑入口只挂在自己的楼层上：登录态变化时要重算菜单，所以订阅 activeUid
    val selfUid by container.accountRepository.activeUid
        .collectAsStateWithLifecycle(initialValue = container.accountRepository.cachedUid)
    /** 当前登录用户是否本帖楼主（`__T.authorid`）：最近附件仅楼主本人可用。 */
    val isTopicOwner = selfUid != null && state.topicAuthorId > 0L && selfUid == state.topicAuthorId
    // 7.9 作者签名：设置开关控制，默认关
    val showSignature = remember { SettingsStore.showSignature }
    // A04 / A05 额外屏蔽名单（用户 + 关键字，MMKV）：进页读取一次，命中用户屏蔽的回复以
    // BlockedReplyNotice 替换正文并展示备注；配置页改完返回重进即生效。
    val extraBlockConfig = remember { container.extraBlockStore.config() }
    // 官方屏蔽名单（服务端只存 ucp 配置、不做过滤）：按当前登录账号拉取，展示层本地判定；
    // 与额外屏蔽一起交给 DisplayBlockResolver 合并出命中原因。
    val officialBlockRules by container.officialBlockStore.rules.collectAsStateWithLifecycle()
    val officialBlockEnabled by container.officialBlockStore.enabled.collectAsStateWithLifecycle()
    LaunchedEffect(selfUid) { container.officialBlockStore.ensure(selfUid) }
    // ---- ViewPager2 式横向翻页：HorizontalPager + 每页独立列表状态 ----
    val pageCountNow = maxOf(state.totalPages, state.page, 1)
    val pageCountState = rememberUpdatedState(pageCountNow)
    val pagerState = rememberPagerState(
        initialPage = (state.page - 1).coerceAtLeast(0),
        pageCount = { pageCountState.value },
    )
    // 每页各自保留纵向滚动位置；切换主题/筛选视角时重置，进出二级页时通过 Saver 恢复。
    val pageListStates = rememberSaveable(
        tid,
        state.filter,
        state.filterAuthorId,
        state.filterAnonPid,
        saver = Saver(
            save = { map ->
                map.entries.sortedBy { it.key }.flatMap { (page, listState) ->
                    listOf(page, listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
                }.toIntArray()
            },
            restore = { saved ->
                mutableMapOf<Int, LazyListState>().apply {
                    var i = 0
                    while (i + 2 < saved.size) {
                        put(saved[i], LazyListState(saved[i + 1], saved[i + 2]))
                        i += 3
                    }
                }
            },
        ),
    ) { mutableMapOf<Int, LazyListState>() }

    // 页数据被缓存窗口淘汰后，同步释放它的滚动位置，避免长时间翻页无限累积
    LaunchedEffect(state.pages.keys, state.page) {
        val keep = state.pages.keys + state.page
        pageListStates.keys.retainAll(keep)
    }
    fun pageListState(page: Int): LazyListState = pageListStates.getOrPut(page) { LazyListState() }
    val currentListState = pageListState(state.page)
    // E：正文页浮动按钮组按滚动方向显隐（与列表页共用同一个判定）
    val floatActionsVisible = rememberFloatActionsVisible(currentListState)
    // 滑动落页 -> 同步 VM 当前页 / 历史 / 相邻页预加载
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { index ->
                val target = index + 1
                if (vm.uiState.value.page != target) vm.onPageSettled(target)
            }
    }
    // VM 页码变化（跳页 / 跳楼 / pid 定位 / 筛选回到首页）-> 驱动 Pager；跨多页直接定位不打穿中间页
    LaunchedEffect(state.page) {
        val count = maxOf(state.totalPages, state.page, 1)
        val target = (state.page - 1).coerceIn(0, count - 1)
        if (pagerState.currentPage != target || pagerState.settledPage != target) {
            if (abs(pagerState.currentPage - target) > 1) {
                pagerState.scrollToPage(target)
            } else {
                pagerState.animateScrollToPage(target)
            }
        }
    }
    // 5.20 不可见楼层占位：全部/筛选视角都按绝对 lou 槽位补齐
    val slots = remember(state.posts, state.page, state.rowsPage, state.totalRows) {
        uiFloorSlots(
            posts = state.posts,
            page = state.page,
            rowsPage = state.rowsPage,
            totalRows = state.totalRows,
        )
    }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showPageJump by remember { mutableStateOf(false) }
var showFloorJump by remember { mutableStateOf(false) }
    // 5.19 声望等级表弹窗（`__F.custom_level`，只读）：等级表是版面级数据，翻页时不变
    var showLevels by remember { mutableStateOf(false) }
    // 7.18 回复 / 引用 / 评论：改为跳独立编辑页（宿主的 `Screen.Reply`），本页不再持有弹窗状态
    // 右侧书签/速览抽屉（对齐 nga-kot `activity_reply_list.xml` 的 end 抽屉）；
    // 打开态只是本页临时 UI 状态，不进 ViewModel、不进缓存。
    var drawerOpen by remember { mutableStateOf(false) }
    // A02 / B4.2 楼层书签抽屉：与「目录」速览抽屉并列，开关书签列表/收藏/清空。
    var bookmarkDrawerOpen by remember { mutableStateOf(false) }
    // 书签清空二次确认弹窗：null = 未确认。
    var pendingBookmarkClear by remember { mutableStateOf(false) }
    // 10.3 / 10.9：收藏本帖 / 收藏本楼共用一个选夹对话框
    val favoritePicker = rememberFavoritePicker(
        repository = container.favoriteRepository,
        onMessage = { msg -> scope.launch { snackbar.showSnackbar(msg) } },
    )
    // 未登录先拦一道：收藏是写操作，游客身份下 add 只会拿到 403
    val requireLogin: (() -> Unit) -> Unit = { action ->
        if (container.accountRepository.cachedUid == null) {
            scope.launch { snackbar.showSnackbar("未登录，无法收藏") }
        } else {
            action()
        }
    }
    // 举报同属写操作，只是提示文案不同（游客提交只会拿到 403）
    val requireLoginFor: (String, () -> Unit) -> Unit = { actionName, action ->
        if (container.accountRepository.cachedUid == null) {
            scope.launch { snackbar.showSnackbar("未登录，无法$actionName") }
        } else {
            action()
        }
    }
    // 右下角回复按钮（旧 App `float_button_post`）：主楼级回复（pid=0），跳独立编辑页；
    // 未登录同样由 requireLoginFor 拦一道，与楼层菜单里的回复同口径。
    val onFabReply: () -> Unit = {
        requireLoginFor("回复") {
            onOpenReply(QuickReplyKind.REPLY, tid, state.fid, 0L, isTopicOwner, null)
        }
    }

    // 正文内链跳转（6.2 / 6.8）：正文里的 [tid]/[pid]/[uid]/[fid]/[@用户名]/外链统一交给宿主。
    // 本页能定位到 pid 就直接滚动；不在本页（含跨帖引用）交给宿主跳 pid 讨论路由页，不静默吞掉点击。
    val appContext = LocalContext.current
    val searchRepository = remember { DefaultSearchRepository(SearchApi(container.ngaClient)) }
    val openExternal: (String) -> Unit = { url ->
        val opened = runCatching {
            appContext.startActivity(
                android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)),
            )
        }.isSuccess
        if (!opened) scope.launch { snackbar.showSnackbar("无法打开链接") }
    }
    // 顶栏「更多」的复制组（2026-12-15 用户口径：按所在页面提供复制 BBCode / 官方链接，
    // 不再吊起系统分享面板）。链接与 BBCode 由 `ShareLinks` 统一拼，口径与旧 App `mi_copy_link` 同址。
    val copyTopicLink: () -> Unit = {
        ShareLinks.copy(appContext, ShareLinks.topicLink(tid), "已复制官方链接")
    }
    val copyTopicBbCode: () -> Unit = {
        ShareLinks.copy(appContext, ShareLinks.topicBbCode(tid, state.title), "已复制 BBCode")
    }
    // 楼层定位：本页滚动；不在本页交给宿主跳独立的 pid 讨论路由页（`[pid]` 与站内 read.php?pid= 共用）
    val openFloor: (Long) -> Unit = { pid ->
        val index = state.posts.indexOfFirst { it.pid == pid }
        if (index >= 0) {
            scope.launch { pageListState(state.page).animateScrollToItem(index) }
        } else {
            onOpenPidDiscussion(pid, currentTopicTitle)
        }
    }
    /**
     * `[pid]` 标签点击（对齐 web-vite `case 'pid'`）：
     * - 带 tid：同帖走 `locatePid` / 跨帖带 pid 切屏（`to=1` 定位）；
     * - 缺 tid：本页有就滚动；否则用 `readReplyByPid` 反查 tid 后跳转，失败提示「楼层定位失败：…」。
     */
    val openPidByLink: (Long, Long?) -> Unit = { pid, linkTid ->
        if (pid > 0L) {
            when {
                linkTid != null && linkTid > 0L -> {
                    if (linkTid == tid) vm.locatePid(pid) else onOpenTopicAtPid(linkTid, pid)
                }
                state.posts.any { it.pid == pid } -> openFloor(pid)
                else -> scope.launch {
                    runCatching { vm.resolveReplyTid(pid) }
                        .onSuccess { resolvedTid ->
                            when {
                                resolvedTid == null -> {
                                    val reason = runCatching {
                                        container.replyDiagnosisApi.explain(pid)
                                    }.getOrNull()
                                    snackbar.showSnackbar(floorLocationFailureText(reason))
                                }
                                resolvedTid == tid -> vm.locatePid(pid)
                                else -> onOpenTopicAtPid(resolvedTid, pid)
                            }
                        }
                        .onFailure { e ->
                            snackbar.showSnackbar("楼层定位失败：${e.message ?: "网络异常"}")
                        }
                }
            }
        }
    }
    /**
     * 16.8 站内链接改写：正文里的链接大多是 `bbs.nga.cn/read.php?tid=…` 这类站内绝对地址，
     * 直接丢给浏览器会在 App/浏览器之间来回跳。能认出路由就走站内，认不出（或站外）才交系统。
     */
    val openAnyUrl: (String) -> Unit = { url ->
        when (val route = NgaUrlRoutes.parse(url)) {
            is NgaRoute.Topic -> {
                if (route.tid == tid) {
                    route.pid?.let { openFloor(it) }
                } else if (route.pid != null && route.pid!! > 0L) {
                    // 5.7 跨主题且带 pid：交给宿主带着 pid 切屏，目标页用 `to=1` 定位
                    onOpenTopicAtPid(route.tid, route.pid)
                } else {
                    onOpenTopic(route.tid)
                }
            }
            is NgaRoute.Floor -> openFloor(route.pid)
            is NgaRoute.Forum -> onOpenForum(route.fid)
            is NgaRoute.User -> onOpenUser(route.uid)
            null -> openExternal(url)
        }
    }
    /**
     * B4.3 页内查找：命中是「posts 下标 + 摘要」（`searchInPage` 口径），滚动前要按 pid 映射回
     * 槽位下标，并补投票块占的那一格——与楼层跳转同一个偏移口径，否则会差一楼。
     */
    var inPageSearchOpen by remember { mutableStateOf(false) }
    var inPageQuery by remember { mutableStateOf("") }
    var inPageHitIndex by remember { mutableStateOf(-1) }
    val inPageHits = remember(state.posts, inPageQuery) { searchInPage(state.posts, inPageQuery) }
    val jumpToHit: (Int) -> Unit = { index ->
        val hit = inPageHits.getOrNull(index)
        if (hit == null) {
            inPageHitIndex = -1
        } else {
            inPageHitIndex = index
            val pid = state.posts.getOrNull(hit.postIndex)?.pid
            val slotIndex = slots.indexOfFirst { slot -> slot.post?.pid == pid && pid != null }
            if (slotIndex >= 0) {
                val offset = if (state.vote != null) 1 else 0
                scope.launch { pageListState(state.page).animateScrollToItem(slotIndex + offset) }
            }
        }
    }
    // 换关键词后自动落在第一个命中，省一次「下一个」
    LaunchedEffect(inPageHits) {
        if (inPageHits.isNotEmpty()) jumpToHit(0) else inPageHitIndex = -1
    }
    val bbContext = BbCodeContext(
        onOpenUrl = openAnyUrl,
        onOpenTopic = onOpenTopic,
        onOpenFloor = { pid, linkTid -> openPidByLink(pid, linkTid) },
        onOpenUser = onOpenUser,
        onOpenUserByName = { name ->
            scope.launch {
                val uid = searchRepository.resolveUserByNameOrUid(name)
                if (uid != null) onOpenUser(uid) else snackbar.showSnackbar("找不到用户「$name」")
            }
        },
        onOpenForum = onOpenForum,
        // `[pid]` 尾部「+」：跳独立的 pid 讨论路由页（带上当前主题标题）
        onPidPlus = { pid -> onOpenPidDiscussion(pid, currentTopicTitle) },
    )

    LaunchedEffect(refreshId) {
        vm.refreshOnReturn(refreshId)
    }

    LaunchedEffect(
        tid,
        initialPage,
        initialFloor,
        initialPid,
        entryId,
        initialFilter,
        initialFilterAuthorId,
        initialFilterAnonPid,
    ) {
        // 只看独立路由：固定从第 1 页按筛选视角加载，不吃历史恢复 / 上次阅读设置
        if (initialFilter != TopicReadFilter.ALL) {
            vm.open(
                tid = tid,
                startPage = 1,
                startFloor = 0,
                entryId = entryId,
                filter = initialFilter,
                filterAuthorId = initialFilterAuthorId,
                filterAnonPid = initialFilterAnonPid,
                titleHint = titlePlaceholder,
            )
            return@LaunchedEffect
        }
        // 5.7：链接带 pid 时走定位通道（`pid + to=1`），优先级高于历史恢复的 page/floor
        when {
            initialPid != null && initialPid > 0 ->
                vm.openAtPid(tid, initialPid, entryId = entryId, titleHint = titlePlaceholder)
            initialPage != null -> {
                // 从主题历史页显式进入：恢复参数原样使用，不受「打开模式」设置影响
                vm.open(
                    tid,
                    startPage = initialPage,
                    startFloor = initialFloor ?: 0,
                    entryId = entryId,
                    titleHint = titlePlaceholder,
                )
            }
            SettingsStore.topicClickPageMode == SettingsStore.TOPIC_CLICK_LAST_READ -> {
                // 行为设置「上次看到的页数」：读浏览历史恢复 lastPage/lastFloor；
                // 没有历史记录时回落第 1 页。VM 内部 `entered` 守卫保证返回重进不被重置。
                val history = runCatching {
                    container.topicHistoryRepository.resume(tid)
                }.getOrNull()
                vm.open(
                    tid,
                    startPage = history?.lastPage?.coerceAtLeast(1) ?: 1,
                    startFloor = history?.lastFloor ?: 0,
                    entryId = entryId,
                    titleHint = titlePlaceholder,
                )
            }
            // 「总是打开第一页」及其它模式：从第 1 页开始
            else -> vm.open(
                tid,
                startPage = 1,
                startFloor = 0,
                entryId = entryId,
                titleHint = titlePlaceholder,
            )
        }
    }

    // 7.7：设置开启时，逐作者串行查 IP 属地（VM 内部去重 + 进程级缓存）
    LaunchedEffect(state.posts, showIpLoc) {
        if (showIpLoc) vm.requestIpLocations(state.posts.map { it.authorid })
    }

    // 每页使用独立的 LazyListState，翻页回来时自然保留原滚动位置，不再在页码切换时强制回顶。

    // 楼层跳转落地：翻到目标页后按 `lou` 定位；被审核的楼层整行不返回，但槽位占位在（5.20），
    // 所以能滚到占位块；目标不在本页时只提示。
    LaunchedEffect(state.page, state.pendingFloor, state.posts, slots) {
        val target = state.pendingFloor ?: return@LaunchedEffect
        if (state.loading) return@LaunchedEffect
        val index = slots.indexOfFirst { it.lou == target }
        if (index >= 0) {
            // 投票块（5.10）是列表里的第一个 item，楼层下标要加上这段偏移
            val offset = if (state.vote != null) 1 else 0
            pageListState(state.page).animateScrollToItem(index + offset)
        } else {
            snackbar.showSnackbar("$target 楼不存在或审核中")
        }
        vm.consumePendingFloor()
    }

    // 5.7 楼层定位落地：链接给的 pid 找到就滚过去（找不到说明该楼被审核/删除，只提示不重试）。
    // 与 pendingFloor 分开：pid 定位可能跨页，页号是服务端 302 给的，不靠本地推算。
    LaunchedEffect(state.page, state.pendingPid, state.posts, slots) {
        val target = state.pendingPid ?: return@LaunchedEffect
        if (state.loading) return@LaunchedEffect
        val index = slots.indexOfFirst { it.post?.pid == target }
        if (index >= 0) {
            val offset = if (state.vote != null) 1 else 0
            pageListState(state.page).animateScrollToItem(index + offset)
        } else {
            // 找不到目标楼时先发一次只读 reply prepare：审核/锁定等状态会返回服务端报错，
            // 问不出原因再回退「找不到对应楼层」。
            val reason = vm.explainInvisible(target)
            snackbar.showSnackbar(floorLocationFailureText(reason))
        }
        vm.consumePendingPid()
    }

    if (showPageJump) {
        PageJumpDialog(
            current = state.page,
            total = state.totalPages,
            onDismiss = { showPageJump = false },
            onJump = { page ->
                showPageJump = false
                vm.goto(page)
            },
            // 5.3：「尾页」不按本地 totalPages 猜，发服务端 `page=e` 拿真末页
            onJumpLast = {
                showPageJump = false
                vm.gotoLast()
            },
        )
    }
    if (showFloorJump) {
        FloorJumpDialog(
            totalFloors = state.totalRows,
            onDismiss = { showFloorJump = false },
            onJump = { floor ->
                showFloorJump = false
                vm.jumpToFloor(floor)
            },
        )
    }
    FavoritePickerDialog(state = favoritePicker)
    // 5.12 / 5.13：楼层「更多」两项的弹窗
    editHistoryState?.let {
        EditHistoryDialog(
            state = it,
            onSelect = vm::selectEditVersion,
            onDismiss = vm::dismissEditHistory,
        )
    }
    reportState?.let {
        ReportDialog(state = it, onSubmit = vm::submitReport, onDismiss = vm::dismissReport)
    }
    // 5.19 声望等级表：数据来自 `__F.custom_level`（`state.userMeta.customLevels`），
    // 版面级、不随翻页变化；空表由弹窗自己给空态文案。
    if (showLevels) {
        LevelTableDialog(
            levels = state.userMeta.customLevels,
            forumName = state.forumName,
            onDismiss = { showLevels = false },
        )
    }


    Scaffold(
        topBar = {
            // 与主题列表页同一套顶栏（`ui/common/NgaSectionTopBar.kt`，2026-12-15 用户口径：
            // 返回左箭头 + 标题 + 右侧同一组按钮，别两页各写一套）。
            // 2026-12-29 用户口径：顶栏只保留「提醒 / 更多」；更多菜单前两项为二级菜单
            // 「对主题」（收藏/观察/扫描/复制官方链接/复制bbcode）与「跳转到」（当前版面/只看楼主/只看我/主题历史/回复历史/举报记录/搜索），
            // 只看模式下隐藏「只看」选项，并移除原「全部楼层」「跳页」「找人」三项。
            NgaSectionTopBar(
                title = currentTopicTitle,
                onBack = onBack,
                actions = {
                    // 提醒入口与主题列表页同位置（用户口径：移除顶栏刷新按钮，换成提醒消息按钮）；
                    // 正文刷新仍在右下浮动按钮组里的刷新按钮；未读时显示数字角标。
                    NoticeActionButton(container = container, onClick = onNotices)
                    NgaCommonMenuButton(
                        // 提醒已提到顶栏，通用菜单不再重复「提醒」行（对齐主题列表页）
                        showNotices = false,
                        // 主题详情页通用菜单不显示「找人」行（2026-12-29 用户口径）
                        showFindUser = false,
                        // 私信 / 收藏夹 / 主题历史 / 回复历史 / 举报记录收进「跳转到」二级菜单，通用区不再重复
                        hiddenEntries = setOf("私信", "收藏夹", "主题历史", "回复历史", "举报记录"),
                        onMessages = onMessages,
                        // B1.5：正文页也能进主题浏览历史（不再显示「待接入」）
                        onTopicHistory = onTopicHistory,
                        onReplyHistory = onReplyHistory,
                        onReportHistory = onReportHistory,
                        onFavorites = onFavorites,
                        onOpenBase64 = onOpenBase64,
                        trailing = { dismiss ->
                            var subjectExpanded by remember { mutableStateOf(false) }
                            var jumpExpanded by remember { mutableStateOf(false) }
                            // 2026-12-29 用户口径：更多菜单前两项为二级菜单入口
                            // 「对主题」：收藏 / 观察 / 扫描 / 复制官方链接 / 复制bbcode
                            // 「跳转到」：当前版面 / 只看楼主 / 只看我 / 主题历史 / 回复历史 / 举报记录 / 私信 / 收藏夹 / 搜索
                            NgaMoreSubMenu("对主题", subjectExpanded, { subjectExpanded = it }) {
                                DropdownMenuItem(
                                    text = { Text("收藏") },
                                    onClick = {
                                        subjectExpanded = false
                                        dismiss()
                                        requireLogin { favoritePicker.open(tid, 0, "收藏本帖到") }
                                    },
                                )
                                // A09：观察主题入口放在主题详情页菜单；浏览该主题时会把楼层回复登记到回复历史
                                DropdownMenuItem(
                                    text = { Text("观察") },
                                    onClick = {
                                        subjectExpanded = false
                                        dismiss()
                                        scope.launch {
                                            runCatching {
                                                container.replyHistoryRepository.addObservation(
                                                    kind = ReplyHistoryObservationKind.TOPIC,
                                                    targetId = tid,
                                                    targetName = currentTopicTitle,
                                                )
                                            }.onSuccess {
                                                snackbar.showSnackbar("已加入观察主题")
                                            }.onFailure {
                                                snackbar.showSnackbar("添加观察主题失败")
                                            }
                                        }
                                    },
                                )
                                // 回复历史扫描任务快捷入口：不做弹窗，直接按当前主题最大页数建一条
                                // SCANNER 任务（起始页 1、结束页 = 当前总页数），并立即触发扫描链。
                                // 已在跑/排队的同主题扫描任务不重复添加（防止同页并发两次）。
                                DropdownMenuItem(
                                    text = { Text("扫描") },
                                    onClick = {
                                        subjectExpanded = false
                                        dismiss()
                                        scope.launch {
                                            runCatching {
                                                val repo = container.replyHistoryRepository
                                                val active = activeScannerTaskOf(repo.listTasks(), tid)
                                                if (active != null) {
                                                    null to active
                                                } else {
                                                    val draft = scannerTaskDraftOf(tid, currentTopicTitle, state.totalPages)
                                                    repo.addTask(
                                                        topicId = draft.topicId,
                                                        title = draft.title,
                                                        remark = draft.remark,
                                                        type = draft.type,
                                                        startPage = draft.startPage,
                                                        endPage = draft.endPage,
                                                    )
                                                    val hasRunning = repo.listTasks().any {
                                                        it.type == ReplyHistoryTaskType.SCANNER &&
                                                            it.status == ReplyHistoryTaskStatus.IN_PROCESS
                                                    }
                                                    if (!hasRunning) ReplyHistoryWorker.triggerNow(appContext)
                                                    draft to null
                                                }
                                            }.onSuccess { (draft, active) ->
                                                if (draft != null) {
                                                    snackbar.showSnackbar("已添加扫描任务：第 ${draft.startPage}~${draft.endPage} 页")
                                                } else if (active != null) {
                                                    snackbar.showSnackbar(
                                                        "该主题已有扫描任务（第 ${active.currentPage}/${active.endPage.coerceAtLeast(active.totalPage)} 页），未重复添加",
                                                    )
                                                }
                                            }.onFailure {
                                                snackbar.showSnackbar("添加扫描任务失败")
                                            }
                                        }
                                    },
                                )
                                // 复制组：复制官方链接 / 复制 BBCode（旧 App `mi_copy_link` 的延伸）；
                                // 系统分享入口已按 2026-12-16 口径移除。
                                DropdownMenuItem(
                                    text = { Text("复制官方链接") },
                                    onClick = { subjectExpanded = false; dismiss(); copyTopicLink() },
                                )
                                DropdownMenuItem(
                                    text = { Text("复制bbcode") },
                                    onClick = { subjectExpanded = false; dismiss(); copyTopicBbCode() },
                                )
                            }
                            NgaMoreSubMenu("跳转到", jumpExpanded, { jumpExpanded = it }) {
                                // 只看模式下隐藏「只看」选项（2026-12-29 用户口径）
                                if (state.filter == TopicReadFilter.ALL) {
                                    // 5.4/5.5 筛选视角：只看楼主 / 只看我（只看 TA 从楼层用户名进）；
                                    // 「全部楼层」入口已按用户口径从菜单移除（筛选视角用「看全部楼层」回退）。
                                    DropdownMenuItem(
                                        text = { Text("只看楼主") },
                                        enabled = state.topicAuthorId > 0L,
                                        onClick = {
                                            jumpExpanded = false
                                            dismiss()
                                            if (state.topicAuthorId > 0L) {
                                                onOpenTopicFilter(
                                                    TopicReadFilter.TOPIC_AUTHOR,
                                                    state.topicAuthorId,
                                                    0L,
                                                )
                                            }
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("只看我") },
                                        onClick = {
                                            jumpExpanded = false
                                            dismiss()
                                            val uid = selfUid
                                            if (uid != null && uid > 0L) {
                                                onOpenTopicFilter(TopicReadFilter.ME, uid, 0L)
                                            } else {
                                                scope.launch { snackbar.showSnackbar("未登录，无法只看我") }
                                            }
                                        },
                                    )
                                }
                                // 当前版面：跳到该主题所属版面的主题列表（返回回到本篇主题）
                                DropdownMenuItem(
                                    text = { Text("当前版面") },
                                    enabled = state.fid > 0L,
                                    onClick = {
                                        jumpExpanded = false
                                        dismiss()
                                        if (state.fid > 0L) onOpenForum(state.fid)
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("主题历史") },
                                    onClick = { jumpExpanded = false; dismiss(); onTopicHistory() },
                                )
                                DropdownMenuItem(
                                    text = { Text("回复历史") },
                                    enabled = onReplyHistory != null,
                                    onClick = { jumpExpanded = false; dismiss(); onReplyHistory?.invoke() },
                                )
                                DropdownMenuItem(
                                    text = { Text("举报记录") },
                                    enabled = onReportHistory != null,
                                    onClick = { jumpExpanded = false; dismiss(); onReportHistory?.invoke() },
                                )
                                DropdownMenuItem(
                                    text = { Text("私信") },
                                    enabled = onMessages != null,
                                    onClick = { jumpExpanded = false; dismiss(); onMessages?.invoke() },
                                )
                                DropdownMenuItem(
                                    text = { Text("收藏夹") },
                                    enabled = onFavorites != null,
                                    onClick = { jumpExpanded = false; dismiss(); onFavorites?.invoke() },
                                )
                                // 2026-12-29 用户口径：搜索入口收进「跳转到」二级菜单，点击跳转到搜索页
                                DropdownMenuItem(
                                    text = { Text("搜索") },
                                    onClick = { jumpExpanded = false; dismiss(); onOpenSearch() },
                                )
                            }
                            // 12.11 第三方表情包上传：图片作为回复附件 + [code] JSON（写操作，未登录拦一道）
                            DropdownMenuItem(
                                text = { Text("上传表情包") },
                                onClick = {
                                    dismiss()
                                    requireLoginFor("上传表情包") { onOpenEmoteUpload(tid, state.fid) }
                                },
                            )
                            // 「跳页」入口按 2026-12-29 用户口径从菜单移除：翻页仍走右下浮动页码 chip 与分页页脚。
                            // 右侧书签/速览抽屉（旧 App `mi_bookmark_query`）
                            DropdownMenuItem(
                                text = { Text("目录") },
                                onClick = { dismiss(); drawerOpen = true },
                            )
                            // A02 / B4.2 楼层书签抽屉：本地收藏的楼层列表，点条目跳楼定位
                            DropdownMenuItem(
                                text = { Text("楼层书签") },
                                onClick = { dismiss(); bookmarkDrawerOpen = true },
                            )
                            // 5.19 声望等级表（同 `custom_level`）：楼层里显示「等级名」的地方，
                            // 用户常问「这个等级怎么来的」，所以给一张按门槛分档的表。
                            // 游客 / 无自定义等级时弹窗内是空态文案，不做禁用（否则用户不知道为什么点不了）。
                            DropdownMenuItem(
                                text = { Text("声望等级") },
                                onClick = { dismiss(); showLevels = true },
                            )
                        },
                    )
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
        AdaptiveTwoPane(
            modifier = Modifier.fillMaxSize(),
            primary = { bodyModifier ->
            Column(modifier = bodyModifier) {
            // B4.3 页内查找条：挂在列表上方，不参与列表测量
            if (inPageSearchOpen) {
                InPageSearchBar(
                    query = inPageQuery,
                    onQueryChange = { inPageQuery = it },
                    hitCount = inPageHits.size,
                    currentIndex = inPageHitIndex,
                    onPrev = {
                        if (inPageHits.isNotEmpty()) {
                            jumpToHit((inPageHitIndex - 1 + inPageHits.size) % inPageHits.size)
                        }
                    },
                    onNext = {
                        if (inPageHits.isNotEmpty()) {
                            jumpToHit((inPageHitIndex + 1) % inPageHits.size)
                        }
                    },
                    onClose = { inPageSearchOpen = false },
                )
            }
            state.error?.takeIf { state.posts.isNotEmpty() }?.let { msg ->
                Surface(color = MaterialTheme.colorScheme.errorContainer) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = msg,
                            modifier = Modifier.weight(1f),
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (state.needLogin) {
                            TextButton(onClick = onNeedLogin) { Text("去登录") }
                        } else {
                            TextButton(onClick = { vm.refresh() }) { Text("重试") }
                        }
                    }
                }
            }

            // 筛选态提示条：`authorid` 下分页是过滤后的偏移，楼层号不连续，必须让用户知道自己在看什么
            state.filterHint?.let { hint ->
                Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = hint,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        TextButton(onClick = { onOpenTopicFilter(TopicReadFilter.ALL, 0L, 0L) }) { Text("退出筛选") }
                    }
                }
            }

            // 下拉刷新：与右下角刷新按钮 / 错误条重试共用 `vm.refresh()`，指示器动画统一由
            // `state.refreshing` 驱动——PullToRefreshBox 在 isRefreshing 变 true 时自己把指示器
            // 动画到阈值位，所以点刷新按钮与下拉触发的是同一套动画。
            PullToRefreshBox(
                isRefreshing = state.refreshing,
                onRefresh = { vm.refresh() },
                modifier = Modifier.fillMaxSize(),
            ) {
HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    beyondViewportPageCount = 1,
                ) { pageIndex ->
                    val pageNumber = pageIndex + 1
                    // 页面级视图：posts/users/highlight 等从该页快照读取，主题级字段沿用同一份 state
                    val pageMeta = remember(state, pageNumber) { state.copy(page = pageNumber) }
                    val pageState = pageMeta.currentPage
                    val pageList = pageListState(pageNumber)
                    val pageSlots = remember(pageState.posts, pageNumber, pageState.rowsPage, pageState.totalRows) {
                        uiFloorSlots(
                            posts = pageState.posts,
                            page = pageNumber,
                            rowsPage = pageState.rowsPage,
                            totalRows = pageState.totalRows,
                        )
                    }
                    // Pager 会预组合相邻页：这里触发按页加载 / 命中内存缓存时直接跳过
                    LaunchedEffect(
                        state.tid,
                        state.filter,
                        state.filterAuthorId,
                        state.filterAnonPid,
                        pageNumber,
                        state.totalPages,
                        state.page,
                    ) {
                        if (state.tid > 0L && pageNumber <= maxOf(state.totalPages, state.page)) {
                            vm.ensurePage(pageNumber)
                        }
                    }
                    CompositionLocalProvider(LocalAttachBase provides state.attachBase) {
                        when {
                            pageState.loading && pageState.posts.isEmpty() -> Column(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) { CircularProgressIndicator() }

                            // 单页失败：只在该页给出重试入口，仍可左右滑去其它页；包一层列表让下拉刷新也能触发
                            pageState.error != null && pageState.posts.isEmpty() -> LazyColumn(
                                state = pageList,
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                item {
                                    Column(
                                        modifier = Modifier.fillParentMaxSize().padding(24.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                    ) {
                                        Text(
                                            text = pageState.error,
                                            style = MaterialTheme.typography.bodyMedium,
                                            textAlign = TextAlign.Center,
                                        )
                                        if (pageState.needLogin) {
                                            TextButton(onClick = onNeedLogin) { Text("去登录") }
                                        } else {
                                            TextButton(onClick = { vm.retryPage(pageNumber) }) { Text("重试") }
                                        }
                                    }
                                }
                            }

                            // 空态也包一层可滚动列表：否则没有可滚动内容时下拉手势传不到外层刷新容器
                            pageSlots.isEmpty() -> LazyColumn(
                                state = pageList,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(bottom = 96.dp),
                            ) {
                                item {
                                    Column(
                                        modifier = Modifier.fillParentMaxSize().padding(24.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                    ) {
                                        // 5.6 只看匿名：视图为空是合法终态（主题里本来就没有匿名楼），
                                        // 不能套「审核中或已删除」那句，否则用户会以为数据丢了。
                                        if (state.filter == TopicReadFilter.ANON) {
                                            Text("没有匿名楼层", style = MaterialTheme.typography.bodyMedium)
                                            Text(
                                                "该主题没有可显示的匿名回复",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            TextButton(onClick = { onOpenTopicFilter(TopicReadFilter.ALL, 0L, 0L) }) {
                                                Text("看全部楼层")
                                            }
                                        } else {
                                            Text("没有可显示的楼层", style = MaterialTheme.typography.bodyMedium)
                                            Text(
                                                "审核中或已删除的楼层不会返回，槽位仍然保留",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }

                            else -> LazyColumn(
                                state = pageList,
                                modifier = Modifier.fillMaxSize(),
                                // 底部留 ~96dp 安全区：最后一楼不被右下角浮动按钮组遮挡
                                contentPadding = PaddingValues(bottom = 96.dp),
                            ) {
                                // 5.10 投票 / 投注 / 评分：主题级信息，放在楼层列表上方（与 web-vite 同位置）
                                pageMeta.vote?.let { vote ->
                                    item(key = "vote-block") {
                                        VoteBlock(
                                            vote = vote,
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                        )
                                    }
                                }
                                items(
                                    pageSlots,
                                    key = { slot ->
                                        slot.post?.pid?.takeIf { p -> p != 0L }?.let { "P$it" } ?: "L${slot.lou}"
                                    },
                                ) { slot ->
                                    val post = slot.post
                                    if (post == null) {
                                        // 5.20 不可见楼层占位：整行不返回但 lou 槽位保留
                                        HiddenFloor(lou = slot.lou)
                                    } else {
                                        FloorCard(
                                            post = post,
                                            user = pageState.users[post.authorid],
                                            meta = pageMeta,
                                            // 需求 5：to=1 / 同帖 locatePid 定位到的目标楼层，楼层号高亮
                                            highlightedPid = pageState.highlightPid,
                                            showIpLoc = showIpLoc,
                                            showSignature = showSignature,
                                            extraBlockConfig = extraBlockConfig,
                                            officialBlockRules = officialBlockRules,
                                            officialBlockEnabled = officialBlockEnabled,
                                            onFilterAuthor = { uid -> onOpenTopicFilter(TopicReadFilter.AUTHOR, uid, 0L) },
                                            // 5.6 只看匿名楼层：入口锚点就是这层楼的 pid（服务端回全帖匿名楼）
                                            onFilterAnonymous = { pid -> onOpenTopicFilter(TopicReadFilter.ANON, 0L, pid) },
                                            // A20 匿名识破：仅匿名楼显示，带主题作者默认 uid 与当前页实名候选
                                            onRevealAnonymous = { p ->
                                                val candidates = pageState.users
                                                    .filterKeys { it > 0L }
                                                    .map { (u, info) -> u to info.username }
                                                onOpenAnonymousReveal(
                                                    p.tid.takeIf { it > 0L } ?: state.tid,
                                                    p.pid,
                                                    floorAuthorName(p.authorid, pageState.users[p.authorid]?.username),
                                                    p.lou,
                                                    state.topicAuthorId,
                                                    candidates,
                                                )
                                            },
                                            onOpenUser = onOpenUser,
                                            // 声望弹窗里的相关版面入口：复用正文版面跳转
                                            onOpenForum = onOpenForum,
                                            // 声望弹窗里 uid 派生个人声望名：按 uid 查用户名拼回
                                            resolveUsername = { uid ->
                                                runCatching {
                                                    container.userRepository.infoSnapshot(uid).detail.username
                                                }.getOrNull()
                                            },
                                            // 12.3 编辑：只给自己的楼层挂入口（别人的楼服务端必回权限不足）
                                            selfUid = selfUid,
                                            onEditPost = { post ->
                                                requireLoginFor("编辑") {
                                                    onEditPost(
                                                        post.tid.takeIf { it > 0 } ?: state.tid,
                                                        post.pid,
                                                        isTopicOwner,
                                                    )
                                                }
                                            },
                                            bbContext = bbContext,
                                            onFavoriteFloor = { post ->
                                                requireLogin {
                                                    favoritePicker.open(
                                                        post.tid.takeIf { it > 0L } ?: state.tid,
                                                        post.pid,
                                                        "收藏本楼到",
                                                    )
                                                }
                                            },
                                            onBookmarkFloor = { post ->
                                                requireLogin {
                                                    bookmarkVm.add(
                                                        tid = post.tid.takeIf { it > 0 } ?: state.tid,
                                                        pid = post.pid,
                                                        lou = post.lou,
                                                        page = pageNumber,
                                                        title = currentTopicTitle,
                                                        summary = post.content,
                                                    )
                                                    scope.launch { snackbar.showSnackbar("已加入书签") }
                                                }
                                            },
                                            // 7.17 赞 / 踩：写接口已接入（`TopicReadApi.rateReply`，toggle 语义）。
                                            // 未登录先拦截；自己的楼层按官方口径预判（服务端也会拒绝）。
                                            // 成功后由 VM 根据响应 `data[1]` 增量改 score / score2，这里用 Snackbar 展示服务端提示。
                                            onRate = { value, post ->
                                                val uid = container.accountRepository.cachedUid
                                                val action = if (value == 1) "点赞" else "点踩"
                                                when {
                                                    uid == null -> scope.launch { snackbar.showSnackbar("未登录，无法$action") }
                                                    post.authorid > 0L && post.authorid == uid -> scope.launch {
                                                        snackbar.showSnackbar("不能支持或反对自己发布的帖子")
                                                    }
                                                    else -> scope.launch {
                                                        runCatching {
                                                            vm.rateReply(
                                                                tid = post.tid.takeIf { it > 0L } ?: state.tid,
                                                                pid = post.pid,
                                                                value = value,
                                                            )
                                                        }.onSuccess { result ->
                                                            if (result != null) snackbar.showSnackbar(result.message)
                                                        }.onFailure { e ->
                                                            snackbar.showSnackbar(e.userMessage("操作失败"))
                                                        }
                                                    }
                                                }
                                            },
                                            onReply = { kind, post ->
                                                requireLoginFor("回复") {
                                                    onOpenReply(
                                                        kind,
                                                        post.tid.takeIf { it > 0 } ?: state.tid,
                                                        state.fid,
                                                        post.pid,
                                                        isTopicOwner,
                                                        null,
                                                    )
                                                }
                                            },
                                            onQuoteSelected = { post, quote ->
                                                requireLoginFor("引用") {
                                                    onOpenReply(
                                                        QuickReplyKind.QUOTE,
                                                        quote.tid.takeIf { it > 0 } ?: state.tid,
                                                        state.fid,
                                                        post.pid,
                                                        isTopicOwner,
                                                        quote,
                                                    )
                                                }
                                            },
                                            // 8.9 / 8.17：看该作者的全部主题 / 回复 → 专门列表页
                                            onOpenUserTopics = onOpenUserTopics,
                                            onOpenUserReplies = onOpenUserReplies,
                                            // 7.17 本版主题 / 精华 / 回复：当前版面内的作者发言（专门列表页）
                                            onOpenForumTopics = onOpenForumTopics,
                                            onOpenForumDigest = onOpenForumDigest,
                                            onOpenForumReplies = onOpenForumReplies,
                                            // 5.12 编辑历史：只查不写，权限不足由服务端文案透出
                                            onEditHistory = { post ->
                                                vm.openEditHistory(
                                                    tid = post.tid.takeIf { it > 0 } ?: state.tid,
                                                    pid = post.pid,
                                                )
                                            },
                                            // 5.13 举报（主楼 pid=0；stid 合集 id 本页不持有，按 0 传）
                                            onReport = { post ->
                                                requireLoginFor("举报") {
                                                    vm.openReport(
                                                        tid = post.tid.takeIf { it > 0 } ?: state.tid,
                                                        pid = post.pid,
                                                        fid = state.fid,
                                                        // A10 / B1.7：举报落库快照（打开弹窗时带入，避免提交前翻页丢上下文）
                                                        targetTitle = state.title,
                                                        targetContent = post.content,
                                                        targetUsername = pageState.users[post.authorid]?.username,
                                                        targetUserId = post.authorid.takeIf { it > 0 },
                                                    )
                                                }
                                            },
                                        )
                                    }
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
            },
            secondary = { railModifier ->
                TopicReadFloorRail(
                    posts = state.posts,
                    users = state.users,
                    onOpenFloor = openFloor,
                    modifier = railModifier,
                )
            },
        )
        // 右下角浮动按钮组：页码 chip / 刷新 / 回复（对齐 nga-kot `float_button_*`）。
        // 滚动显隐与主题列表页同一套判定（`ui/common/FloatActionsVisibility.kt`）：
        // 下滚隐藏、上滚或回顶恢复；底部 96dp 安全区照旧，隐藏期间最后一楼不被挡。
        AnimatedVisibility(
            visible = floatActionsVisible,
            enter = fadeIn() + slideInVertically(initialOffsetY = { it / 2 }),
            exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 2 }),
            modifier = Modifier.align(Alignment.BottomEnd),
        ) {
            TopicReadFloatingControls(
                page = state.page,
                totalPages = state.totalPages,
                canReply = state.canReply,
                loading = state.loading,
                onJumpPage = { showPageJump = true },
                onRefresh = { vm.refresh() },
                onReply = onFabReply,
            )
        }
        // 右侧目录抽屉：本页楼层速览 + 收藏夹入口；楼层书签列表见并列的 [TopicBookmarkDrawer]
        TopicReadEndDrawer(
            open = drawerOpen,
            posts = state.posts,
            users = state.users,
            onOpenFloor = openFloor,
            onOpenFavorite = {
                requireLogin { favoritePicker.open(tid, 0, "收藏本帖到") }
            },
            onDismiss = { drawerOpen = false },
            onSearch = { inPageSearchOpen = true },
        )
        // A02 / B4.2 楼层书签抽屉：本地收藏的本主题楼层，点条目跳楼定位，行内删除 / 右上角清空。
        val bookmarkEntries = bookmarkState.entries.filter { it.tid == tid }
        TopicBookmarkDrawer(
            open = bookmarkDrawerOpen,
            bookmarks = bookmarkEntries,
            currentPost = null,
            onAdd = {},
            onRemove = { entry -> bookmarkVm.remove(entry.tid, entry.pid) },
            onClear = { pendingBookmarkClear = true },
            onOpen = { entry ->
                if (entry.pid > 0L) {
                    openFloor(entry.pid)
                } else {
                    scope.launch { pageListState(state.page).animateScrollToItem(0) }
                }
            },
            onDismiss = { bookmarkDrawerOpen = false },
        )
        if (pendingBookmarkClear) {
            AlertDialog(
                onDismissRequest = { pendingBookmarkClear = false },
                title = { Text("清空书签") },
                text = { Text("将清空本主题收藏的楼层书签，且不可恢复。") },
                confirmButton = {
                    TextButton(onClick = {
                        pendingBookmarkClear = false
                        bookmarkVm.clearAll()
                    }) { Text("清空") }
                },
                dismissButton = {
                    TextButton(onClick = { pendingBookmarkClear = false }) { Text("取消") }
                },
            )
        }
        }
    }
}

/**
 * 一层楼，结构照搬旧 App `item_reply.xml`：
 *
 * ```
 * [头像62] 用户名 [账号状态]            客户端 3楼
 *          组名(42) 威望 -3.0 圈内人(1500) 发帖 5111
 *          [徽章图标][徽章图标]
 * 标题（粗体，主楼必显）
 * 正文（全宽）
 * ……咩~                                  ← 换脸道具小尾巴
 * 修改:…                        01-27 16:38
 * 赞 0   踩 0
 * ```
 *
 * 头像/组名/声望/徽章/小尾巴的数据都在同一次 `read.php` 响应里（`__U.__GROUPS` /
 * `__U.__MEDALS` / `__U.__REPUTATIONS` / `__U[uid].buffs` / `__F.custom_level`），
 * 由 [TopicReadUiState.userMeta] 透传；游客视角可能整表为空，此时只显示基础信息。
 *
 * 仍未接入：贴条（楼中楼评论已只读展示）、底部操作按钮行里除赞踩以外的手势类交互。
 * 礼物（7.15）自 2026-12-15 起只读展示在作者信息区下方（`ui/floor/FloorGifts.kt`）。
 * IP 属地（7.7）走设置开关 + `func=ucp` 逐作者串行查询，`read.php` 本身不返回该字段。
 */
@Composable
private fun FloorCard(
    post: TopicPost,
    user: NgaUser?,
    meta: TopicReadUiState,
    /**
     * 需求 5：定位目标楼层的 `pid`；非空且与本楼 [TopicPost.pid] 相等时，楼层号文字高亮。
     * 翻页 / 刷新 / 筛选切换后由 VM 清掉，普通 `jumpToFloor` 跳楼不置位。
     */
    highlightedPid: Long? = null,
    /** 7.7 是否显示作者 IP 属地（设置项，默认关）。 */
    showIpLoc: Boolean = false,
    /** 7.9 是否显示作者签名（设置项，默认关）。 */
    showSignature: Boolean = false,
    /** A04 / A05 额外屏蔽名单：命中用户屏蔽的楼层正文替换为备注提示。 */
    extraBlockConfig: ExtraBlockConfig = ExtraBlockConfig(),
    /** 官方屏蔽名单（`get_block_word` 编译后的匹配模型）；命中时正文替换为占位提示。 */
    officialBlockRules: OfficialBlockRules = OfficialBlockRules.EMPTY,
    /** 官方屏蔽本地过滤开关。 */
    officialBlockEnabled: Boolean = true,
    onFilterAuthor: (Long) -> Unit,
    /** 5.6 只看匿名楼层：传这层楼的 `pid`（服务端当入口锚点，返回主题内全部匿名楼）。 */
    onFilterAnonymous: (Long) -> Unit = {},
    /** A20 匿名识破：仅匿名楼菜单出现（宿主路由到匿名识破页）。 */
    onRevealAnonymous: (TopicPost) -> Unit = {},
    onOpenUser: (Long) -> Unit,
    /** 声望明细弹窗里的关联版面入口：跳到对应版面主题列表。 */
    onOpenForum: (Long) -> Unit = {},
    /** 按 uid 查询用户名（声望弹窗拼 uid 派生个人声望名用）。 */
    resolveUsername: suspend (Long) -> String? = { null },
    /** 8.9 / 8.17 楼层用户菜单里的「TA 的主题 / TA 的回复」：跳专门列表页。 */
    onOpenUserTopics: (Long) -> Unit = {},
    onOpenUserReplies: (Long) -> Unit = {},
    /** 7.17「本版主题 / 本版精华」：当前版面内的作者主题列表（对齐 web-vite「只看与查询发言」）。 */
    onOpenForumTopics: (Long, Long) -> Unit = { _, _ -> },
    onOpenForumDigest: (Long, Long) -> Unit = { _, _ -> },
    /** 7.17「本版回复」：当前版面内作者回复列表。 */
    onOpenForumReplies: (Long, Long) -> Unit = { _, _ -> },
    /** 10.9 收藏本楼（`pid` 为 0 的楼层只能收主楼，交给调用方判断）。 */
    onFavoriteFloor: (TopicPost) -> Unit = {},
    /** A02 / B4.2 加入楼层书签（本地表，不写服务端）。 */
    onBookmarkFloor: (TopicPost) -> Unit = {},
    /** 7.17 赞 / 踩（`value = 1` 赞、`-1` 踩）；由宿主调接口并按响应增量更新计数。 */
    onRate: (Int, TopicPost) -> Unit = { _, _ -> },
    /** 7.18 回复 / 引用 / 评论（kind + 楼层）：跳独立编辑页，页面状态由宿主持有。 */
    onReply: (QuickReplyKind, TopicPost) -> Unit = { _, _ -> },
    /** 正文选区菜单「引用」：回调选中引用（已还原表情并转义）交宿主跳回复页。 */
    onQuoteSelected: (TopicPost, SelectedQuote) -> Unit = { _, _ -> },
    /** 5.12 编辑历史（服务端只允许作者/版主，权限不足时展示服务端文案）。 */
    onEditHistory: (TopicPost) -> Unit = {},
    /** 5.13 举报本楼（主楼 `pid = 0`）。 */
    onReport: (TopicPost) -> Unit = {},
    /** 12.3 编辑本楼；[selfUid] 与本楼作者不一致时菜单不显示该项。 */
    selfUid: Long? = null,
    onEditPost: (TopicPost) -> Unit = {},
    /** 6.2 / 6.8：正文内链与提及的跳转能力（引擎 A 用注解、引擎 B 用 JS 桥，口径同一个）。 */
    bbContext: BbCodeContext = BbCodeContext.None,
) {
    // 5.6 匿名楼层：`read.php` 的匿名楼 `authorid` 是**负数**（实测覆盖 -1..-19，`00-conventions.md` §9.47 第 3 条），
    // `__U` 负 uid 桶的 username 是 `#anony_<hex>`，按官方规则换算成中文匿名名，别露成「UID:-3」；
    // 「只看匿名」入口也只在这种楼层上出现。
    val isAnonymousFloor = post.authorid < 0L
    val username = floorAuthorName(post.authorid, user?.username)
    val status = user?.let { accountStatusOf(it.accountBits) }
    val prestige = user?.rvrc?.div(10.0)
    val postCount = user?.postnum ?: 0
    val client = clientText(post.fromClient)
    val attachBase = LocalAttachBase.current
    val context = LocalContext.current
    // 7.14 非图片附件交给系统「打开方式」；没有能接的应用时只提示，不让页面崩
    val openFile: (String) -> Unit = { url ->
        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
        val opened = runCatching { context.startActivity(intent) }.isSuccess
        if (!opened) {
            android.widget.Toast.makeText(context, "没有可打开该附件的应用", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    // A15：本层楼的图集（顺序与正文一致），点图进全屏查看器
    // 回复模板归一（对齐 web-vite）：`[b]Reply to …[/b]` 先套成 `[quote]` 再解析，
// 渲染成引用块而不是一行加粗文字；楼中楼评论的开头模板在 CommentRow 里另行剥掉
    // 6.14 Markdown 兼容：开关纳入 remember key，切换后重进/重组生效
    val markdownCompat = markdownCompatEnabled()
    val ast = remember(post.content, markdownCompat) {
        parseBbCode(ReplyTemplate.normalize(post.content), markdownCompat).children
    }
    // A05 / 官方屏蔽：三套数据合并判定（用户 uid / 用户名 + 正文 / 标题关键词），命中后正文区
    // 替换为占位提示行（保留楼层头与操作区）；匿名楼层 uid 非正不参与用户规则。
    val blockedDecision = remember(
        post.authorid, post.content, post.subject, username, extraBlockConfig, officialBlockRules, officialBlockEnabled,
    ) {
        DisplayBlockResolver.resolveReply(
            content = post.content,
            subject = post.subject,
            authorUid = post.authorid.takeIf { it > 0L },
            authorName = username.takeIf { post.authorid > 0L },
            official = officialBlockRules,
            officialEnabled = officialBlockEnabled,
            extra = extraBlockConfig,
        )
    }
    // 本屏一次性展开（不落盘、不改规则）
    var blockedExpanded by remember(post.pid) { mutableStateOf(false) }
    // A05：命中屏蔽的楼层折叠整层（楼层头、正文、操作行、楼中楼都不渲染），
    // 只保留一行提示；点「展开」后恢复完整楼层。楼层号仍显示在提示行内，避免跳号。
    if (blockedDecision != null && !blockedExpanded) {
        BlockedReplyNotice(
            decision = blockedDecision,
            onExpand = { blockedExpanded = true },
            modifier = Modifier.fillMaxWidth(),
            label = formatFloor(post.lou),
        )
        return
    }
    // 7.14：附件里的图片并入同一条预览序列——正文图和附件图可以一起翻
    val attachImages = remember(post.attachs, attachBase) {
        post.attachs.filter { it.isImage }.mapNotNull { NgaImageUrl.original(it.source, attachBase) }
    }
    val images = remember(ast, attachBase, attachImages) {
        mergeImageGallery(collectImageUrls(ast, attachBase), attachImages)
    }
    var viewerIndex by remember(post.pid) { mutableStateOf<Int?>(null) }
    // 6.13 / D7 相册：点封面开整组图片（与本楼图集分开，相册可能包含未被 [img] 收进来的裸地址）
    var albumImages by remember(post.pid) { mutableStateOf<List<String>?>(null) }
    // 7.19 BBCode 源码弹窗（只读）
    var showSource by remember(post.pid) { mutableStateOf(false) }
    // 7.17 附件弹窗（只读）
    var showAttachDialog by remember(post.pid) { mutableStateOf(false) }
    // 用户全部声望明细弹窗（解析 __U[uid].reputation 串 + 本地种类名缓存）
    var showReputationDialog by remember(post.pid) { mutableStateOf(false) }
    var reputationKindNames by remember(post.pid) { mutableStateOf<Map<Int, String>>(emptyMap()) }

    // 7.11 最后编辑（E 段）/ 7.12 操作记录（L/U/A 段）/ 7.13 楼层高亮等级：都由契约层解析
    val alterInfo = remember(post.alterinfo) { AlterInfoParser.parse(post.alterinfo) }
    val penaltyLevel = remember(alterInfo) { AlterInfoParser.penaltyLevelOf(alterInfo.logs) }
    // 换脸 / 隐藏头像 / 正文小尾巴（bid=131 / 111）
    val buffs = remember(user?.uid, user?.buffs) { BuffAvatar.normalize(user?.buffs) }
    // 多头像用户：对齐官方 `commonui.selectAvatar`（`Math.random()*a.l`）在楼层里随机取一张。
    // remember 以头像串 / buff 为键：同一楼在重组、翻页回来时不会来回跳；整页重新加载才重新抽。
    val portrait = remember(buffs, user?.avatar, attachBase) {
        BuffAvatar.resolvePortrait(user?.avatar, attachBase, buffs) { urls ->
            if (urls.size > 1) urls[Random.nextInt(urls.size)] else urls.firstOrNull()
        }
    }
    val showGroupAndReputation = floorShowsGroupAndReputation(post.authorid)
    val groupName = if (showGroupAndReputation) meta.groupNameOf(user) else null
    // 7.1 本版声望：有自定义等级显示「等级名 数值」，没有就只显示「声望：数值」；
    // 本版表值为 0/缺失时仍显示可点击「声望」入口，不显示 0 值；
    // 版面声望种类名（`__REPUTATIONS[kind]["0"]`，形如「用户XXX的声望」）不展示。
    // 需求 7：自定义等级不再独占一行，统一放在作者信息第二行。
    // 匿名楼层不展示用户组与声望（负 uid 桶里的资料不是可公示的作者资料）。
    val reputationText = if (showGroupAndReputation) {
        floorReputationEntryText(
            value = meta.userMeta.reputationOf(user),
            levelName = meta.userMeta.reputationOf(user)?.let { meta.userMeta.levelNameOf(it) },
        )
    } else {
        null
    }
    val rawReputation = user?.reputation.orEmpty()
    val openReputationDialog: () -> Unit = {
        reputationKindNames = runCatching { ReputationKindStore.load() }.getOrDefault(emptyMap())
        showReputationDialog = true
    }
    val medals = meta.medalsOf(user)
    // 引擎 B 的图片点击要从 composition local 取查看器（不能在 lambda 里读 current）
    val imageOpener = LocalImageOpener.current
    // 7.7 IP 属地：设置开启且已查到时才显示（查过但无数据的不显示）
    val ipLoc = if (showIpLoc) meta.ipLocations[post.authorid] else null
    // 7.8 注册时长：不足 3 个月才显示（口径对齐 web-vite）
    val registerText = remember(user?.regdate) {
        registerDurationText(user?.regdate ?: 0L, System.currentTimeMillis() / 1000)
    }
    // 楼层/热评/评论共用同一套操作行回调（点赞点踩、回复引用、查看、更多），保证交互口径一致
        val actions = FloorActionCallbacks(
            tid = meta.tid,
            fid = meta.fid,
            isFiltered = meta.isFiltered,
            selfUid = selfUid,
            onOpenUser = onOpenUser,
            onRate = onRate,
            onReply = onReply,
            onFilterAuthor = onFilterAuthor,
            onFilterAnonymous = onFilterAnonymous,
            onRevealAnonymous = onRevealAnonymous,
            onOpenUserTopics = onOpenUserTopics,
            onOpenUserReplies = onOpenUserReplies,
            onOpenForumTopics = onOpenForumTopics,
            onOpenForumDigest = onOpenForumDigest,
            onOpenForumReplies = onOpenForumReplies,
            onFavoriteFloor = onFavoriteFloor,
            onBookmarkFloor = onBookmarkFloor,
            onEditPost = onEditPost,
            onEditHistory = onEditHistory,
            onReport = onReport,
        )

    CompositionLocalProvider(
        LocalImageOpener provides { url ->
            val index = images.indexOf(url)
            viewerIndex = if (index >= 0) index else 0
        },
    ) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            // 7.13：本楼被处罚 / 被扣分 → 整层淡色底 + 左侧竖条（被 U 段撤销后自动失效）
            .penaltyHighlight(penaltyLevel)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            // 8.1：点头像直跳用户中心（2026-12-15 用户口径：不再弹菜单）
            // 匿名楼层没有真实头像/用户主页，固定展示间谍占位图标（对齐 web-vite `.avatar-spy`）。
            if (isAnonymousFloor) {
                AnonymousSpyAvatar()
            } else {
                UserAvatar(
                    avatar = portrait.url,
                    modifier = Modifier.clickable(enabled = post.authorid > 0) {
                        onOpenUser(post.authorid)
                    },
                    placeholderText = username,
                    hidden = portrait.hidden,
                )
            }
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // 8.1：点用户名直跳用户中心；「只看 TA / TA 的主题 / TA 的回复」收进操作菜单
                    Text(
                        text = username,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .clickable(enabled = post.authorid > 0) {
                                onOpenUser(post.authorid)
                            },
                    )
                    status?.let {
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "[${it.label}]",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (it.nuked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary,
                            maxLines = 1,
                        )
                    }
                }
                // 需求 7：作者信息固定两行——第一行 用户组（含 memberid）+ 威望；
                // 第二行 声望 + 发帖数。无论是否有自定义声望等级，都不再独占一行；
                // 自定义等级名仍按 [floorReputationEntryText] 输出，放在第二行的声望位置。
                // 匿名楼层隐藏用户组与声望（[showGroupAndReputation]），对应空行整行不渲染。
                if (groupName != null || (prestige != null && prestige != 0.0)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (groupName != null) {
                            Text(
                                text = if (user != null && user.memberid != 0) "$groupName(${user.memberid})" else groupName,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                        }
                        if (prestige != null && prestige != 0.0) {
                            Text(
                                text = "威望 ${formatPrestige(prestige)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (reputationText != null || postCount > 0) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (reputationText != null) {
                            Text(
                                text = reputationText,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .clickable(onClickLabel = "查看全部声望", onClick = openReputationDialog),
                            )
                        }
                        if (postCount > 0) {
                            Text(
                                text = "发帖 $postCount",
                                style = MaterialTheme.typography.labelSmall,
                                // 旧 App 对发帖数 < 100 标红（疑似水军/小号）
                                color = if (postCount < 100) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        // 7.8 注册时长（新号才显示）单独一行，保持上一行严格为「声望 + 发帖数」
                    }
                }
                registerText?.let {
                    Text(
                        text = "注册 $it",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                if (medals.isNotEmpty()) {
                    MedalRow(medals)
                }
            }
            Spacer(Modifier.width(6.dp))
            // 右上角一组（2026-12-15 用户口径）：属地 · 客户端 · 处罚徽标 · 楼层号；
            // 楼层礼物移到楼层号下方并右对齐（2026-12-19 用户口径）。
            Column(horizontalAlignment = Alignment.End) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 匿名楼层不展示 IP 属地，在属地槽位固定标注「[匿名]」
                val locLabel = if (isAnonymousFloor) "[匿名]" else ipLoc
                if (locLabel != null) {
                    Text(
                        text = locLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
                if (client != null) {
                    Text(
                        text = client,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.End,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
                // 7.13：本楼被处罚 / 被扣分徽标（与整层高亮同一套判定）
                if (penaltyLevel > 0) {
                    PenaltyBadge(
                        level = penaltyLevel,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
                // 需求 5：to=1 / 同帖 locatePid 定位到的目标楼层，只高亮楼层号文字
                // （primary 色 + 加粗 + 淡 primary 底），不铺整层底色。
                val isTargetFloor = highlightedPid != null && highlightedPid == post.pid
                Text(
                    text = formatFloor(post.lou),
                    style = MaterialTheme.typography.labelSmall
                        .let { if (isTargetFloor) it.copy(fontWeight = FontWeight.Bold) else it },
                    color = if (isTargetFloor) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    textAlign = TextAlign.End,
                    modifier = Modifier
                        .padding(start = 6.dp)
                        .then(
                            if (isTargetFloor) {
                                Modifier
                                    .background(
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                                        shape = MaterialTheme.shapes.small,
                                    )
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                            } else {
                                Modifier
                            },
                        ),
                )
            }
            // 7.15 楼层礼物（只读展示）：楼层号下方右对齐；空列表不占位、不报错。
            if (post.gifts.isNotEmpty()) {
                FloorGifts(gifts = post.gifts, modifier = Modifier.padding(top = 4.dp))
            }
            }
        }

        if (post.subject.isNotBlank()) {
            Text(
                text = BbCodeLite.unescapeHtml(post.subject),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        // 楼层 type 状态位徽章（锁定/隐藏/审核/审核未通过/编辑/不提示/举报/合集入口/版面入口）移到标题下方
        if (post.statusBadges.isNotEmpty()) {
            FloorStatusBadges(post.statusBadges, modifier = Modifier.padding(top = 2.dp))
        }

        // 正文双引擎（§6.4）：按设置选原生/WebView；auto 规则见 BbCodeEngine。
        // 内链跳转两条路都接：引擎 A 走 LinkAnnotation，引擎 B 走 JS 桥（同一个 bbContext）
        // 附件表是本楼私有的，copy 一份带进 context（6.13）
        val engineSetting = remember { BbCodeEngineSetting.of(SettingsStore.bbcodeEngine) }
        val engine = remember(ast, engineSetting) { BbCodeEngine.choose(ast, engineSetting) }
        // 本楼折叠框展开状态：随楼层（Lazy item，key = pid）保存，返回/滚回都不复位。
        val floorCollapseStates = rememberCollapseExpandedStates("floor-${post.pid}-${post.lou}")
        val floorContext = bbContext.copy(
            attaches = post.attachs,
            // 骰子 seed 上下文（跨文件契约：BbCodeContext 新增 authorId/topicId/postId）：
            // 原生与 WebView 两个引擎用同一套楼层标识，对方字段落盘后即生效。
            authorId = post.authorid,
            topicId = post.tid,
            postId = post.pid,
            onOpenAlbum = { raw ->
                // 相册给的是原始地址，归一成可加载 URL 后再交给查看器
                val urls = raw.mapNotNull { NgaImageUrl.original(it, attachBase) }
                if (urls.isNotEmpty()) albumImages = urls
            },
        )
        when (engine) {
            BbCodeRenderEngine.NATIVE -> {
                val selectionState = rememberSelectionState()
                val selectionMenuModifier = Modifier
                    .appendTextContextMenuComponents {
                        val restored = restoreSelectedText(selectionState.selectedTexts)
                        if (restored.isNotBlank()) {
                            item(key = SelectionMenuCopyKey, label = "复制") {
                                ShareLinks.copy(context, restored, "已复制")
                                selectionState.clear()
                                close()
                            }
                            item(key = SelectionMenuQuoteKey, label = "引用") {
                                onQuoteSelected(
                                    post,
                                    SelectedQuote(
                                        text = escapeSelectedForQuote(restored),
                                        pid = post.pid,
                                        tid = post.tid.takeIf { it > 0L } ?: meta.tid,
                                        authorId = post.authorid,
                                        authorName = username,
                                        postTime = formatFloorTime(post.postdate),
                                    ),
                                )
                                selectionState.clear()
                                close()
                            }
                            val decoded = decodeBase64Strict(restored)
                            if (decoded != null) {
                                item(key = SelectionMenuDecodeKey, label = "解码") {
                                    ShareLinks.copy(context, decoded, "已解码并复制")
                                    selectionState.clear()
                                    close()
                                }
                            }
                        }
                    }
                    .filterTextContextMenuComponents { component ->
                        when (component.key) {
                            SelectionMenuCopyKey, SelectionMenuQuoteKey -> {
                                restoreSelectedText(selectionState.selectedTexts).isNotBlank()
                            }
                            SelectionMenuDecodeKey -> {
                                val restored = restoreSelectedText(selectionState.selectedTexts)
                                restored.isNotBlank() && isBase64Decodable(restored)
                            }
                            // 默认复制用占位符文本、无法还原官方表情；统一由上面的自定义项接管
                            TextContextMenuKeys.CopyKey, TextContextMenuKeys.SelectAllKey -> false
                            else -> true
                        }
                    }
                SelectionContainer(
                    state = selectionState,
                    modifier = Modifier.fillMaxWidth().then(selectionMenuModifier),
                ) {
                    // 折叠框展开状态交给本楼层持有（可保存）：滚出视口、跳转到其他页再返回都保持
                    // （2027-01-01 用户口径：返回后折叠框被复位）。
                    CompositionLocalProvider(
                        LocalBbCodeCollapseStates provides floorCollapseStates,
                    ) {
                        BbCodeContent(nodes = ast, context = floorContext)
                    }
                }
            }
            BbCodeRenderEngine.WEBVIEW -> BbsCodeWebViewBlock(
                nodes = ast,
                dark = isSystemInDarkTheme(),
                onOpenTid = bbContext.onOpenTopic,
                onOpenUid = bbContext.onOpenUser,
                onOpenUrl = bbContext.onOpenUrl,
                // A15 图片查看器：WebView 里点图同样走本楼层的查看器
                onImageClick = imageOpener,
                onOpenPid = { pid, linkTid -> floorContext.onOpenFloor?.invoke(pid, linkTid) },
                onOpenPidPlus = floorContext.onPidPlus,
                attaches = post.attachs,
                // 骰子 seed 上下文（跨文件契约：BbsCodeWebViewBlock 新增同名三参数，默认 0L）
                authorId = post.authorid,
                topicId = post.tid,
                postId = post.pid,
            )
        }

        // 换脸道具小尾巴：官方在正文末尾追加银色「……咩~」（与头像是否隐藏无关）
        portrait.append?.let { tail ->
            Text(
                text = "……$tail~",
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFF9E9E9E),
            )
        }

        // 7.11 最后编辑（alterinfo 的 E 段）：取契约层 E 段解析结果
        val lastEdit = alterInfo.lastEdit?.timestamp
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (lastEdit != null) {
                Text(
                    text = "修改于 ${formatFloorTime(lastEdit)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.weight(1f))
            Text(
                text = formatFloorTime(post.postdate),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

FloorActionRow(
            post = post,
            username = username,
            isAnonymous = isAnonymousFloor,
            replyKind = QuickReplyKind.REPLY,
            actions = actions,
            attachLabel = if (floorAttachButtonVisible(post.attachs)) floorAttachButtonLabel(post.attachs.size) else null,
            onOpenAttachments = { showAttachDialog = true },
            onShowSource = { showSource = true },
        )

        // 7.9 作者签名：设置开启且签名非空时显示在楼层正文下方（BBCode 渲染）
        if (showSignature) {
            FloorSignature(signature = user?.signature.orEmpty())
        }

        // 7.12 操作记录：官方渲染在楼中楼上方；被撤销的记录置灰划线并标「（已撤销）」
        if (alterInfo.logs.isNotEmpty()) {
            AlterLogBlock(logs = alterInfo.logs)
        }

        // 热评 / 评论：主楼默认展开并提示可折叠，普通楼层默认折叠；子项交互与一般楼层一致
        val defaultCommentExpanded = post.lou == 0
        if (post.hotReplies.isNotEmpty()) {
            CommentBlock(
                title = "热评 ${post.hotReplies.size}",
                items = post.hotReplies,
                meta = meta,
                bbContext = bbContext,
                extraBlockConfig = extraBlockConfig,
                officialBlockRules = officialBlockRules,
                officialBlockEnabled = officialBlockEnabled,
                actions = actions,
                defaultExpanded = defaultCommentExpanded,
                isHot = true,
                key = "hot-${post.pid}",
            )
        }
        if (post.comments.isNotEmpty()) {
            CommentBlock(
                title = "评论 ${post.comments.size}",
                items = post.comments,
                meta = meta,
                bbContext = bbContext,
                extraBlockConfig = extraBlockConfig,
                officialBlockRules = officialBlockRules,
                officialBlockEnabled = officialBlockEnabled,
                actions = actions,
                defaultExpanded = defaultCommentExpanded,
                isHot = false,
                key = "cm-${post.pid}",
            )
        }
    }
    }

    // 7.19 BBCode 源码弹窗（只读，可全选复制）
    if (showSource) {
        BbCodeSourceDialog(content = post.content, onDismiss = { showSource = false })
    }

    // 7.17 附件弹窗：复用本楼已有图片序列 / 文件打开回调
    if (showAttachDialog) {
        FloorAttachmentsDialog(
            attachs = post.attachs,
            attachBase = attachBase,
            onPreviewImage = { url ->
                val index = images.indexOf(url)
                viewerIndex = if (index >= 0) index else 0
            },
            onOpenFile = openFile,
            onDismiss = { showAttachDialog = false },
        )
    }

    // A15：全屏查看器放在楼层末尾，弹在对话框层，不参与列表测量
    viewerIndex?.let { index ->
        ImageViewerDialog(
            images = images,
            startIndex = index,
            onDismiss = { viewerIndex = null },
        )
    }

    // 6.13 / D7：相册查看器（独立序列，避免和本楼图集混在一起）
    albumImages?.let { gallery ->
        ImageViewerDialog(
            images = gallery,
            startIndex = 0,
            onDismiss = { albumImages = null },
        )
    }

    // 用户全部声望明细：解析原始 reputation 串并用缓存映射展示各声望种类
    if (showReputationDialog && showGroupAndReputation) {
        ReputationDetailDialog(
            username = username,
            reputation = rawReputation,
            names = reputationKindNames,
            onDismiss = { showReputationDialog = false },
            resolveUsername = resolveUsername,
            forumsByKind = { kind ->
                runCatching { ForumReputationStore.forumsOfKind(kind) }.getOrDefault(emptyList())
            },
            onOpenForum = onOpenForum,
        )
    }
}

/** 正文选区菜单自定义项 key（过滤默认「复制/全选」时按同一对象比较）。 */
private object SelectionMenuCopyKey
private object SelectionMenuQuoteKey
private object SelectionMenuDecodeKey

/**
 * 楼层与热评/评论共用的操作行回调集合。
 *
 * 热评/评论是楼中楼里的独立 [TopicPost]（带独立 pid），把同一套回调下传后，
 * 它们与一般楼层拥有相同的点赞点踩、回复/引用、查看、更多菜单与用户跳转能力。
 */
private class FloorActionCallbacks(
    val tid: Long,
    val fid: Long,
    val isFiltered: Boolean,
    val selfUid: Long?,
    val onOpenUser: (Long) -> Unit,
    val onRate: (Int, TopicPost) -> Unit,
    val onReply: (QuickReplyKind, TopicPost) -> Unit,
    val onFilterAuthor: (Long) -> Unit,
    val onFilterAnonymous: (Long) -> Unit,
    val onRevealAnonymous: (TopicPost) -> Unit,
    val onOpenUserTopics: (Long) -> Unit,
    val onOpenUserReplies: (Long) -> Unit,
    val onOpenForumTopics: (Long, Long) -> Unit,
    val onOpenForumDigest: (Long, Long) -> Unit,
    val onOpenForumReplies: (Long, Long) -> Unit,
    val onFavoriteFloor: (TopicPost) -> Unit,
    val onBookmarkFloor: (TopicPost) -> Unit,
    val onEditPost: (TopicPost) -> Unit,
    val onEditHistory: (TopicPost) -> Unit,
    val onReport: (TopicPost) -> Unit,
)

/**
 * 楼层操作行：赞 / 踩（真实写接口，toggle 语义，按响应增量更新计数）→ 附件 / 回复 / 引用 / 查看 → 更多。
 *
 * 一般楼层与主楼的热评/评论共用本组件；评论的「回复」按 web-vite 口径走贴条（[QuickReplyKind.COMMENT]）。
 */
@Composable
private fun FloorActionRow(
    post: TopicPost,
    username: String,
    isAnonymous: Boolean,
    replyKind: QuickReplyKind,
    actions: FloorActionCallbacks,
    attachLabel: String? = null,
    onOpenAttachments: (() -> Unit)? = null,
    bbCodeTitle: String = post.subject,
    onShowSource: () -> Unit,
) {
    var showActionMenu by remember(post.pid) { mutableStateOf(false) }
    var showUserMenu by remember(post.pid) { mutableStateOf(false) }
    val context = LocalContext.current
    val tid = post.tid.takeIf { it > 0L } ?: actions.tid
    val copy: (String) -> Unit = { text ->
        ShareLinks.copy(context, text, "已复制")
    }
    // 踩数为 0 时踩按钮只显示「踩」，合起来即「赞 {赞数} 踩」；踩数大于 0 显示「踩 {踩数}」。
    // 赞踩按钮与数字按赞数分色（阈值/色值对齐 web-vite `agreeType`）。
    val rateColor = floorRateColor(post.score)
    // 旧版「⋯」是 labelLarge 文本按钮，48dp 最小点击区把整行撑高留白，这里统一 28dp 行高。
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 28.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "赞",
            style = MaterialTheme.typography.labelSmall,
            color = rateColor,
            modifier = Modifier
                .clickable { actions.onRate(1, post) }
                .padding(vertical = 4.dp),
        )
        // 赞数单独居中放在「赞」「踩」之间：左右同宽内边距 + 垂直居中对齐，避免数字偏到「赞」一侧
        Text(
            text = floorAgreeCount(post.score).toString(),
            style = MaterialTheme.typography.labelSmall,
            color = rateColor,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
        )
        Text(
            text = floorDisagreeLabel(post.score2),
            style = MaterialTheme.typography.labelSmall,
            color = rateColor,
            modifier = Modifier
                .clickable { actions.onRate(-1, post) }
                .padding(vertical = 4.dp),
        )
        Spacer(Modifier.weight(1f))
        if (attachLabel != null && onOpenAttachments != null) {
            FloorActionLabel(attachLabel, onClick = onOpenAttachments)
        }
        FloorActionLabel("回复") { actions.onReply(replyKind, post) }
        FloorActionLabel("引用") { actions.onReply(QuickReplyKind.QUOTE, post) }
        // 引用右侧「查看」：对齐 web-vite `title="只看与查询发言"` 的用户下拉
        // 只看视角下匿名楼没有可用项，与 web-vite 一致隐藏整个入口
        if (!(actions.isFiltered && isAnonymous)) {
            Box {
                FloorActionLabel("查看") { showUserMenu = true }
                DropdownMenu(expanded = showUserMenu, onDismissRequest = { showUserMenu = false }) {
                    if (!actions.isFiltered) {
                        if (!isAnonymous) {
                            DropdownMenuItem(
                                text = { Text("只看") },
                                enabled = post.authorid > 0,
                                onClick = {
                                    showUserMenu = false
                                    actions.onFilterAuthor(post.authorid)
                                },
                            )
                        } else if (post.pid > 0L) {
                            DropdownMenuItem(
                                text = { Text("只看(匿名)") },
                                onClick = {
                                    showUserMenu = false
                                    actions.onFilterAnonymous(post.pid)
                                },
                            )
                        }
                    }
                    if (isAnonymous) {
                        DropdownMenuItem(
                            text = { Text("识破匿名") },
                            onClick = {
                                showUserMenu = false
                                actions.onRevealAnonymous(post)
                            },
                        )
                    }
                    if (!isAnonymous) {
                        DropdownMenuItem(
                            text = { Text("用户主题") },
                            enabled = post.authorid > 0,
                            onClick = {
                                showUserMenu = false
                                actions.onOpenUserTopics(post.authorid)
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("用户回复") },
                            enabled = post.authorid > 0,
                            onClick = {
                                showUserMenu = false
                                actions.onOpenUserReplies(post.authorid)
                            },
                        )
                        if (actions.fid != 0L) {
                            DropdownMenuItem(
                                text = { Text("本版主题") },
                                enabled = post.authorid > 0,
                                onClick = {
                                    showUserMenu = false
                                    actions.onOpenForumTopics(post.authorid, actions.fid)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("本版精华") },
                                enabled = post.authorid > 0,
                                onClick = {
                                    showUserMenu = false
                                    actions.onOpenForumDigest(post.authorid, actions.fid)
                                },
                            )
                            if (forumReplyEnabled(post.authorid, actions.fid)) {
                                DropdownMenuItem(
                                    text = { Text("本版回复") },
                                    onClick = {
                                        showUserMenu = false
                                        actions.onOpenForumReplies(post.authorid, actions.fid)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
        Box {
            // 不用 IconButton：它强制 48dp 最小交互区，会重新把行撑高
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clickable { showActionMenu = true },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = NgaIcons.MoreVert,
                    contentDescription = "楼层更多",
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            DropdownMenu(expanded = showActionMenu, onDismissRequest = { showActionMenu = false }) {
                // 复制组：复制楼层链接 / 复制 BBCode；系统分享入口已移除。
                DropdownMenuItem(
                    text = { Text("复制楼层链接") },
                    onClick = {
                        showActionMenu = false
                        copy(ShareLinks.floorLink(post.pid, tid))
                    },
                )
                DropdownMenuItem(
                    text = { Text("复制 BBCode") },
                    onClick = {
                        showActionMenu = false
                        copy(ShareLinks.floorBbCode(tid, post.pid, post.authorid, username, bbCodeTitle))
                    },
                )
                // 7.19 BBCode 源码（只读弹窗；`content` 本身就是 BBCode 原文）
                DropdownMenuItem(
                    text = { Text("查看 BBCode 源码") },
                    onClick = {
                        showActionMenu = false
                        onShowSource()
                    },
                )
                // 主楼是「收藏本帖」（pid=0 → 整帖收藏），同样是合法操作，不该跟着 pid 一起禁掉
                DropdownMenuItem(
                    text = { Text(if (post.pid > 0) "收藏本楼" else "收藏本帖") },
                    onClick = {
                        showActionMenu = false
                        actions.onFavoriteFloor(post)
                    },
                )
                // A02 / B4.2 加入楼层书签：只写本地表，不碰服务端
                DropdownMenuItem(
                    text = { Text(if (post.pid > 0) "书签本楼" else "书签本帖") },
                    onClick = {
                        showActionMenu = false
                        actions.onBookmarkFloor(post)
                    },
                )
                // 需求 6：评论（贴条）从操作行收进更多菜单；主楼同样合法——主楼 pid 在本模型里
                // 是 0（`__T` 不带 pid），走主题维度（tid + pid=0），由服务端按主题贴条处理。
                DropdownMenuItem(
                    text = { Text("评论") },
                    onClick = {
                        showActionMenu = false
                        actions.onReply(QuickReplyKind.COMMENT, post)
                    },
                )
                // 12.3 编辑：只在自己的楼层上出现（主楼与回复都可编辑，改的是 tid+pid 定位的那一层）
                if (actions.selfUid != null && actions.selfUid == post.authorid) {
                    DropdownMenuItem(
                        text = { Text(if (post.pid > 0) "编辑" else "编辑主题") },
                        onClick = {
                            showActionMenu = false
                            actions.onEditPost(post)
                        },
                    )
                }
                // 5.12 编辑历史 / 5.13 举报（都是「按 pid 定位单楼」的接口）
                DropdownMenuItem(
                    text = { Text("编辑历史") },
                    onClick = {
                        showActionMenu = false
                        actions.onEditHistory(post)
                    },
                )
                DropdownMenuItem(
                    text = { Text("举报") },
                    onClick = {
                        showActionMenu = false
                        actions.onReport(post)
                    },
                )
            }
        }
    }
}

/**
 * 7.19 BBCode 源码弹窗（只读）。
 *
 * `content` 本身就是 BBCode 原文，唯一要还原的是换行：服务端用 HTML 空标签 `<br/>`
 * 而不是 `[br]`（`TopicReadApi.md` §5）。其余字符一律照旧，方便直接复制去发帖框。
 */
@Composable
private fun BbCodeSourceDialog(content: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val source = remember(content) { bbCodeSourceOf(content) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("BBCode 源码") },
        text = {
            SelectionContainer {
                Text(
                    text = source.ifBlank { "（本楼没有正文）" },
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
        dismissButton = {
            TextButton(
                onClick = {
                    val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                    clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("NGA-Next", source))
                    android.widget.Toast.makeText(context, "已复制", android.widget.Toast.LENGTH_SHORT).show()
                    onDismiss()
                },
            ) { Text("复制") }
        },
    )
}

/**
 * 源码弹窗显示用：`<br/>` → 换行（正文换行由服务端用 HTML 空标签给）、`&nbsp;` → 空格，
 * 其余 HTML 实体（`&amp;` / `&lt;` / `&#NNN;` / `&#xNN;`）再统一走库内 `decodeHtmlEntities` 还原，
 * 避免「源码」弹窗里看到 `&amp;quot;` 这类残留（12.12）。
 */
internal fun bbCodeSourceOf(content: String): String =
    decodeHtmlEntities(
        content
            .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
            .replace("&nbsp;", " ")
    )

/**
 * 楼中楼 / 热评区块。
 *
 * 数据来自楼层的 `comment` / `hotreply`（数字键对象，已在 API 层归一成列表）。
 * 子项没有独立楼层号（`lou` 恒 0），但带独立 pid，标题/时间/正文外复用 [FloorActionRow]，
 * 与一般楼层一样支持点赞点踩、回复/引用、查看、更多菜单与用户跳转；正文走完整 AST 渲染
 * [BbCodeContent]（与主楼正文同口径，支持图片 / 块级 / 链接 / `[pid]` + 按钮）。
 *
 * 主楼（`lou == 0`）的区块默认展开，标题明确提示可折叠；普通楼层默认折叠。
 */
@Composable
private fun CommentBlock(
    title: String,
    items: List<TopicPost>,
    meta: TopicReadUiState,
    bbContext: BbCodeContext,
    extraBlockConfig: ExtraBlockConfig = ExtraBlockConfig(),
    officialBlockRules: OfficialBlockRules = OfficialBlockRules.EMPTY,
    officialBlockEnabled: Boolean = true,
    actions: FloorActionCallbacks,
    defaultExpanded: Boolean,
    isHot: Boolean,
    key: String,
) {
    var expanded by remember(key, defaultExpanded) { mutableStateOf(defaultExpanded) }

    Column(modifier = Modifier.fillMaxWidth()) {
        TextButton(
            onClick = { expanded = !expanded },
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 0.dp, vertical = 0.dp),
        ) {
            Text(
                text = if (expanded) "$title · 点击收起" else "$title · 点击展开",
                style = MaterialTheme.typography.labelMedium,
            )
        }
        if (expanded) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
// 斑马色：楼中楼里奇数条铺一层底色（2026-12-15 用户口径：回复列表斑马色缺失）
                    items.forEachIndexed { index, comment ->
                        CommentRow(
                            comment = comment,
                            meta = meta,
                            bbContext = bbContext,
                            extraBlockConfig = extraBlockConfig,
                            officialBlockRules = officialBlockRules,
                            officialBlockEnabled = officialBlockEnabled,
                            actions = actions,
                            isHot = isHot,
                            zebra = index % 2 == 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CommentRow(
    comment: TopicPost,
    meta: TopicReadUiState,
    bbContext: BbCodeContext,
    extraBlockConfig: ExtraBlockConfig = ExtraBlockConfig(),
    officialBlockRules: OfficialBlockRules = OfficialBlockRules.EMPTY,
    officialBlockEnabled: Boolean = true,
    actions: FloorActionCallbacks,
    isHot: Boolean = false,
    zebra: Boolean = false,
) {
    val user = meta.users[comment.authorid]
    val name = floorAuthorName(comment.authorid, user?.username)
    val status = user?.let { accountStatusOf(it.accountBits) }
    val isAnonymous = comment.authorid < 0L
    // 三套数据合并判定：额外屏蔽 / 官方屏蔽（作者 + 评论正文关键词）；不带整帖标题，避免标题关键词
    // 误伤所有楼中楼（只取评论自带 subject，通常为空）。
    val blockedDecision = remember(comment.authorid, comment.content, comment.subject, name, extraBlockConfig, officialBlockRules, officialBlockEnabled) {
        DisplayBlockResolver.resolveReply(
            content = comment.content,
            subject = comment.subject.takeIf { it.isNotBlank() },
            authorUid = comment.authorid.takeIf { it > 0L },
            authorName = name.takeIf { comment.authorid > 0L },
            official = officialBlockRules,
            officialEnabled = officialBlockEnabled,
            extra = extraBlockConfig,
        )
    }
    var blockedExpanded by remember(comment.pid) { mutableStateOf(false) }
    // 楼中楼命中屏蔽时同样折叠整条评论，而不是只替换正文、保留作者行与操作行。
    if (blockedDecision != null && !blockedExpanded) {
        BlockedReplyNotice(
            decision = blockedDecision,
            onExpand = { blockedExpanded = true },
            modifier = Modifier.fillMaxWidth(),
        )
        return
    }
    val attachBase = LocalAttachBase.current
    val context = LocalContext.current
    val tid = comment.tid.takeIf { it > 0L } ?: actions.tid
    var showSource by remember(comment.pid) { mutableStateOf(false) }
    var showAttachDialog by remember(comment.pid) { mutableStateOf(false) }
    var viewerIndex by remember(comment.pid) { mutableStateOf<Int?>(null) }
    val attachImages = remember(comment.attachs, attachBase) {
        comment.attachs.filter { it.isImage }.mapNotNull { NgaImageUrl.direct(it.source, attachBase) }
    }
    val openFile: (String) -> Unit = { url ->
        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
        val opened = runCatching { context.startActivity(intent) }.isSuccess
        if (!opened) {
            android.widget.Toast.makeText(context, "没有可打开该附件的应用", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    val commentContext = bbContext.copy(
        attaches = comment.attachs,
        authorId = comment.authorid,
        topicId = tid,
        postId = comment.pid,
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (zebra) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.9f) else Color.Transparent,
            )
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .clickable(enabled = comment.authorid > 0L) {
                            actions.onOpenUser(comment.authorid)
                        },
                )
                status?.let {
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "[${it.label}]",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (it.nuked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary,
                        maxLines = 1,
                    )
                }
                if (comment.commentToId > 0L) {
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "回复 ${comment.commentToId}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            if (isHot) {
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "跳转",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clickable { bbContext.onOpenFloor?.invoke(comment.pid, null) }
                        .padding(horizontal = 4.dp),
                )
            }
            Spacer(Modifier.width(4.dp))
            Text(
                text = formatDate(comment.postdate),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // 热评/评论子项同样按 type 状态位展示（与主楼及 web-vite 同口径）
        if (comment.statusBadges.isNotEmpty()) {
            FloorStatusBadges(comment.statusBadges)
        }
        // 楼中楼开头是官方客户端塞的「Reply to … Post by …（时间）」模板，作者/时间已在头部，
        // 直接剥掉（对齐 web-vite `stripReplyTo`）；正文与主楼同一套 AST 渲染
        val markdownCompat = markdownCompatEnabled()
        val ast = remember(comment.content, markdownCompat) {
            parseBbCode(
                ReplyTemplate.normalize(comment.content, stripReplyTo = true),
                markdownCompat,
            ).children
        }
        // 评论里的折叠框同样按评论持有状态（跳转返回不复位）
        CompositionLocalProvider(
            LocalBbCodeCollapseStates provides rememberCollapseExpandedStates("comment-${comment.pid}"),
        ) {
            BbCodeContent(nodes = ast, context = commentContext)
        }
        FloorActionRow(
            post = comment,
            username = name,
            isAnonymous = isAnonymous,
            replyKind = QuickReplyKind.COMMENT,
            actions = actions,
            attachLabel = if (floorAttachButtonVisible(comment.attachs)) floorAttachButtonLabel(comment.attachs.size) else null,
            onOpenAttachments = { showAttachDialog = true },
            bbCodeTitle = comment.subject.ifBlank { meta.title },
            onShowSource = { showSource = true },
        )
    }
    if (showSource) {
        BbCodeSourceDialog(content = comment.content, onDismiss = { showSource = false })
    }
    if (showAttachDialog) {
        FloorAttachmentsDialog(
            attachs = comment.attachs,
            attachBase = attachBase,
            onPreviewImage = { url ->
                val index = attachImages.indexOf(url)
                viewerIndex = if (index >= 0) index else 0
            },
            onOpenFile = openFile,
            onDismiss = { showAttachDialog = false },
        )
    }
    viewerIndex?.let { index ->
        ImageViewerDialog(
            images = attachImages,
            startIndex = index,
            onDismiss = { viewerIndex = null },
        )
    }
}

/**
 * 楼层 type 状态位徽章（`锁定/隐藏/审核/审核未通过/编辑/不提示/举报/合集入口/版面入口`）。
 * 展示形式与主题列表一致：方括号 + 按 kind 着色。
 */
@Composable
private fun FloorStatusBadges(
    badges: List<TypeBadge>,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        badges.forEach { badge ->
            Text(
                text = "[${badge.label}]",
                style = MaterialTheme.typography.labelSmall,
                color = when (badge.kind) {
                    "warn" -> MaterialTheme.colorScheme.error
                    "info" -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
            )
        }
    }
}

/** 徽章行（旧 App `rv_medal`）：18dp 小图标横排，长按不做提示，`contentDescription` 带名称。 */
@Composable
private fun MedalRow(medals: List<MedalInfo>) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(top = 2.dp),
    ) {
        medals.forEach { medal ->
            val url = remember(medal.icon) { NgaImageUrl.direct(MedalIconBase + medal.icon) }
            if (url != null) {
                AsyncImage(
                    model = url,
                    contentDescription = medal.name.ifBlank { medal.description },
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/**
 * 徽章图标基址。
 *
 * web-vite 用 `img4.nga.178.com`（它走站内 nginx 代理，域名无所谓）；客户端直连实测
 * `img4.nga.178.com` 连不上（curl 000），而 `img4.nga.cn/ngabbs/medal/260.gif` 返回
 * `200 image/gif`，所以这里固定用 `img4.nga.cn`。
 */
private const val MedalIconBase = "https://img4.nga.cn/ngabbs/medal/"

/** 楼层号：主楼固定「楼主」，其余 `N楼`（旧 App 的 `floorNumber` 是主题内绝对楼层）。 */
private fun formatFloor(lou: Int): String = if (lou == 0) "楼主" else "${lou}楼"

/**
 * 楼层操作行里的紧凑文字按钮（附件 / 回复 / 引用；评论已收进更多菜单）。
 *
 * 刻意不用 Material `TextButton`：它自带 48dp 最小高度与横向内容内边距，
 * 会把整行撑高、在楼层底部留出一大片空白（2026-12-15 用户反馈的「三个点按钮过高」同源问题）。
 * 这里用 `clickable + padding` 自绘，行高由宿主的 `heightIn(min = 28.dp)` 统一约束。
 */
@Composable
private fun FloorActionLabel(
    text: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = if (enabled) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
        },
        maxLines = 1,
        modifier = Modifier
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 4.dp),
    )
}

/** 赞踩分色（对齐 web-vite `el-tag` 的 info / primary / success / warning / danger 色值）。 */
private fun floorRateColor(score: Int): Color = when (floorRateTone(score)) {
    FloorRateTone.INFO -> Color(0xFF909399)
    FloorRateTone.PRIMARY -> Color(0xFF409EFF)
    FloorRateTone.SUCCESS -> Color(0xFF67C23A)
    FloorRateTone.WARNING -> Color(0xFFE6A23C)
    FloorRateTone.DANGER -> Color(0xFFF56C6C)
}

/** 威望是 `rvrc / 10`，一位小数（旧 App 同口径）。 */
private fun formatPrestige(value: Double): String = String.format(java.util.Locale.US, "%.1f", value)

/**
 * `from_client` 的可读化交给 [FromClient]（7.10）：
 * `"8 小米 90964"` → `安卓(小米)v9.9.64`、`"7 iPhone,13 15.3"` → `苹果(iPhone)v15.3`、
 * 未映射的 `"101 /"` → null（不显示，比原样打编号可读）。
 */
private fun clientText(raw: String?): String? = FromClient.format(raw)

private val DATE_FMT = DateTimeFormatter.ofPattern("MM-dd HH:mm")
private val DATE_FMT_FULL = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
private val FLOOR_TIME_FMT = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss")
private val FLOOR_TIME_FMT_FULL = DateTimeFormatter.ofPattern("yy-MM-dd HH:mm:ss")

private fun formatDate(epochSeconds: Long): String {
    if (epochSeconds <= 0) return ""
    val time = Instant.ofEpochSecond(epochSeconds).atZone(ZoneId.systemDefault())
    val now = Instant.now().atZone(ZoneId.systemDefault())
    return if (time.year == now.year) time.format(DATE_FMT) else time.format(DATE_FMT_FULL)
}

/** 楼层右下角发布时间与最后编辑时间：精确到秒；跨年时年份只保留后两位（yy）。 */
internal fun formatFloorTime(epochSeconds: Long, now: ZonedDateTime = ZonedDateTime.now()): String {
    if (epochSeconds <= 0) return ""
    val time = Instant.ofEpochSecond(epochSeconds).atZone(now.zone)
    return if (time.year == now.year) time.format(FLOOR_TIME_FMT) else time.format(FLOOR_TIME_FMT_FULL)
}

/**
 * 16.9 宽屏双栏右栏：本页楼层速览目录。
 *
 * 条目由当前页 posts 构建（楼层号 + 作者 + 两行摘要），点击复用本页既有的 `openFloor`：
 * 本页内滚动定位，不在本页仍走原来的 pid 讨论路由兜底；不新造跳转接口。
 */
@Composable
private fun TopicReadFloorRail(
    posts: List<TopicPost>,
    users: Map<Long, NgaUser>,
    onOpenFloor: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(modifier = modifier.fillMaxSize()) {
        item {
            Text(
                text = "本页楼层速览",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, top = 10.dp, bottom = 4.dp),
            )
        }
        if (posts.isEmpty()) {
            item {
                Text(
                    text = "本页没有可速览的楼层",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        } else {
            items(posts, key = { post -> post.pid.takeIf { p -> p != 0L } ?: post.lou.toLong() }) { post ->
                val preview = remember(post.content) {
                    BbCodeLite.render(post.content).text.trim().ifBlank { "（本楼没有正文）" }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenFloor(post.pid) }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = formatFloor(post.lou),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = users[post.authorid]?.username?.takeIf { it.isNotBlank() }
                                    ?: "UID:${post.authorid}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = preview,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            }
        }
    }
}
