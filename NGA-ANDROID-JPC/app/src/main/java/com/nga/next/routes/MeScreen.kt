package com.nga.next.routes

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.data.DefaultFollowRepository
import com.nga.next.data.DefaultSearchRepository
import com.nga.next.ui.checkin.CheckInMissionTabContent
import com.nga.next.ui.components.NgaCommonMenuButton
import com.nga.next.ui.components.NgaIcons
import com.nga.next.data.DefaultItemRepository
import com.nga.next.ui.item.ItemInventoryScreen
import com.nga.next.ui.item.ItemStoreScreen
import com.nga.next.ui.me.MeBlockContent
import com.nga.next.ui.me.MeFollowDynamicsContent
import com.nga.next.ui.me.MeFollowUserContent
import com.nga.next.ui.me.MeLoginHint
import com.nga.next.ui.theme.AdaptiveTwoPane
import com.nga.next.ui.theme.PaneMode
import com.nga.next.ui.theme.rememberPaneMode
import com.nga.next.viewmodel.CheckInUiState
import com.nga.next.viewmodel.CheckInViewModel
import com.nga.next.viewmodel.FollowTab
import com.nga.next.viewmodel.FollowViewModel
import com.nga.next.viewmodel.ItemInventoryViewModel
import com.nga.next.viewmodel.ItemStoreViewModel
import com.nga.next.viewmodel.MeBlockViewModel
import com.nga.next.worker.AutoCheckInWorker
import com.nga.webapi.api.FollowApi
import com.nga.webapi.api.ItemApi
import com.nga.webapi.api.SearchApi
import kotlinx.coroutines.launch

/**
 * 「我的」各分页顶部统一留白（dp）：tab 行与分页内容之间不再贴死。
 *
 * 之前每个分页各写一套 `padding(top = …)`（有的 0、有的 8），视觉忽宽忽窄；这里只留一个常量，
 * 由 [MePage] 统一施加（2026-12-15 验收口径：抽成一处，别逐页各写一套）。
 */
private val MePageTopPadding = 12.dp

/** 分页容器：统一顶部留白，分页内部只管自己的横向/纵向间距。 */
@Composable
private fun MePage(content: @Composable () -> Unit) {
    Box(modifier = Modifier.fillMaxSize().padding(top = MePageTopPadding)) {
        content()
    }
}

/**
 * 「我的」tab 根页——对齐 nga-kot `MainMeFragment` 的 6 个分页容器（只有文字、可滚动）：
 * 签到与任务 / 关注动态 / 关注列表 / 屏蔽管理 / 道具商店 / 道具背包。
 *
 * 签到与任务原本是两个独立分页，2026-12-16 合并为同一页：同一可滚动页里先展示签到状态卡 /
 * 签到按钮 / 自动签到开关，再展示任务列表 / 自动任务开关（[CheckInMissionTabContent]，不嵌套
 * LazyColumn）；未登录提示、错误重试、加载态、刷新回读等行为与原两页保持一致。
 *
 * 顶栏对齐旧 App 的两份菜单：`user_center.xml`（个人中心入口，这里用 [NgaIcons.Person] 图标按钮）
 * + `common_menu.xml`（提醒 / 私信 / 收藏夹 / 找人，走 [NgaCommonMenuButton]）。
 *
 * 未登录不白屏：签到任务 / 关注 / 屏蔽 / 道具商店 / 道具背包各页未登录时给 [MeLoginHint]；
 * 道具两页为只读浏览（B2.8 / B2.9），购买 / 使用等写操作按钮禁用并注明「暂不支持」。
 *
 * 本轮把本屏从「只点 tab」升级为「tab + 横向手势」双通道，对齐 Material3 `TabRow + HorizontalPager`
 * 的常规做法：点 tab 滚到对应页，横向滑页反向更新选中态。
 *
 * 行为变化：`HorizontalPager` 会预组合相邻页（默认前后各一页）。本屏各 VM 在容器层提升，
 * 初始化加载在进入本屏时即触发，与页是否可见无关；关注动态 / 关注列表之间的档位切换
 * （`FollowViewModel.switchTab`）仍挂在落定页上，相邻页预组合不会提前切档。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MeScreen(
    container: AppContainer,
    /**
     * 初始选中页序号（2026-12-15 用户口径：从本页任一入口跳走再返回，tab 不应被重置）。
     *
     * 本页在 `when(screen)` 导航里是「离开组合即销毁」的，页面内 `remember` 的页号活不过一次跳转，
     * 所以真值提升到宿主 `NgaAppRoot` 的 `rememberSaveable`，这里只接收初值并回报落定页。
     */
    initialTabIndex: Int = 0,
    /** 落定页变化回报（宿主存回 `rememberSaveable`）。 */
    onTabChanged: (Int) -> Unit = {},
    onOpenTopic: (Long) -> Unit = {},
    onOpenUser: (Long) -> Unit = {},
    onOpenNotices: () -> Unit = {},
    onOpenMessages: () -> Unit = {},
    onOpenFavorites: () -> Unit = {},
    onFindUser: () -> Unit = {},
    /** B1.5 / A11：通用菜单「主题历史」入口（宿主挂 `Screen.TopicHistory`）。 */
    onTopicHistory: (() -> Unit)? = null,
    /** A09 / B1.6：通用菜单「回复历史」入口（宿主挂 `Screen.ReplyHistory`）。 */
    onReplyHistory: (() -> Unit)? = null,
    /** A10 / B1.7：通用菜单「举报记录」入口（宿主挂 `Screen.ReportHistory`）。 */
    onReportHistory: (() -> Unit)? = null,
    /** 通用菜单「Base64转换器」入口：宿主跳独立 Base64 路由页。 */
    onOpenBase64: (() -> Unit)? = null,
    onNeedLogin: () -> Unit = {},
) {
    val activeUid by container.accountRepository.activeUid.collectAsStateWithLifecycle(initialValue = null)

    // 签到与任务共用同一个 VM：签到会推进任务计数，两页各拉一份会拿到过期的任务进度。
    val context = LocalContext.current
    val checkInVm: CheckInViewModel = viewModel(key = "me-checkin") {
        CheckInViewModel(
            repo = container.checkInRepository,
            selfUid = { container.accountRepository.cachedUid },
            autoStore = container.autoCheckInStore,
            selfUname = {
                container.accountRepository.cachedUid?.let { container.accountRepository.unameOf(it) }
            },
            // 开启开关时立刻补一次后台任务，不必等下次冷启动或 24h 周期。
            // 真正的签到在 `AutoCheckInWorker` 里执行，与本页是否可见无关（2026-12-15 口径）。
            onAutoEnabled = { AutoCheckInWorker.enqueueOnStart(context.applicationContext) },
        )
    }
    val checkInState by checkInVm.uiState.collectAsStateWithLifecycle()
    // 重进本页时 VM 是活的（导航条目内保留），只回读本地开关与后台回执，
    // 否则签到页会一直显示上次进入时的开关状态、且看不到后台 Worker 刚写的回执。
    LaunchedEffect(Unit) { checkInVm.refreshLocalFlags() }
    val checkInMessage by checkInVm.message.collectAsStateWithLifecycle()
    val checkInToast by checkInVm.toast.collectAsStateWithLifecycle()

    val followVm: FollowViewModel = viewModel(key = "me-follows") {
        FollowViewModel(DefaultFollowRepository(FollowApi(container.ngaClient)))
    }
    val followMessage by followVm.message.collectAsStateWithLifecycle()

    val blockVm: MeBlockViewModel = viewModel(key = "me-block") {
        MeBlockViewModel(
            accountApi = container.accountApi,
            selfUid = { container.accountRepository.cachedUid },
            onSaved = { container.officialBlockStore.invalidate() },
        )
    }
    val blockMessage by blockVm.message.collectAsStateWithLifecycle()
    // 官方屏蔽本地过滤总开关：关闭后名单仍保留，只是本机不再按它在列表 / 楼层占位
    val officialFilterEnabled by container.officialBlockStore.enabled.collectAsStateWithLifecycle()

    // 道具商店 / 背包（B2.8 / B2.9 + 13.2 购买 / 使用 / 购买并使用）：写操作结果由各页 Snackbar 回执。
    val itemStoreVm: ItemStoreViewModel = viewModel(key = "me-item-store") {
        ItemStoreViewModel(
            repo = DefaultItemRepository(ItemApi(container.ngaClient)),
            selfUid = { container.accountRepository.cachedUid },
        )
    }
    val itemInventoryVm: ItemInventoryViewModel = viewModel(key = "me-item-inventory") {
        ItemInventoryViewModel(
            repo = DefaultItemRepository(ItemApi(container.ngaClient)),
            selfUid = { container.accountRepository.cachedUid },
        )
    }
    // 屏蔽用户里「纯用户名」的存量 token 需要 UID 才能进用户中心，
    // 用正文页 @ 用户同一套 `SearchApi.resolveUidByUsername` 反查（这里只做依赖装配）。
    val searchRepository = remember { DefaultSearchRepository(SearchApi(container.ngaClient)) }

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(checkInMessage, followMessage, blockMessage) {
        checkInMessage?.let {
            snackbar.showSnackbar(it)
            checkInVm.consumeMessage()
        }
        followMessage?.let {
            snackbar.showSnackbar(it)
            followVm.consumeMessage()
        }
        blockMessage?.let {
            snackbar.showSnackbar(it)
            blockVm.consumeMessage()
        }
    }
    // 手动签到成功：Toast「{账号用户名} 签到成功」（自动签到由 Worker 弹同一口径 Toast）
    LaunchedEffect(checkInToast) {
        checkInToast?.let {
            Toast.makeText(context.applicationContext, it, Toast.LENGTH_SHORT).show()
            checkInVm.consumeToast()
        }
    }

// 选中页以 pagerState 为真值；初值来自宿主（离开本页再回来时不重置）。
    val pagerState = rememberPagerState(
        initialPage = initialTabIndex.coerceIn(0, MeTab.entries.lastIndex),
        pageCount = { MeTab.entries.size },
    )
    val scope = rememberCoroutineScope()

    // 滑动/点 tab 落定后回报宿主（用 settledPage 而非 currentPage，避免动画途中抖动）；
    // 同时把关注 VM 切到当前页档位（VM 初始化默认加载关注列表）。
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collect { settled ->
            onTabChanged(settled)
            when (MeTab.entries[settled]) {
                MeTab.DYNAMICS -> followVm.switchTab(FollowTab.DYNAMICS)
                MeTab.LIST -> followVm.switchTab(FollowTab.LIST)
                else -> Unit
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("我的") },
                actions = {
                    // 对齐 `user_center.xml` 的「我的用户中心」：已登录进当前账号页，未登录去登录。
                    IconButton(onClick = {
                        val uid = activeUid ?: 0L
                        if (uid > 0) onOpenUser(uid) else onNeedLogin()
                    }) {
                        Icon(NgaIcons.Person, contentDescription = "我的用户中心")
                    }
                    NgaCommonMenuButton(
                        onNotices = onOpenNotices,
                        onMessages = onOpenMessages,
                        onFavorites = onOpenFavorites,
                        onFindUser = onFindUser,
                        onTopicHistory = onTopicHistory,
                        onReplyHistory = onReplyHistory,
                        onReportHistory = onReportHistory,
                        onOpenBase64 = onOpenBase64,
                    )
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            val dual = rememberPaneMode() == PaneMode.DOUBLE
            if (dual) {
                // 16.9 宽屏双栏：左侧分页 rail + 右侧当前分页内容；pagerState 仍是真值，横向手势翻页不受影响。
                AdaptiveTwoPane(
                    modifier = Modifier.fillMaxSize(),
                    splitRatio = 0.2f,
                    primary = { railModifier ->
                        MeRail(
                            selected = pagerState.currentPage,
                            onSelect = { index -> scope.launch { pagerState.animateScrollToPage(index) } },
                            modifier = railModifier,
                        )
                    },
                    secondary = { contentModifier ->
                        HorizontalPager(state = pagerState, modifier = contentModifier) { page ->
                            MePage {
                                MePageContent(
                                    tab = MeTab.entries[page],
                                    loggedIn = (activeUid ?: 0L) > 0,
                                    checkInState = checkInState,
                                    followVm = followVm,
                                    blockVm = blockVm,
                                    officialFilterEnabled = officialFilterEnabled,
                                    onOfficialFilterEnabledChange = container.officialBlockStore::setEnabled,
                                    itemStoreVm = itemStoreVm,
                                    itemInventoryVm = itemInventoryVm,
                                    selfUid = container.accountRepository.cachedUid,
                                    onNeedLogin = onNeedLogin,
                                    onOpenTopic = onOpenTopic,
                                    onOpenUser = onOpenUser,
                                    onMessage = { msg -> scope.launch { snackbar.showSnackbar(msg) } },
                                    resolveUid = { name ->
                                        runCatching { searchRepository.resolveUidByUsername(name) }.getOrNull()
                                    },
                                    onSign = { checkInVm.sign() },
                                    onCompleteMission = { checkInVm.complete(it) },
                                    onAutoCheckIn = { checkInVm.setAutoCheckIn(it) },
                                    onAutoMission = { checkInVm.setAutoMission(it) },
                                    onRetry = { checkInVm.refresh() },
                                )
                            }
                        }
                    },
                )
            } else {
                ScrollableTabRow(
                    selectedTabIndex = pagerState.currentPage,
                    edgePadding = 12.dp,
                ) {
                    MeTab.entries.forEachIndexed { index, tab ->
                        Tab(
                            selected = pagerState.currentPage == index,
                            onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                            text = { Text(tab.title, maxLines = 1) },
                        )
                    }
                }

                HorizontalPager(state = pagerState, modifier = Modifier.weight(1f)) { page ->
                    val loggedIn = (activeUid ?: 0L) > 0
                    // 分页顶部统一留白（tab 行与内容之间，2026-12-15 验收口径）：
                    // 只在 `MePage` 这一处定义，各分页内部不再各写一套 padding。
                    MePage {
                        MePageContent(
                            tab = MeTab.entries[page],
                            loggedIn = loggedIn,
                            checkInState = checkInState,
                            followVm = followVm,
                            blockVm = blockVm,
                            officialFilterEnabled = officialFilterEnabled,
                            onOfficialFilterEnabledChange = container.officialBlockStore::setEnabled,
                            itemStoreVm = itemStoreVm,
                            itemInventoryVm = itemInventoryVm,
                            selfUid = container.accountRepository.cachedUid,
                            onNeedLogin = onNeedLogin,
                            onOpenTopic = onOpenTopic,
                            onOpenUser = onOpenUser,
                            onMessage = { msg -> scope.launch { snackbar.showSnackbar(msg) } },
                            resolveUid = { name ->
                                runCatching { searchRepository.resolveUidByUsername(name) }.getOrNull()
                            },
                            onSign = { checkInVm.sign() },
                            onCompleteMission = { checkInVm.complete(it) },
                            onAutoCheckIn = { checkInVm.setAutoCheckIn(it) },
                            onAutoMission = { checkInVm.setAutoMission(it) },
                            onRetry = { checkInVm.refresh() },
                        )
                    }
                }
            }
        }
    }
}

/**
 * 6 个分页，顺序：签到与任务 / 关注动态 / 关注列表 / 屏蔽管理 / 道具商店 / 道具背包。
 *
 * 顺序与标题抽成可测的纯列表（[meTabTitles]），分页分流里只按枚举取值。
 */
internal enum class MeTab(val title: String) {
    CHECK_IN_MISSION("签到与任务"),
    DYNAMICS("关注动态"),
    LIST("关注列表"),
    BLOCK("屏蔽管理"),
    STORE("道具商店"),
    INVENTORY("道具背包"),
}

/** 分页标题有序列表（供 JVM 单测核验合并后的 tab 顺序与数量）。 */
internal fun meTabTitles(): List<String> = MeTab.entries.map { it.title }

/** 签到与任务合并分页的状态分流：转圈 / 未登录 / 失败重试 / 正常嵌入块。 */
@Composable
private fun CheckInMissionPanel(
    state: com.nga.next.viewmodel.CheckInUiState,
    onSign: () -> Unit,
    onCompleteMission: (Long) -> Unit,
    onAutoCheckIn: (Boolean) -> Unit,
    onAutoMission: (Boolean) -> Unit,
    onRetry: () -> Unit,
    onNeedLogin: () -> Unit,
) {
    when {
        state.loading && state.status == null -> CenterLoading()

        state.needLogin -> MeLoginHint(onNeedLogin = onNeedLogin)

        state.error != null && state.status == null -> ErrorPanel(
            message = state.error.orEmpty(),
            onRetry = onRetry,
        )

        else -> CheckInMissionTabContent(
            state = state,
            onSign = onSign,
            onCompleteMission = onCompleteMission,
            onAutoCheckIn = onAutoCheckIn,
            onAutoMission = onAutoMission,
        )
    }
}

@Composable
private fun CenterLoading() {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) { CircularProgressIndicator() }
}

@Composable
private fun ErrorPanel(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(text = message, color = MaterialTheme.colorScheme.error)
        TextButton(onClick = onRetry) { Text("重试") }
    }
}

/** 「我的」分页内容分流：窄屏 pager 与宽屏右栏共用这一份。 */
@Composable
private fun MePageContent(
    tab: MeTab,
    loggedIn: Boolean,
    checkInState: CheckInUiState,
    followVm: FollowViewModel,
    blockVm: MeBlockViewModel,
    officialFilterEnabled: Boolean = true,
    onOfficialFilterEnabledChange: (Boolean) -> Unit = {},
    itemStoreVm: ItemStoreViewModel,
    itemInventoryVm: ItemInventoryViewModel,
    selfUid: Long?,
    onNeedLogin: () -> Unit,
    onOpenTopic: (Long) -> Unit,
    onOpenUser: (Long) -> Unit,
    onMessage: (String) -> Unit,
    resolveUid: suspend (String) -> Long?,
    onSign: () -> Unit,
    onCompleteMission: (Long) -> Unit,
    onAutoCheckIn: (Boolean) -> Unit,
    onAutoMission: (Boolean) -> Unit,
    onRetry: () -> Unit,
) {
    when (tab) {
        MeTab.CHECK_IN_MISSION -> if (loggedIn) {
            CheckInMissionPanel(
                state = checkInState,
                onSign = onSign,
                onCompleteMission = onCompleteMission,
                onAutoCheckIn = onAutoCheckIn,
                onAutoMission = onAutoMission,
                onRetry = onRetry,
                onNeedLogin = onNeedLogin,
            )
        } else {
            MeLoginHint(onNeedLogin = onNeedLogin)
        }

        MeTab.DYNAMICS -> if (loggedIn) {
            MeFollowDynamicsContent(followVm, onOpenTopic)
        } else {
            MeLoginHint(onNeedLogin = onNeedLogin, detail = "登录账号后，即可查看关注的人发布的动态。")
        }

        MeTab.LIST -> if (loggedIn) {
            MeFollowUserContent(followVm, onOpenUser)
        } else {
            MeLoginHint(onNeedLogin = onNeedLogin, detail = "登录账号后，即可查看与管理关注列表。")
        }

        MeTab.BLOCK -> if (loggedIn) {
            MeBlockContent(
                vm = blockVm,
                onNeedLogin = onNeedLogin,
                onOpenUser = onOpenUser,
                onMessage = onMessage,
                resolveUid = resolveUid,
                filterEnabled = officialFilterEnabled,
                onFilterEnabledChange = onOfficialFilterEnabledChange,
            )
        } else {
            MeLoginHint(onNeedLogin = onNeedLogin, detail = "登录账号后，即可查看与管理屏蔽的用户和关键词。")
        }

        MeTab.STORE -> ItemStoreScreen(
            vm = itemStoreVm,
            onNeedLogin = onNeedLogin,
            selfUid = selfUid,
        )

        MeTab.INVENTORY -> ItemInventoryScreen(
                            vm = itemInventoryVm,
                            onNeedLogin = onNeedLogin,
                            selfUid = selfUid,
                        )
    }
}

/** 16.9 宽屏双栏左栏：「我的」分页竖排 rail，选中态高亮。 */
@Composable
private fun MeRail(
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        MeTab.entries.forEachIndexed { index, tab ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelect(index) }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = tab.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = if (selected == index) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    style = if (selected == index) {
                        MaterialTheme.typography.titleSmall
                    } else {
                        MaterialTheme.typography.bodyLarge
                    },
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        }
    }
}
