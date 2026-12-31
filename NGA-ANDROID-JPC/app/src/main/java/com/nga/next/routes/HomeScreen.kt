package com.nga.next.routes

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.mmkv.SettingsStore
import com.nga.next.ui.settings.GithubRelease
import com.nga.next.ui.settings.ProxyConfigScreen
import com.nga.next.ui.settings.checkOnStartup
import com.nga.next.ui.account.LoginWebViewScreen
import com.nga.next.viewmodel.AccountViewModel
import com.nga.next.ui.bbcode.NgaRoute
import com.nga.next.ui.bbcode.SelectedQuote
import com.nga.next.ui.floor.floorLocationFailureText
import com.nga.next.ui.components.MainTab
import com.nga.next.ui.components.NgaBottomBar
import com.nga.next.viewmodel.QuickReplyKind
import com.nga.next.viewmodel.TopicHistoryViewModel
import com.nga.next.viewmodel.TopicReadFilter
import com.nga.next.viewmodel.UserPostTab
import com.nga.next.viewmodel.AnonymousRevealViewModel
import com.nga.next.viewmodel.ProfileAnalysisViewModel
import com.nga.next.viewmodel.RevealCandidateInput
import com.nga.next.data.ProfileExportFormat
import com.nga.next.data.ProfileExport
import com.nga.next.data.ProfileReportData
import com.nga.next.data.ProfileExportWriter
import com.nga.next.data.DefaultSearchRepository
import com.nga.next.data.defaultProfileFetcher
import com.nga.webapi.api.SearchApi
import com.nga.webapi.model.SubForum
import androidx.compose.runtime.rememberCoroutineScope
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import kotlinx.coroutines.launch

/**
 * 应用根：底部三个 tab（我的 / 社区 / 设置）+ 二级页（主题正文 / 版面列表 / 用户中心…），用状态切换。
 *
 * **结构基准是 nga-kot（`activity_main.xml` + `MainActivity`）**，不是 web-vite：
 * - 外层 `Toolbar + ViewPager2(setUserInputEnabled=false) + BottomNavigationView`，三个 tab 顺序 我的 / 社区 / 设置，
 *   默认停「社区」（`index = 1`）；
 * - 三个 tab 各自是**多页 TabLayout 容器**（我的：签到/任务/关注…；社区：收藏版面/版面分组；设置：全局配置/账号管理/…）；
 * - 二级页（主题正文/版面列表/用户中心/提醒/私信）不再属于任何 tab，进二级页即收起底栏——与旧 App 一个 Activity 一屏一致。
 *
 * 首页版面索引用 D21 的真实接口（`nuke.php?__lib=nga_index&__act=get_all_forums`）。
 *
 * M1 后续换成 navigation3 的 `NavDisplay`，把这些路由变成真正的目的地并支持深链
 * （`nga://topic/<tid>`、`nga://forum/<fid>`）。
 */
@Composable
fun NgaAppRoot(
    container: AppContainer,
    /** A14 深链：MainActivity 解析后的待处理目标；消费后置 null。默认空状态便于测试/预览。 */
    pendingDeepLink: androidx.compose.runtime.MutableState<com.nga.next.app.DeepLinkTarget?> =
        remember { mutableStateOf(null) },
) {
    var screen by remember { mutableStateOf<Screen>(Screen.Home) }
    // 正文页入口序号：每次「重新点进一篇主题」（列表 / 搜索 / 收藏 / 历史 / 站内链接）自增一次。
    // 正文 VM 在外层 ViewModelStore 里按 tid 常驻，光看 tid 区分不了「从二级页返回重挂」和「重新点进来」；
    // 序号随 Screen.TopicRead 存进来源链（二级页返回时原样带回），VM 才能只在重新点进来时
    // 按入口参数（行为-点按主题时 / 主题历史 / 指定页）重新定位。见 TopicReadViewModel.open。
    // 必须 rememberSaveable：routeKey 与 SaveableStateHolder 里保存的滚动状态都跨 Activity 重建
    // 存活，如果序号归零，重建后第一次进入同一版面就会复用上次的旧 key（滚到哪恢复哪）。
    var topicReadEntrySeq by rememberSaveable { mutableStateOf(0L) }
    // 版面列表入口序号：每次「重新进入版面」自增一次；同一版面返回重挂时原样带回，
    // 列表 VM 才能区分「二级页返回保留页码」与「退出后再进回到第 1 页」。
    // 同样必须 rememberSaveable：remember 会在 Activity 重建（系统回收恢复 / 未声明在
    // configChanges 里的配置变化）后归零，新分配的 entryId 与 SaveableStateHolder 恢复出来的
    // 旧 routeKey 撞车，从收藏版面页进入版面时直接停在旧滚动位置（实测停在第一页底部）。
    var topicListEntrySeq by rememberSaveable { mutableStateOf(0L) }
    // 私信详情入口序号：从提醒「查看私信」每次进入都自增，保证 routeKey 唯一。
    // 否则同一会话（尤其所有系统私信共用的系统会话 mid）返回提醒页后再点，
    // SaveableStateHolder 会恢复上次退回后保存的「私信列表」内部视图状态，而不是直达详情。
    var messageThreadEntrySeq by rememberSaveable { mutableStateOf(0L) }
    fun enterMessageThread(mid: Long, from: Screen): Screen.Messages {
        messageThreadEntrySeq += 1
        return Screen.Messages(from = from, mid = mid, entryId = messageThreadEntrySeq)
    }
    fun enterTopicList(
        fid: Long,
        stid: Long? = null,
        from: Screen,
        titleHint: String? = null,
        digest: Boolean = false,
    ): Screen.TopicList {
        topicListEntrySeq += 1
        return Screen.TopicList(
            fid = fid,
            stid = stid,
            from = from,
            titleHint = titleHint,
            digest = digest,
            entryId = topicListEntrySeq,
        )
    }
    // 正文页返回刷新令牌：编辑楼层保存成功回到正文时递增，触发当前页 force 重拉
    var topicRefreshSeq by remember { mutableStateOf(0L) }
    /** 回到来源正文页并刷新；来源不是正文页时原样返回。 */
    fun backToTopicReadFresh(from: Screen): Screen =
        if (from is Screen.TopicRead) {
            topicRefreshSeq += 1
            from.copy(refreshId = topicRefreshSeq)
        } else from
    // 搜索入口请求序号：同一路由 key 下 SearchScreen 的 tab 会被 rememberSaveable 恢复，
    // 每次重新点搜索/找人时递增，让 SearchScreen 按本次入口标签（搜贴 / 搜人）重置。
    var searchRequestId by rememberSaveable { mutableStateOf(0L) }
    fun newSearch(
        from: Screen,
        tab: Int = 0,
        scopeFid: Long = 0L,
        scopeStid: Long? = null,
        scopeName: String? = null,
        subForums: List<SubForum> = emptyList(),
    ): Screen.Search {
        searchRequestId += 1
        return Screen.Search(
            from = from,
            initialTab = tab,
            requestId = searchRequestId,
            scopeFid = scopeFid,
            scopeStid = scopeStid,
            scopeName = scopeName,
            subForums = subForums,
        )
    }
    fun enterTopicRead(
        tid: Long,
        from: Screen,
        page: Int? = null,
        floor: Int? = null,
        pid: Long? = null,
        title: String? = null,
        filter: TopicReadFilter = TopicReadFilter.ALL,
        filterAuthorId: Long = 0L,
        filterAnonPid: Long = 0L,
    ): Screen.TopicRead {
        topicReadEntrySeq += 1
        return Screen.TopicRead(
            tid = tid,
            from = from,
            page = page,
            floor = floor,
            pid = pid,
            title = title,
            entryId = topicReadEntrySeq,
            filter = filter,
            filterAuthorId = filterAuthorId,
            filterAnonPid = filterAnonPid,
        )
    }
    // 「我的」当前 tab 由根持有：该页离开组合即销毁，页内 remember 的页号活不过一次跳转，
    // 提升到根上再回填才不会「点入口 → 返回 → tab 被重置」（2026-12-15 用户口径）
    var meTabIndex by rememberSaveable { mutableStateOf(0) }
    // 回复历史当前 tab 同样由根持有：进入任务日志等子路由再返回时保留激活分页。
    var replyHistoryTabIndex by rememberSaveable { mutableStateOf(0) }
    // A21 画像导出：根级协程作用域（写文件 + Toast 提示落盘路径）
    val appScope = rememberCoroutineScope()

    // 路由保活宿主：裸 `when` 换屏会把上一屏整棵子树移出 composition，remember/rememberSaveable
    // 随组合一起销毁（LazyListState 回顶、页码观感丢失）。这里按路由 key 用 SaveableStateHolder
    // 在摘树时存下 saveable 状态、重新挂载时恢复；ViewModel 仍由 Activity 级 ViewModelStore 持有。
    val saveableHolder = rememberSaveableStateHolder()

    // 当前账号：底部「我的」要分辨「这是自己的用户中心」还是别人的（后者不算 tab 根页）
    val selfUid by container.accountRepository.activeUid
        .collectAsState(initial = container.accountRepository.cachedUid)

    // B1.8 剪贴板里的 NGA 链接：进首屏读**一次**，命中就在顶部出一条可关闭的提示条。
    // 被动口径（用户 2026-12-15）：不自动跳、不轮询、不在后台读；同一条文本只提示一次。
    val clipboardContext = LocalContext.current
    var clipboardRoute by remember { mutableStateOf<NgaRoute?>(null) }
    // 读的时机挂在 **窗口拿到焦点** 的那一刻，不是首次组合、也不是 ON_RESUME：
    // Android 10+ 只允许持有输入焦点的前台窗口读剪贴板，`primaryClip` 在无焦点时直接返回 null
    // （2026-12-15 模拟器 SDK 36 冷启动、真机 SDK 37 冷启动 + 回前台都实测读不到）。
    // resume 早于 focus 不稳定，所以直接听 View 的 window focus；同一条文本靠 ClipboardPromptMemory
    // 只提示一次，仍不轮询、不在后台读。
    val clipboardView = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(clipboardView) {
        val listener = android.view.ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
            if (!hasFocus) return@OnWindowFocusChangeListener
            val cm = clipboardContext.getSystemService(android.content.ClipboardManager::class.java)
            val text = readClipboardText(cm, clipboardContext)
            if (ClipboardPromptMemory.shouldPrompt(text)) {
                val route = routeFromClipboardText(text)
                if (route != null) {
                    clipboardRoute = route
                    ClipboardPromptMemory.lastHandled = text?.trim()
                }
            }
        }
        clipboardView.viewTreeObserver.addOnWindowFocusChangeListener(listener)
        onDispose { clipboardView.viewTreeObserver.removeOnWindowFocusChangeListener(listener) }
    }

    // 站内路由统一入口：`read.php?pid=` 不带 tid 时先用 readReplyByPid 反查所属主题，
    // 再按 tid + pid 打开正文并定位楼层。
    fun openNgaRoute(route: NgaRoute) {
        when (route) {
            is NgaRoute.Topic -> screen = enterTopicRead(route.tid, Screen.Home, pid = route.pid)
            is NgaRoute.Forum -> screen = enterTopicList(route.fid, route.stid, from = Screen.Home)
            is NgaRoute.User -> screen = Screen.User(route.uid, Screen.Home)
            is NgaRoute.Floor -> appScope.launch {
                val tid = runCatching {
                    val page = container.topicReadApi.readReplyByPid(route.pid)
                    val post = page.posts.firstOrNull { it.pid == route.pid } ?: page.posts.firstOrNull()
                    post?.tid?.takeIf { it > 0L } ?: page.header?.tid?.takeIf { it > 0L }
                }.getOrNull()
                if (tid != null && tid > 0L) {
                    screen = enterTopicRead(tid, Screen.Home, pid = route.pid)
                } else {
                    val reason = runCatching {
                        container.replyDiagnosisApi.explain(route.pid)
                    }.getOrNull()
                    Toast.makeText(
                        clipboardContext,
                        floorLocationFailureText(reason),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    // 系统返回键：二级页先回上一级，只在 tab 根页才交给系统退出。
    // 之前没有任何 BackHandler，二级页按 BACK 直接把 Activity 结束掉（真机踩过两次）。
    val parent = screen.parent()
    BackHandler(enabled = parent != null) { parent?.let { screen = it } }

    // A14 深链消费：MainActivity 解析后放入 pendingDeepLink，这里一次性落到站内路由。
    // read.php?tid= → 正文（带 page/pid）；thread.php?fid= → 版面列表（带 stid 则进合集）。
    val deepLinkTarget = pendingDeepLink.value
    LaunchedEffect(deepLinkTarget) {
        val target = deepLinkTarget ?: return@LaunchedEffect
        screen = when (target) {
            is com.nga.next.app.DeepLinkTarget.Topic ->
                enterTopicRead(target.tid, Screen.Home, page = target.page, pid = target.pid)
            is com.nga.next.app.DeepLinkTarget.Forum ->
                enterTopicList(target.fid, target.stid, from = Screen.Home)
            is com.nga.next.app.DeepLinkTarget.Notices ->
                Screen.Notices(Screen.Home)
            is com.nga.next.app.DeepLinkTarget.ReplyHistory ->
                Screen.ReplyHistory(Screen.Home)
        }
        pendingDeepLink.value = null
    }

    // B1.9 启动检查新版本：冷启动**只查一次**，且距上次检查 ≥24h 才发请求。
    // 口径：只 GET `releases/latest`，失败静默（不 toast、不重试），不做下载/安装；
    // 命中新版本才弹一次提示，用户点「查看」进设置 → 版本升级分页。
    var pendingRelease by remember { mutableStateOf<GithubRelease?>(null) }
    LaunchedEffect(Unit) {
        if (!SettingsStore.checkReleaseOnStartup) return@LaunchedEffect
        val now = System.currentTimeMillis()
        val last = SettingsStore.lastReleaseCheckAt
        if (last > 0 && now - last < RELEASE_CHECK_INTERVAL_MS) return@LaunchedEffect
        // 先记时刻再请求：断网/超时也算「查过了」，避免每次冷启动都白等 30s 超时
        SettingsStore.lastReleaseCheckAt = now
        val proxies = container.githubProxyRepository.all()
        pendingRelease = checkOnStartup(
            client = container.clients.thirdParty,
            currentVersion = com.nga.next.BuildConfig.VERSION_NAME,
            proxies = proxies,
            selectedProxyPrefix = SettingsStore.githubProxyPrefix,
        )
    }

    val tab = screen.tab()

    Scaffold(
        bottomBar = {
            if (tab != null) {
                NgaBottomBar(
                    selected = tab,
                    onSelect = { target ->
                        // 三个 tab 都是根页，互相切换不需要登录态：未登录进「我的」由页面自己给「去登录」，
                        // 不再像 15.5 那样点一下就跳账号页——旧 App 也是进页面后再提示。
                        screen = when (target) {
                            MainTab.Me -> Screen.Me
                            MainTab.Community -> Screen.Home
                            MainTab.Settings -> Screen.Settings()
                        }
                    },
                )
            }
        },
        // 这里是「容器」不是「页面」：状态栏/导航栏交给里面每个页面自己的 Scaffold 处理。
        // 用默认值会把状态栏高度先垫一层，里面的 TopAppBar 再垫一次 → 顶栏上方多出一条空白。
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { padding ->
        // 底栏已经盖住导航栏区域，把它占掉的高度标记为「已消费」，避免内层再补一次底部留白
        Box(modifier = Modifier.padding(padding).consumeWindowInsets(padding)) {
            // 统一路由转场：push 新页自右向左滑入，pop 当前页自左向右滑出返回上一页；
            // 放在 SaveableStateProvider 外层，转场期间两页各用独立 routeKey 保存状态，列表滚动位置不丢。
            AnimatedContent(
                targetState = screen,
                transitionSpec = {
                    val direction = routeDirection(
                        initialKey = initialState.routeKey(),
                        targetKey = targetState.routeKey(),
                        initialDepth = initialState.depth(),
                        targetDepth = targetState.depth(),
                    )
                    when (direction) {
                        RouteDirection.PUSH -> (
                            slideInHorizontally(tween(280)) { fullWidth -> fullWidth } +
                                fadeIn(tween(180))
                            ) togetherWith (
                            slideOutHorizontally(tween(280)) { fullWidth -> -fullWidth / 4 } +
                                fadeOut(tween(180))
                            )
                        RouteDirection.POP -> (
                            slideInHorizontally(tween(280)) { fullWidth -> -fullWidth / 4 } +
                                fadeIn(tween(180))
                            ) togetherWith (
                            slideOutHorizontally(tween(280)) { fullWidth -> fullWidth } +
                                fadeOut(tween(180))
                            )
                        RouteDirection.NONE -> fadeIn(tween(150)) togetherWith fadeOut(tween(150))
                    }
                },
                label = "route-transition",
            ) { target ->
            saveableHolder.SaveableStateProvider(key = target.routeKey()) {
            when (val s = target) {
Screen.Me -> MeScreen(
                    container = container,
                    // tab 真值在根上：从本页任一入口跳走再返回，回到上次所在的 tab
                    initialTabIndex = meTabIndex,
                    onTabChanged = { meTabIndex = it },
                    onOpenTopic = { tid -> screen = enterTopicRead(tid, Screen.Me) },
                    onOpenUser = { uid -> screen = Screen.User(uid, Screen.Me) },
                    onOpenNotices = { screen = Screen.Notices(Screen.Me) },
                    onOpenMessages = { screen = Screen.Messages(Screen.Me) },
                    onOpenFavorites = { screen = Screen.Favorites(Screen.Me) },
                    onTopicHistory = { screen = Screen.TopicHistory(Screen.Me) },
                    onFindUser = { screen = newSearch(Screen.Me, tab = 2) },
                    onReplyHistory = { screen = Screen.ReplyHistory(Screen.Me) },
                    onReportHistory = { screen = Screen.ReportHistory(Screen.Me) },
                    onOpenBase64 = { screen = Screen.Base64Converter(Screen.Me) },
                    onNeedLogin = { screen = loginRoute(Screen.Me) },
                )
                is Screen.Settings -> SettingsScreen(
                    container = container,
                    // 登录引导跳进来的（from 非空）返回回到来源屏；作为底栏 tab 根页时仍回社区首页
                    onBack = { screen = s.from ?: Screen.Home },
                    initialTab = s.tab,
                    // 登录引导跳入：忽略上次停留分页，强制落到设置-账号，并给返回箭头
                    forceInitialTab = s.from != null,
                    showBack = s.from != null,
                    onOpenWebLogin = { screen = Screen.WebLogin(s) },
                    onOpenProxyConfig = { screen = Screen.ProxyConfig(s) },
                    onOpenEmojiConfig = { screen = Screen.EmojiConfig(s) },
                    onOpenExtraBlock = { screen = Screen.ExtraBlock(s) },
                    onOpenBlockList = { screen = Screen.BlockList(s) },
                    onOpenReplyHistory = { screen = Screen.ReplyHistory(s) },
                    onOpenReportHistory = { screen = Screen.ReportHistory(s) },
                    onNotices = { screen = Screen.Notices(s) },
                    onMessages = { screen = Screen.Messages(s) },
                    onFavorites = { screen = Screen.Favorites(s) },
                    onTopicHistory = { screen = Screen.TopicHistory(s) },
                    onFindUser = { screen = newSearch(s, tab = 2) },
                    onReplyHistory = { screen = Screen.ReplyHistory(s) },
                    onReportHistory = { screen = Screen.ReportHistory(s) },
                    onOpenAnonymousReveal = { screen = Screen.AnonymousReveal(from = s) },
                    onOpenBase64 = { screen = Screen.Base64Converter(s) },
                    onOpenProfileAnalysis = { screen = Screen.ProfileAnalysis(from = s) },
                )
                is Screen.ExtraBlock -> ExtraBlockScreen(
                    container = container,
                    onBack = { screen = s.from },
                    onOpenBlockList = { screen = Screen.BlockList(s) },
                )
                is Screen.ReplyHistory -> ReplyHistoryScreen(
                    container = container,
                    onBack = { screen = s.from },
                    initialTabIndex = replyHistoryTabIndex,
                    onTabChanged = { replyHistoryTabIndex = it },
                    onOpenRecord = { tid, pid -> screen = enterTopicRead(tid, s, pid = pid) },
                    onOpenTaskLogs = { taskId -> screen = Screen.ReplyHistoryLogs(taskId, from = s) },
                )
                is Screen.ReplyHistoryLogs -> ReplyHistoryLogsScreen(
                    container = container,
                    taskId = s.taskId,
                    onBack = { screen = s.from },
                )
                is Screen.ReportHistory -> ReportHistoryScreen(
                    container = container,
                    onBack = { screen = s.from },
                )
                is Screen.EmojiConfig -> EmojiConfigScreen(
                    container = container,
                    onBack = { screen = s.from },
                )
                is Screen.ProxyConfig -> ProxyConfigScreen(
                    container = container,
                    onBack = { screen = s.from },
                )
                // 账号管理页「网页登录」：独立二级路由整屏打开 WebView，登录成功自动入库并返回来源页
                is Screen.WebLogin -> {
                    val loginVm: AccountViewModel = viewModel { AccountViewModel(container.accountRepository) }
                    LoginWebViewScreen(
                        onCookies = { header ->
                            loginVm.onCookies(header)
                            screen = s.from
                        },
                        onClose = { screen = s.from },
                    )
                }
                // B2.7 / B3.5 屏蔽列表管理页：从设置「增强功能」或主题列表顶部提示条进来
                is Screen.BlockList -> BlockListScreen(
                    container = container,
                    onBack = { screen = s.from },
                )
                is Screen.Search -> SearchScreen(
                    container = container,
                    onBack = { screen = s.from },
                    onOpenTopic = { tid -> screen = enterTopicRead(tid, s) },
                    // 搜贴「回复」档命中回复块「跳转到该回复」：带 pid 进正文定位
                    onOpenTopicAtPid = { tid, pid -> screen = enterTopicRead(tid, s, pid = pid) },
                    onOpenUser = { uid -> screen = Screen.User(uid, s) },
                    // 11.4「搜版面」：合集条目（stid 非空）走合集通道、普通版面走 fid 通道。
                    // 之前这里没接线，点结果整行无反应（4.6/4.7 两次打回的直接原因之一）。
                    onOpenForum = { fid, stid, name ->
                        screen = enterTopicList(fid, stid, from = s, titleHint = name)
                    },
                    initialTab = s.initialTab,
                    requestId = s.requestId,
                    initialScopeFid = s.scopeFid,
                    initialScopeStid = s.scopeStid,
                    initialScopeName = s.scopeName,
                    initialSubForums = s.subForums,
                )
                is Screen.Favorites -> FavoriteScreen(
                    container = container,
                    onBack = { screen = s.from },
                    onOpenTopic = { tid -> screen = enterTopicRead(tid, s) },
                    onOpenTopicAtPid = { tid, pid -> screen = enterTopicRead(tid, s, pid = pid) },
                    onOpenUser = { uid -> screen = Screen.User(uid, s) },
                    onNeedLogin = { screen = loginRoute(s) },
                )
is Screen.User -> UserScreen(
                    container = container,
                    uid = s.uid,
                    onBack = { screen = s.from },
                    onOpenTopic = { tid -> screen = enterTopicRead(tid, s) },
                    onOpenTopicAtPid = { tid, pid -> screen = enterTopicRead(tid, s, pid = pid) },
                    onOpenUser = { uid -> screen = Screen.User(uid, s) },
                    onOpenForum = { fid -> screen = enterTopicList(fid, null, from = s) },
                    onOpenPidDiscussion = { tid, pid, topicTitle ->
                        screen = Screen.ReplyPeek(tid = tid, pid = pid, topicTitle = topicTitle, from = s)
                    },
                    // 8.10 用户收藏夹（只读）
                    onOpenFavorites = { uid -> screen = Screen.UserFavorites(uid, s) },
                    onNotices = { screen = Screen.Notices(s) },
                    onOpenBase64 = { screen = Screen.Base64Converter(s) },
                    onMessages = { screen = Screen.Messages(s) },
                    onTopicHistory = { screen = Screen.TopicHistory(s) },
                    onFindUser = { screen = newSearch(s, tab = 2) },
                    onReplyHistory = { screen = Screen.ReplyHistory(s) },
                    onReportHistory = { screen = Screen.ReportHistory(s) },
                    // 2.4 编辑签名：独立编辑页（用户口径：不再用弹窗）
                    onEditSignature = { uid, raw -> screen = Screen.SignatureEdit(uid, s, raw) },
                    // 8.9 / 8.17：主题 / 回复都走专门列表页，用户中心不再内嵌查询
                    onOpenUserTopics = { uid -> screen = Screen.UserPostList(uid, UserPostTab.TOPICS, s) },
                    onOpenUserReplies = { uid -> screen = Screen.UserPostList(uid, UserPostTab.REPLIES, s) },
                    // A21 画像分析：用户中心更多菜单 → 独立分析页
                    onOpenProfileAnalysis = { uid, name -> screen = Screen.ProfileAnalysis(uid, name, s) },
                )
                is Screen.UserFavorites -> UserFavorScreen(
                    container = container,
                    uid = s.uid,
                    onBack = { screen = s.from },
                    onOpenTopic = { tid -> screen = enterTopicRead(tid, s) },
                )
                // 8.12 / 10.8 关注列表与关注动态（我的 tab 内也各有一页，这里是独立整页入口）
                is Screen.Follows -> FollowScreen(
                    container = container,
                    onBack = { screen = s.from },
                    onOpenTopic = { tid -> screen = enterTopicRead(tid, s) },
                    onOpenUser = { uid -> screen = Screen.User(uid, s) },
                )
                is Screen.TopicList -> TopicListScreen(
                    container = container,
                    fid = s.fid,
                    stid = s.stid,
                    titleHint = s.titleHint,
                    digest = s.digest,
                    entryId = s.entryId,
                    onBack = { screen = s.from },
                    onNeedLogin = { screen = loginRoute(s) },
                    onOpenTopic = { tid, title -> screen = enterTopicRead(tid, s, title = title) },
                    onNotices = { screen = Screen.Notices(s) },
                    // 4.5 合集 / 版面入口：列表里的合集入口行、行内「合集·xxx」角标、面包屑与子版面 chip
                    // 都从这里跳；from 传当前列表，返回就回到上一层列表（合集套合集也能一路退）
                    onOpenForum = { nfid, nstid, name ->
                        screen = enterTopicList(nfid, nstid, from = s, titleHint = name)
                    },
                    // 4.3 / 4.7 精华区：独立路由压栈，返回回原列表（原页码/排序/滚动位置保留）
                    onOpenDigest = { nfid, nstid, name ->
                        screen = enterTopicList(nfid, nstid, from = s, titleHint = name, digest = true)
                    },
                    // 顶栏搜索：携带当前版面/合集与子版面跳转搜索页（对齐 web-vite）
                    onOpenSearch = { sfid, sstid, name, subForums ->
                        screen = newSearch(s, scopeFid = sfid, scopeStid = sstid, scopeName = name, subForums = subForums)
                    },
                    // 12.1 发新帖：版面列表浮动按钮组进 PostScreen，发出后直接进新帖
                    onComposeTopic = { fid -> screen = Screen.Post(fid, s) },
                    // B1.5：通用菜单里的「主题历史」不再置灰
                    onTopicHistory = { screen = Screen.TopicHistory(s) },
                    onMessages = { screen = Screen.Messages(s) },
                    onFavorites = { screen = Screen.Favorites(s) },
                    onReplyHistory = { screen = Screen.ReplyHistory(s) },
                    onReportHistory = { screen = Screen.ReportHistory(s) },
                    onOpenBase64 = { screen = Screen.Base64Converter(s) },
                    // B2.7：列表顶部「已屏蔽 N 条」提示条 → 屏蔽管理页（返回回到本列表）
                    onOpenBlockList = { screen = Screen.BlockList(s) },
                    // 3.6 版面权限弹窗里的用户链接 → 用户中心（返回回到本列表）
                    onOpenUser = { uid -> screen = Screen.User(uid, s) },
                    // A01 长按主题：打开最后一页 / 弹窗选页 → 正文页指定页（返回回到本列表）
                    onOpenTopicAtPage = { tid, page, title ->
                        screen = enterTopicRead(tid, s, page = page, title = title)
                    },
                )
is Screen.TopicRead -> TopicReadScreen(
                    container = container,
                    tid = s.tid,
                    // 入口序号：区分「重新点进来」与「二级页返回」，决定是否重放入口参数
                    entryId = s.entryId,
                    refreshId = s.refreshId,
                    // B1.5 / A11：从「主题历史」进来时恢复到上次读到的页码 / 楼层
                    initialPage = s.page,
                    initialFloor = s.floor,
                    // 5.7：链接带的 pid 优先走 `pid + to=1` 定位（不信链接自带的 page）
                    initialPid = s.pid,
                    // 只看视图作为独立路由复用正文页：首屏直接以该筛选视角打开
                    initialFilter = s.filter,
                    initialFilterAuthorId = s.filterAuthorId,
                    initialFilterAnonPid = s.filterAnonPid,
                    // 需求 3：列表带入的标题占位；API 标题返回后以回包为准
                    titlePlaceholder = s.title,
                    onBack = { screen = s.from },
                    onNeedLogin = { screen = loginRoute(s) },
                    // 顶栏「提醒」按钮 → 提醒消息页
                    onNotices = { screen = Screen.Notices(s) },
                    // 所有「只看」入口都压入新的正文路由（返回回到原视角）
                    onOpenTopicFilter = { filter, authorId, anonPid ->
                        when {
                            filter == s.filter &&
                                authorId == s.filterAuthorId &&
                                anonPid == s.filterAnonPid -> Unit
                            filter == TopicReadFilter.ALL -> {
                                val parentTopic = s.from as? Screen.TopicRead
                                screen = if (
                                    parentTopic != null &&
                                    parentTopic.tid == s.tid &&
                                    parentTopic.filter == TopicReadFilter.ALL
                                ) {
                                    parentTopic
                                } else {
                                    enterTopicRead(tid = s.tid, from = s, filter = TopicReadFilter.ALL)
                                }
                            }
                            else -> screen = enterTopicRead(
                                tid = s.tid,
                                from = s,
                                filter = filter,
                                filterAuthorId = authorId,
                                filterAnonPid = anonPid,
                            )
                        }
                    },
                    // 7.17「本版主题」：进该主题所在版面的列表，返回回到这篇主题
                    onOpenForum = { fid -> screen = enterTopicList(fid, null, from = s) },
                    // 8.1 用户中心：楼层头像 / 用户名直跳
                    onOpenUser = { uid -> screen = Screen.User(uid, s) },
                    // 16.8 站内链接：正文里 read.php?tid= 指向别的主题时站内切过去（之前默认空 lambda，
                    // 点跨主题链接没有任何反应）
                    onOpenTopic = { tid -> screen = enterTopicRead(tid, s) },
                    // 5.7 跨主题且链接带 pid：带着 pid 切屏，目标页用 `pid + to=1` 定位
                    onOpenTopicAtPid = { tid, pid -> screen = enterTopicRead(tid, s, pid = pid) },
                    // 7.18 回复 / 引用 / 评论：独立编辑页（成功后回本页，正文按 force 重拉）
                    onOpenReply = { kind, tid, fid, pid, isOwner, selectedQuote ->
                        screen = Screen.Reply(
                            tid = tid,
                            fid = fid,
                            pid = pid,
                            kind = kind,
                            from = s,
                            recentEnabled = isOwner,
                            selectedQuote = selectedQuote,
                        )
                    },
                    // 12.11 第三方表情包上传：跳专门页，发布成功回正文页
                    onOpenEmoteUpload = { t, f -> screen = Screen.EmoteUpload(t, f, s) },
                    // 8.9 / 8.17：楼层用户菜单进「TA 的主题 / TA 的回复」专门列表页
                    onOpenUserTopics = { uid -> screen = Screen.UserPostList(uid, UserPostTab.TOPICS, s) },
                    onOpenUserReplies = { uid -> screen = Screen.UserPostList(uid, UserPostTab.REPLIES, s) },
                    // 7.17 本版主题 / 本版精华：当前版面内的作者主题列表
                    onOpenForumTopics = { uid, fid ->
                        screen = Screen.UserPostList(uid, UserPostTab.TOPICS, s, forumId = fid)
                    },
                    onOpenForumDigest = { uid, fid ->
                        screen = Screen.UserPostList(uid, UserPostTab.TOPICS, s, forumId = fid, digest = true)
                    },
                    // 7.17 本版回复：当前版面内的作者回复专门列表页
                    onOpenForumReplies = { uid, fid ->
                        screen = Screen.UserPostList(uid, UserPostTab.REPLIES, s, forumId = fid)
                    },
                    // B1.5：正文页通用菜单的「主题历史」同样可点
                    onTopicHistory = { screen = Screen.TopicHistory(s) },
                    // 更多菜单「跳转到 → 搜索」：跳转到搜索页（搜贴标签）
                    onOpenSearch = { screen = newSearch(s, tab = 0) },
                    onMessages = { screen = Screen.Messages(s) },
                    onFavorites = { screen = Screen.Favorites(s) },
                    onReplyHistory = { screen = Screen.ReplyHistory(s) },
                    onReportHistory = { screen = Screen.ReportHistory(s) },
                    onOpenBase64 = { screen = Screen.Base64Converter(s) },
                    // 12.3 编辑楼层：之前这个参数没接线（TopicReadScreen 的默认值是空 lambda），
                    // 自己楼层菜单里的「编辑」点了没反应、EditScreen 从 UI 走不进去。
                    // 主楼 pid = 0 是合法值（read.php 的 __T 不带 pid），EditScreen 按 tid+pid 走 prepareModify。
                    onEditPost = { tid, pid, isOwner ->
                        screen = Screen.Edit(tid, pid, s, recentEnabled = isOwner)
                    },
                    // 需求 2：`[pid]` 右侧「+」/ 跨页楼层速览 → 独立讨论路由页（替代旧弹窗）
                    onOpenPidDiscussion = { pid, topicTitle ->
                        screen = Screen.ReplyPeek(tid = s.tid, pid = pid, topicTitle = topicTitle, from = s)
                    },
                    // A20 匿名识破：匿名楼层菜单入口 → 独立识破页（携带作者默认 uid 与当前页实名候选）
                    onOpenAnonymousReveal = { tid, anonymPid, anonymName, anonymLou, defaultUid, users ->
                        screen = Screen.AnonymousReveal(
                            tid = tid,
                            anonymPid = anonymPid,
                            anonymName = anonymName,
                            anonymLou = anonymLou,
                            defaultUid = defaultUid,
                            candidates = users.map { (u, n) -> RevealCandidateInput(u, n) },
                            from = s,
                        )
                    },
                )
                // A20 匿名识破：匿名楼层菜单/设置增强页入口（tid=0 纯历史模式）
                is Screen.AnonymousReveal -> {
                    val vm: AnonymousRevealViewModel = viewModel(
                        key = "anonymous-reveal-${s.tid}-${s.anonymPid}-${s.anonymLou}",
                    ) {
                        AnonymousRevealViewModel.factory(
                            container = container,
                            repository = container.revealResultRepository,
                            tid = s.tid,
                            anonymPid = s.anonymPid,
                            anonymName = s.anonymName,
                            anonymLou = s.anonymLou,
                            defaultUid = s.defaultUid,
                            candidates = s.candidates,
                        )
                    }
                    AnonymousRevealScreen(
                        vm = vm,
                        onBack = { screen = s.from },
                        onOpenTopic = { tid, pid -> screen = enterTopicRead(tid, s, pid = pid) },
                    )
                }
                // A21 画像分析：用户中心更多菜单/设置增强页入口，独立分析页 + 三种导出
                is Screen.ProfileAnalysis -> {
                    val forumNames = container.profileForumNameProvider
                    val userRepository = container.userRepository
                    val searchRepository = remember(container) {
                        DefaultSearchRepository(SearchApi(container.ngaClient))
                    }
                    val vm: ProfileAnalysisViewModel = viewModel(key = "profile-analysis-${s.uid}") {
                        ProfileAnalysisViewModel.factory(
                            repo = container.profileAnalysisRepository,
                            fetcher = defaultProfileFetcher(container.lowPriorityNgaClient, forumNames),
                            resolveUsername = { uid ->
                                runCatching { userRepository.info(uid).username }.getOrDefault("")
                            },
                            resolveUidByUsername = { name ->
                                runCatching { searchRepository.resolveUidByUsername(name) }.getOrDefault(0L)
                            },
                            resolveForumName = { fid -> forumNames.nameOf(fid) },
                        )
                    }
                    LaunchedEffect(s.uid, s.uname) {
                        if (s.uid > 0L) vm.setTargetUser(s.uid, s.uname)
                        else if (s.uname.isNotBlank()) vm.setUidInput(s.uname)
                    }
                    val exportContext = LocalContext.current
                    fun exportReport(data: ProfileReportData, format: ProfileExportFormat) {
                        if (format == ProfileExportFormat.BBCode) {
                            val text = ProfileExport.buildBbcode(data)
                            val clipboard = exportContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            if (clipboard == null) {
                                Toast.makeText(exportContext, "复制失败：无法访问剪贴板", Toast.LENGTH_LONG).show()
                            } else {
                                clipboard.setPrimaryClip(ClipData.newPlainText("用户画像分析", text))
                                Toast.makeText(
                                    exportContext,
                                    "BBCode 已复制到剪贴板（${text.length} 字符）",
                                    Toast.LENGTH_LONG,
                                ).show()
                            }
                            return
                        }
                        appScope.launch {
                            val result = ProfileExportWriter.write(exportContext, data, format)
                            val text = result.fold(
                                onSuccess = { "已导出到 ${it.path}" },
                                onFailure = { "导出失败：${it.message ?: "未知错误"}" },
                            )
                            Toast.makeText(exportContext, text, Toast.LENGTH_LONG).show()
                        }
                    }
                    ProfileAnalysisScreen(
                        vm = vm,
                        onBack = { screen = s.from },
                        onOpenTopic = { tid, _ -> screen = enterTopicRead(tid, s) },
                        onExportBbcode = { exportReport(it, ProfileExportFormat.BBCode) },
                        onExportHtml = { exportReport(it, ProfileExportFormat.HTML) },
                        onExportPng = { exportReport(it, ProfileExportFormat.PNG) },
                    )
                }
                // B1.5 / A11 主题浏览历史：本地清单，点一条回到上次读到的页码 / 楼层
                is Screen.TopicHistory -> {
                    val historyVm: TopicHistoryViewModel = viewModel(key = "topic-history") {
                        TopicHistoryViewModel(container.topicHistoryRepository)
                    }
                    val historyState by historyVm.uiState.collectAsStateWithLifecycle()
                    LaunchedEffect(Unit) { historyVm.refresh() }
                    TopicHistoryScreen(
                        state = historyState,
                        onBack = { screen = s.from },
                        onOpen = { entry ->
                            screen = enterTopicRead(
                                tid = entry.tid,
                                from = s,
                                page = entry.lastPage.takeIf { it > 0 },
                                floor = entry.lastFloor.takeIf { it > 0 },
                            )
                        },
                        onOpenUser = { uid -> screen = Screen.User(uid, s) },
                        onClearAll = historyVm::clearAll,
                        onKeywordChange = historyVm::setKeyword,
                    )
                }
                // 7.18 回复 / 引用 / 评论编辑页：提交成功回正文页（缓存已由 VM 失效，正文自行重拉）
                is Screen.Reply -> ReplyScreen(
                    container = container,
                    tid = s.tid,
                    fid = s.fid,
                    pid = s.pid,
                    kind = s.kind,
                    recentEnabled = s.recentEnabled,
                    quoteSelection = s.selectedQuote,
                    onBack = { screen = s.from },
                    // 回复成功：按响应新楼层 pid 以 `to=1` 模式跳转定位到该回复；
                    // 响应没带 pid 时退回原正文页并强制刷新
                    onPosted = { newPid ->
                        val baseFrom = (s.from as? Screen.TopicRead)?.from ?: s.from
                        screen = if (newPid != null && newPid > 0L) {
                            enterTopicRead(s.tid, from = baseFrom, pid = newPid)
                        } else {
                            backToTopicReadFresh(s.from)
                        }
                    },
                )
                // 需求 2：`[pid]` 链式速览独立讨论路由页（顶栏仅返回，标题「<主题标题> 内的讨论」）
                is Screen.Base64Converter -> Base64ConverterScreen(onBack = { screen = s.from })
                is Screen.ReplyPeek -> ReplyPeekScreen(
                    container = container,
                    tid = s.tid,
                    initialPid = s.pid,
                    topicTitle = s.topicTitle,
                    onBack = { screen = s.from },
                    onOpenPid = { tid, pid -> screen = enterTopicRead(tid, s, pid = pid) },
                    onOpenUser = { uid -> screen = Screen.User(uid, s) },
                    onOpenTopic = { tid -> screen = enterTopicRead(tid, s) },
                    onOpenForum = { fid -> screen = enterTopicList(fid, null, from = s) },
                )
                // 12.11 第三方表情包上传：图片作为回复附件 + [code] JSON；发布成功回来源屏
                is Screen.EmoteUpload -> EmoteUploadScreen(
                    container = container,
                    tid = s.tid,
                    fid = s.fid,
                    onBack = { screen = s.from },
                    onPosted = { screen = s.from },
                )
                // 8.9 / 8.17 用户主题 / 回复列表（专门路由，user center 只留入口）
                is Screen.UserPostList -> UserPostListScreen(
                    container = container,
                    uid = s.uid,
                    initialTab = s.tab,
                    forumId = s.forumId,
                    digest = s.digest,
                    onBack = { screen = s.from },
                    onOpenTopic = { tid -> screen = enterTopicRead(tid, s) },
                    onOpenTopicAtPid = { tid, pid -> screen = enterTopicRead(tid, s, pid = pid) },
                    onOpenUser = { uid -> screen = Screen.User(uid, s) },
                )
                is Screen.Post -> PostScreen(
                    container = container,
                    fid = s.fid,
                    onBack = { screen = s.from },
                    // 发帖成功：能拿到新 tid 就直接进新帖，拿不到退回列表（列表刷新交给用户下拉/浮动刷新）
                    onPosted = { tid -> screen = if (tid != null && tid > 0) enterTopicRead(tid, s.from) else s.from },
                )
                is Screen.Edit -> EditScreen(
                    container = container,
                    tid = s.tid,
                    pid = s.pid,
                    recentEnabled = s.recentEnabled,
                    onBack = { screen = s.from },
                    // 保存成功回到正文页并刷新当前页（编辑回复楼层不改变楼层归属，只重拉数据）
                    onSaved = { _ -> screen = backToTopicReadFresh(s.from) },
                )
                is Screen.SignatureEdit -> SignatureEditScreen(
                    container = container,
                    uid = s.uid,
                    // 用户中心读到的原文直接带进来（省一次读请求）；没带就由编辑页自己读一次
                    initialSignature = s.initial,
                    onBack = { screen = s.from },
                    onSaved = {
                        // 回用户中心：UserScreen 的 LaunchedEffect(uid) 会重拉概要，签名随之刷新
                        screen = s.from
                    },
                )
                // 9.1–9.4 提醒消息：楼层提醒回到对应主题，私信类提醒直达私信
                is Screen.Notices -> NoticeScreen(
                    container = container,
                    onBack = { screen = s.from },
                    onOpenTopic = { tid -> screen = enterTopicRead(tid, s) },
                    onOpenTopicAtPid = { tid, pid -> screen = enterTopicRead(tid, s, pid = pid) },
                    onOpenMessage = { mid -> screen = enterMessageThread(mid, from = s) },
                )
                // 9.5–9.7 私信
                is Screen.Messages -> MessagesScreen(
                    container = container,
                    onBack = { screen = s.from },
                    // 9.4「私信类提醒」直达对应会话；0 表示进列表
                    initialMid = s.mid,
                )
                Screen.Home -> ForumIndexScreen(
                    container = container,
                    onOpenForum = { fid, stid, name ->
                        screen = enterTopicList(fid, stid, from = Screen.Home, titleHint = name)
                    },
                    onAccount = { screen = loginRoute(Screen.Home) },
                    onSearch = { screen = newSearch(Screen.Home) },
                    onFindUser = { screen = newSearch(Screen.Home, tab = 2) },
                    onOpenClipboardLink = {
                        val cm = clipboardContext.getSystemService(android.content.ClipboardManager::class.java)
                        val text = readClipboardText(cm, clipboardContext)
                        val route = routeFromClipboardText(text)
                        when {
                            text.isNullOrBlank() -> Toast.makeText(
                                clipboardContext,
                                "剪贴板为空，请先复制 NGA 官方链接",
                                Toast.LENGTH_SHORT,
                            ).show()
                            route == null -> Toast.makeText(
                                clipboardContext,
                                "剪贴板中没有可打开的 NGA 官方链接",
                                Toast.LENGTH_SHORT,
                            ).show()
                            else -> {
                                ClipboardPromptMemory.lastHandled = text.trim()
                                openNgaRoute(route)
                            }
                        }
                    },
                    onFavorites = { screen = Screen.Favorites(Screen.Home) },
    // B1.5 / A11 主题浏览历史（旧 App `common_menu.xml` 的同位置入口）
    onTopicHistory = { screen = Screen.TopicHistory(Screen.Home) },
    onReplyHistory = { screen = Screen.ReplyHistory(Screen.Home) },
    onReportHistory = { screen = Screen.ReportHistory(Screen.Home) },
                    onOpenBase64 = { screen = Screen.Base64Converter(Screen.Home) },
                    onFollows = { screen = Screen.Follows(Screen.Home) },
                    onNotices = { screen = Screen.Notices(Screen.Home) },
                    onMessages = { screen = Screen.Messages(Screen.Home) },
                    // 15.2 左上角头像 → 自己的用户中心
                    onOpenSelf = { uid -> screen = Screen.User(uid, Screen.Home) },
                )
            }
            }
            }
            // B1.8：剪贴板提示条盖在内容之上（不插进页面布局，切 tab 不会把列表顶下去）
            val promptRoute = clipboardRoute
            if (promptRoute != null) {
                ClipboardRouteBanner(
                    label = clipboardRouteLabel(promptRoute),
                    onOpen = {
                        clipboardRoute = null
                        openNgaRoute(promptRoute)
                    },
                    onDismiss = { clipboardRoute = null },
                    // 状态栏安全区：真机 SDK 37（1080×2400@450）实测裸 TopCenter 会被状态栏压住，
                    // 提示文字与时间/电量重叠、「打开」「忽略」落在状态栏里点不到（模拟器 1440×3120 也压）。
                    modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding(),
                )
            }
        }
    }

    // B1.9 有新版本的提示：**只在启动检查命中时弹一次**，不进设置也能看到；
    // 按钮不直接下载（只读口径），「查看」跳设置 → 版本升级，下载/打开发布页在那一页里由用户自己点。
    pendingRelease?.let { release ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pendingRelease = null },
            title = { androidx.compose.material3.Text("发现新版本 ${release.tagName}") },
            text = {
                androidx.compose.material3.Text(
                    release.name?.takeIf { it.isNotBlank() } ?: "GitHub 上有比当前更新的发布，可到设置里查看更新说明。",
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    pendingRelease = null
                    // tab 2 = 版本升级分页（SettingsScreen 的 initialTab）
                    screen = Screen.Settings(tab = 2)
                }) { androidx.compose.material3.Text("查看") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { pendingRelease = null }) {
                    androidx.compose.material3.Text("稍后")
                }
            },
        )
    }
}

/** B1.9 启动检查的最小间隔：24 小时（同一天多次冷启动不重复请求 GitHub）。 */
private const val RELEASE_CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000

/** 设置页「账号」分页索引（`SettingsScreen` 的 six-tab 顺序：0 行为 / 1 账号 / 2 版本升级 / 3 界面 / 4 缓存 / 5 增强）。 */
internal const val SETTINGS_TAB_ACCOUNT = 1

/**
 * 未登录引导的统一去向：设置-账号分页（旧的独立 `Screen.Account` 登录路由已废弃）。
 *
 * 带上 [from] 作为压栈来源：`parent()` 指回来源屏，系统返回 / 顶栏返回箭头都回到原来的页面；
 * [SettingsScreen] 见到 `from != null` 会强制落在账号分页并显示返回箭头。
 */
internal fun loginRoute(from: Screen): Screen = Screen.Settings(tab = SETTINGS_TAB_ACCOUNT, from = from)

/**
 * 当前目的地属于哪个底部 tab；二级页返回 null（收起底部栏）。
 *
 * 与 15.5 的差别：用户中心**不再是**「我的」tab 的载体（nga-kot 里 UserCenter 是独立 Activity），
 * 「我的」是 `MeScreen` 的多页容器，所以 `Screen.User` 一律收起底栏。
 */
private fun Screen.tab(): MainTab? = when (this) {
    Screen.Home -> MainTab.Community
    Screen.Me -> MainTab.Me
    is Screen.Settings -> MainTab.Settings
    else -> null
}

/** 上一级目的地：tab 根页返回 null（交给系统退出）。 */
internal fun Screen.parent(): Screen? = when (this) {
    Screen.Home, Screen.Me -> null
    is Screen.Settings -> from
    is Screen.EmojiConfig -> from
    is Screen.BlockList -> from
    is Screen.ExtraBlock -> from
    is Screen.ReplyHistory -> from
    is Screen.ReplyHistoryLogs -> from
    is Screen.ReportHistory -> from
    is Screen.WebLogin -> from
    is Screen.ProxyConfig -> from
    is Screen.Search -> from
    is Screen.Favorites -> from
    is Screen.User -> from
    is Screen.UserFavorites -> from
    is Screen.Follows -> from
    is Screen.TopicList -> from
    is Screen.TopicRead -> from
    is Screen.TopicHistory -> from
    is Screen.Notices -> from
    is Screen.Messages -> from
is Screen.Post -> from
    is Screen.Edit -> from
    is Screen.SignatureEdit -> from
    is Screen.Reply -> from
    is Screen.Base64Converter -> from
    is Screen.ReplyPeek -> from
    is Screen.EmoteUpload -> from
    is Screen.UserPostList -> from
    is Screen.AnonymousReveal -> from
    is Screen.ProfileAnalysis -> from
}

/** 从根页起的父链层级：用于判断路由切换是 push（层级变深）还是 pop（层级变浅）。 */
private fun Screen.depth(): Int {
    var depth = 0
    var current: Screen? = parent()
    while (current != null && depth < 64) {
        depth++
        current = current.parent()
    }
    return depth
}

/**
 * 路由保活 key：按目的地类型 + 自身身份参数生成，不含 [Screen.from] 父链——父链是导航结构而不是
 * 目的地身份。key 稳定才能在摘树后按原样恢复；版面列表额外带 [Screen.TopicList.entryId]，
 * 使「同一次进入返回重挂」恢复页码/滚动，而「退出后重新进入」不继承上次页码与滚动位置。
 */
internal fun Screen.routeKey(): String = when (this) {
    Screen.Home -> "home"
    Screen.Me -> "me"
    is Screen.Settings -> "settings"
    is Screen.EmojiConfig -> "emoji-config"
    is Screen.BlockList -> "block-list"
    is Screen.ExtraBlock -> "extra-block"
    is Screen.ReplyHistory -> "reply-history"
    is Screen.ReplyHistoryLogs -> "reply-history-logs-$taskId"
    is Screen.ReportHistory -> "report-history"
    is Screen.WebLogin -> "web-login"
    is Screen.ProxyConfig -> "proxy-config"
    is Screen.Search -> "search"
    is Screen.Favorites -> "favorites"
    is Screen.User -> "user-$uid"
    is Screen.UserFavorites -> "user-favorites-$uid"
    is Screen.Follows -> "follows"
    is Screen.TopicList -> if (digest) "topic-list-$fid-${stid ?: 0}-digest-${entryId}" else "topic-list-$fid-${stid ?: 0}-$entryId"
    is Screen.TopicRead -> when (filter) {
            TopicReadFilter.ALL -> "topic-read-$tid"
            TopicReadFilter.TOPIC_AUTHOR -> "topic-read-$tid-topic-author"
            TopicReadFilter.ME -> "topic-read-$tid-me"
            TopicReadFilter.AUTHOR -> "topic-read-$tid-author-$filterAuthorId"
            TopicReadFilter.ANON -> "topic-read-$tid-anon-$filterAnonPid"
        }
    is Screen.TopicHistory -> "topic-history"
    is Screen.Notices -> "notices"
    is Screen.Messages -> if (mid > 0L) "messages-$mid-$entryId" else "messages-$mid"
    is Screen.Post -> "post-$fid"
    is Screen.Edit -> "edit-$tid-$pid"
    is Screen.SignatureEdit -> "signature-$uid"
    is Screen.Reply -> "reply-$tid-$pid"
    is Screen.Base64Converter -> "base64-converter"
    is Screen.ReplyPeek -> "reply-peek-$tid-$pid"
    is Screen.EmoteUpload -> "emote-upload-$tid"
    is Screen.UserPostList -> "user-post-$uid-$tab-${forumId ?: 0}-$digest"
    is Screen.AnonymousReveal -> "anonymous-reveal-$tid-$anonymPid-$anonymLou"
    is Screen.ProfileAnalysis -> "profile-analysis-$uid"
}

internal sealed interface Screen {
    data object Home : Screen

    /** 「我的」tab 根页（nga-kot `MainMeFragment`：签到/任务/关注动态/关注列表/屏蔽管理/道具…）。 */
    data object Me : Screen

    /**
     * 设置页；[tab] 是初始分页（默认 1 = 账号，与旧 App 一致；B1.9 启动检查命中新版本时落「版本升级」= 2）。
     *
     * [from] 仅在**未登录引导**跳入时非空（来源屏）：此时作为二级页压栈，返回回到来源屏，且
     * [SettingsScreen] 强制落在 [tab] 并给返回箭头；底栏 tab 根页进入时 [from] = null。
     */
    data class Settings(val tab: Int = 1, val from: Screen? = null) : Screen

    /** 表情包独立管理页（B7.5）；入口在设置「增强」tab，[from] 回来源屏。 */
    data class EmojiConfig(val from: Screen = Settings()) : Screen

    /** 屏蔽列表管理页（B2.7 / B3.5）；[from] 回来源屏（设置或主题列表）。 */
    data class BlockList(val from: Screen = Settings()) : Screen

    /** 额外屏蔽名单页（A04：用户 + 关键字 / 脚本 JSON 导入）；[from] 回来源屏。 */
    data class ExtraBlock(val from: Screen = Settings()) : Screen

    /** 回复历史页（A09 / B1.6：记录 / 任务 / 主题 / 用户三维）；[from] 回来源屏。 */
    data class ReplyHistory(val from: Screen = Home) : Screen

    /** 回复历史任务日志独立路由；[from] 回来源回复历史页。 */
    data class ReplyHistoryLogs(val taskId: Long, val from: Screen = ReplyHistory()) : Screen

    /** 举报记录页（A10 / B1.7：本地留存查询）；[from] 回来源屏。 */
    data class ReportHistory(val from: Screen = Home) : Screen

    /** 账号管理页「网页登录」的独立路由：WebView 登录成功自动入库并返回 [from]。 */
    data class WebLogin(val from: Screen = Settings()) : Screen

    /** 更新页 GitHub 代理地址配置独立路由；[from] 回来源屏（默认设置-更新页）。 */
    data class ProxyConfig(val from: Screen = Settings(tab = 2)) : Screen

    /** 搜索（11.x）；[from] 决定返回回到哪一屏。 */
    data class Search(
        val from: Screen = Home,
        /** 初始标签：0=搜贴 1=搜版面 2=搜人。 */
        val initialTab: Int = 0,
        /** 入口请求序号：每次重新进入递增，驱动 SearchScreen 重置标签与范围。 */
        val requestId: Long = 0L,
        /** 主题列表页顶栏搜索带入的当前版面 / 合集范围（全局入口为 0 / null）。 */
        val scopeFid: Long = 0L,
        val scopeStid: Long? = null,
        val scopeName: String? = null,
        val subForums: List<SubForum> = emptyList(),
    ) : Screen

    /** 收藏夹（10.1/10.2）。 */
    data class Favorites(val from: Screen = Home) : Screen

    /** 用户中心（8.x）；从楼层/搜索结果进，返回回到来源屏。 */
    data class User(val uid: Long, val from: Screen = Home) : Screen

    /** 用户公开收藏夹（8.10，只读）；[from] 回用户中心。 */
    data class UserFavorites(val uid: Long, val from: Screen = Home) : Screen

    /** 关注 / 关注动态（8.12 / 10.8）；[from] 回来源屏。 */
    data class Follows(val from: Screen = Home) : Screen

    /** [from] 决定列表页返回时回到哪一屏（首页 / 另一个列表）。 */
    data class TopicList(
        val fid: Long,
        val stid: Long? = null,
        val from: Screen = Home,
        /** 入口格显示名，合集（fid=0）必传，否则顶栏显示「版面 0」。 */
        val titleHint: String? = null,
        /** 4.3 / 4.7 精华区独立路由：true 时进入即精华模式（不复用普通列表状态，返回回到来源列表）。 */
        val digest: Boolean = false,
        /**
         * 宿主分配的进入序号（见 [enterTopicList]）：同一序号 = 同一次进入（二级页返回重挂，
         * 保留页码与滚动位置），不同序号 = 重新进入版面（回第 1 页、列表回顶）。
         * 不参与深度计算。
         */
        val entryId: Long = 0L,
    ) : Screen

    /** 正文从列表进，返回时回到原来的列表（丢了这个就回不到合集/版面）。 */
    data class TopicRead(
        val tid: Long,
        val from: Screen,
        /** B1.5 / A11：从「主题历史」恢复的上次阅读页码（null = 从第 1 页开始）。 */
        val page: Int? = null,
        /** B1.5 / A11：从「主题历史」恢复的上次阅读楼层 `lou`（null/0 = 只定位到页）。 */
        val floor: Int? = null,
        /**
         * 5.7 楼层定位：外部/站内链接带的 `pid`（`read.php?tid=&pid=`）。
         *
         * 有值时正文页走 `pid + to=1` 让服务端定位到 pid 所在页，**不信任链接自带的 page**。
         */
        val pid: Long? = null,
        /**
         * 需求 3：列表带入的主题标题占位（API `__T.subject` 返回前顶栏先用它）。
         * 不参与 routeKey / 深度 / 转场；其他入口（通知 / 收藏 / 搜索）保持 null 兼容。
         */
        val title: String? = null,
        /**
         * 宿主分配的入口序号（见 [enterTopicRead]）：同一序号 = 同一次进入（二级页返回重挂），
         * 不同序号 = 重新点进来（要按入口参数 / 行为设置重新定位）。不参与 routeKey 与深度。
         */
        val entryId: Long = 0L,
        /**
         * 返回刷新令牌：编辑保存成功后由宿主递增，正文页据此对当前页 force 重拉。
         * 不参与 routeKey 与深度。
         */
        val refreshId: Long = 0L,
        /**
         * 只看视角：非 ALL 时这是从正文页「只看…」压栈出的独立路由，复用 [TopicReadScreen]。
         * 返回回到来源正文页；[filterAuthorId] 为目标 uid（楼主 / TA / 我），[filterAnonPid] 为匿名入口锚点。
         */
        val filter: TopicReadFilter = TopicReadFilter.ALL,
        val filterAuthorId: Long = 0L,
        val filterAnonPid: Long = 0L,
    ) : Screen

    /** B1.5 / A11 主题浏览历史（本地 Room 表，只记最近 100 条）。 */
    data class TopicHistory(val from: Screen = Home) : Screen

    /** 提醒消息（9.1–9.4），入口在三个 tab 的通用菜单里。 */
    data class Notices(val from: Screen = Home) : Screen

    /**
     * 私信（9.5–9.7），入口在通用菜单与提醒里的私信提醒。
     *
     * [entryId] 由宿主 [enterMessageThread] 在从提醒直达会话时分配（普通私信列表入口保持 0）：
     * 每次点击提醒都生成新的 routeKey，避免恢复上次返回到提醒页时保存的列表视图状态。
     * 不参与深度计算。
     */
    data class Messages(
        val from: Screen = Home,
        val mid: Long = 0L,
        val entryId: Long = 0L,
    ) : Screen

    /**
     * 12.1 发新主题（[fid] 版面）。二级页：返回回到列表，发出成功后直接进新帖。
     * 合集没有发帖口径，只有版面列表会进这里。
     */
    data class Post(val fid: Long, val from: Screen) : Screen

    /** 12.3 编辑楼层（[tid]+[pid] 定位）。返回回到正文页，保存成功后回正文页并刷新。 */
    data class Edit(
        val tid: Long,
        val pid: Long,
        val from: Screen,
        /** 最近附件仅本帖楼主本人可用（来源正文页判定后带入）。 */
        val recentEnabled: Boolean = false,
    ) : Screen

    /**
     * 2.4 编辑签名。独立页面（用户口径：不要再弹窗），返回回到用户中心；
     * 保存成功后回用户中心并刷新签名渲染。
     *
     * [initial] 是用户中心**已读到的 BBCode 原文**（`null` = 那边还没读到），编辑页用它做初始值，
     * 免得再发一次读请求。
     */
data class SignatureEdit(val uid: Long, val from: Screen, val initial: String? = null) : Screen

    /**
     * 7.18 回复 / 引用 / 评论（贴条）：独立编辑页（用户口径：不再用弹窗，参照旧 App `PostActivity`）。
     *
     * [tid] + [pid] 定位目标楼层（主楼/右下角回复按钮 [pid] = 0），[fid] 供 prepare/send 用，
     * [kind] 决定预填脚手架（回复 / 引用块 / 评论）。
     */
    data class Reply(
        val tid: Long,
        val fid: Long,
        val pid: Long,
        val kind: QuickReplyKind,
        val from: Screen,
        /** 最近附件仅本帖楼主本人可用（来源正文页判定后带入）。 */
        val recentEnabled: Boolean = false,
        /** 正文选区引用：非空时 prepare 后用选区文本替换官方引用正文。 */
        val selectedQuote: SelectedQuote? = null,
    ) : Screen

    /** Base64 转换器独立路由页（上下两半多行输入框）；[from] 回来源屏。 */
    data class Base64Converter(val from: Screen = Home) : Screen

    /**
     * 需求 2：`[pid]` 右侧「+」打开的链式速览独立路由页。
     * [tid] 为来源主题（诊断用），[pid] 为入口楼层，[topicTitle] 为来源页顶栏已解析的主题标题
     * （标题空白由页面兜底 `主题 <tid>`），[from] 决定返回回到正文页。
     */
    data class ReplyPeek(
        val tid: Long,
        val pid: Long,
        val topicTitle: String,
        val from: Screen,
    ) : Screen

    /**
     * 12.11 第三方表情包上传：图片作为该主题回复的附件上传，正文写入 `[code]` 包裹的分类 JSON。
     * [tid] 目标主题、[fid] 版面（prepare 会回解析值）；[from] 决定返回回到哪一屏。
     */
    data class EmoteUpload(
        val tid: Long,
        val fid: Long,
        val from: Screen,
    ) : Screen

    /**
     * 8.9 / 8.17 用户发布的主题 / 回复过的主题：专门列表页（用户中心不再内嵌查这两类列表）。
     * [tab] 决定进页时的初始分页（主题 / 回复）。
     */
    data class UserPostList(
        val uid: Long,
        val tab: UserPostTab = UserPostTab.TOPICS,
        val from: Screen = Home,
        /** 7.17「本版回复 / 本版主题 / 本版精华」：非空时只查该版面内的发言。 */
        val forumId: Long? = null,
        /** 只查本版精华（与 [forumId] 合用）。 */
        val digest: Boolean = false,
    ) : Screen

    /**
     * A20 / D15 匿名识破页：正文匿名楼层菜单进入（带 tid/锚点 pid/匿名展示名/楼层/作者 uid/当前页实名候选）；
     * 设置「增强」页进入时 tid=0（纯历史模式）。[from] 决定返回回到哪一屏。
     */
    data class AnonymousReveal(
        val tid: Long = 0L,
        val anonymPid: Long = 0L,
        val anonymName: String = "",
        val anonymLou: Int = 0,
        val defaultUid: Long = 0L,
        val candidates: List<RevealCandidateInput> = emptyList(),
        val from: Screen = Settings(),
    ) : Screen

    /**
     * A21 / D16 用户画像分析页：用户中心更多菜单进入带 uid/uname；设置「增强」页进入 uid=0。
     * [from] 决定返回回到哪一屏。
     */
    data class ProfileAnalysis(
        val uid: Long = 0L,
        val uname: String = "",
        val from: Screen = Home,
    ) : Screen
}