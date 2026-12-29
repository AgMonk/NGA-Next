package com.nga.next.routes

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.ui.components.NgaCommonMenuButton
import com.nga.next.ui.components.NgaIcons
import com.nga.next.ui.settings.AccountManagerTab
import com.nga.next.ui.settings.AppearanceTab
import com.nga.next.ui.settings.BehaviorTab
import com.nga.next.ui.settings.CacheTab
import com.nga.next.ui.settings.EnhancementsTab
import com.nga.next.ui.settings.ReleaseTab
import com.nga.next.ui.theme.AdaptiveTwoPane
import com.nga.next.ui.theme.PaneMode
import com.nga.next.ui.theme.rememberPaneMode
import com.nga.next.viewmodel.SettingsUiState
import com.nga.next.viewmodel.SettingsViewModel
import kotlinx.coroutines.launch

/**
 * 设置页容器（对齐 nga-kot `MainSettingFragment`）：六个分页 ——
 * 行为 / 账号 / 版本升级 / 界面 / 缓存 / 增强。
 *
 * 索引约定（既有调用兼容，不要随意挪动）：
 * - `initialTab = 1` → 账号（默认，与旧 App `viewPager2.currentItem = 1` 一致）；
 * - `initialTab = 2` → 版本升级（B1.9 启动检查发现新版本时，宿主直接落这一页）。
 *
 * 本轮把原「全局配置」按语义拆开：交互行为 / 渲染归 [BehaviorTab]，外观配色归 [AppearanceTab]，
 * 缓存占用与清理独立成 [CacheTab]；原全局配置里「版本升级 → 打开」的跳转入口已移除（版本升级分页本身保留）。
 *
 * 本屏各页内部若有进入即加载的逻辑，会随 `HorizontalPager` 的预组合提前触发，需真机验收。
 *
 * 为什么不渲染返回箭头：本页是底部 tab 根页（见 `HomeScreen`），旧 App 的设置页同样没有返回箭头；
 * [onBack] 保留只是为了兼容现有调用，根页场景下不触发。各页内容落在 `ui/settings/` 下，
 * 本文件只做容器与顶栏。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    container: AppContainer,
    onBack: () -> Unit,
    /**
     * 初始分页（0 行为 / 1 账号 / 2 版本升级 / 3 界面 / 4 缓存 / 5 增强），
     * 默认 1（账号，与旧 App 一致）。
     */
    initialTab: Int = 1,
    /**
     * 未登录引导跳入（`Screen.Settings.from != null`）时置 true：本页的 tab 记忆来自上次停留
     * （SaveableStateHolder），这里无视记忆直接落到 [initialTab]，保证一定看到「设置-账号」。
     */
    forceInitialTab: Boolean = false,
    /** 顶栏显示返回箭头（二级页压栈进入时）；作为底栏 tab 根页进入时为 false（旧 App 设置页无返回键）。 */
    showBack: Boolean = false,
    /** 账号页「网页登录」走新路由打开（宿主路由到 `Screen.WebLogin`），不再内嵌 WebView 屏。 */
    onOpenWebLogin: () -> Unit = {},
    /** 增强页「表情包」入口：打开独立表情包管理页（宿主路由到 `Screen.EmojiConfig`）；未接路由时给空 lambda。 */
    onOpenEmojiConfig: () -> Unit = {},
    /** 增强页「额外屏蔽名单（用户 / 关键字）」入口（A04）：宿主路由到 `Screen.ExtraBlock`。 */
    onOpenExtraBlock: () -> Unit = {},
    /** 增强页「更多屏蔽（主题 / 版面 / 关键词）」入口（B2.7 / B3.5）：宿主路由到 `Screen.BlockList`。 */
    onOpenBlockList: () -> Unit = {},
    /** 增强页「回复历史」入口（A09 / B1.6）：宿主路由到 `Screen.ReplyHistory`。 */
    onOpenReplyHistory: () -> Unit = {},
    /** 增强页「举报记录」入口（A10 / B1.7）：宿主路由到 `Screen.ReportHistory`。 */
    onOpenReportHistory: () -> Unit = {},
    /** 通用菜单「提醒」入口（宿主挂 `Screen.Notices`）。 */
    onNotices: (() -> Unit)? = null,
    /** 通用菜单「私信」入口（宿主挂 `Screen.Messages`）。 */
    onMessages: (() -> Unit)? = null,
    /** 通用菜单「收藏夹」入口（宿主挂 `Screen.Favorites`）。 */
    onFavorites: (() -> Unit)? = null,
    /** 通用菜单「主题历史」入口（宿主挂 `Screen.TopicHistory`）。 */
    onTopicHistory: (() -> Unit)? = null,
    /** 通用菜单「找人」入口（宿主挂 `Screen.Search(initialTab = 2)` 搜人页）。 */
    onFindUser: (() -> Unit)? = null,
    /** 通用菜单「回复历史」入口（A09 / B1.6）。 */
    onReplyHistory: (() -> Unit)? = null,
    /** 通用菜单「举报记录」入口（A10 / B1.7）。 */
    onReportHistory: (() -> Unit)? = null,
    /** 通用菜单「Base64转换器」入口：宿主跳独立 Base64 路由页。 */
    onOpenBase64: (() -> Unit)? = null,
    /** 增强页「匿名识破」历史入口（A20）；宿主路由到 `Screen.AnonymousReveal`。 */
    onOpenAnonymousReveal: () -> Unit = {},
    /** 增强页「用户画像分析」入口（A21）；宿主路由到 `Screen.ProfileAnalysis`。 */
    onOpenProfileAnalysis: () -> Unit = {},
    /** 更新页「配置代理地址列表」入口；宿主路由到 `Screen.ProxyConfig`。 */
    onOpenProxyConfig: () -> Unit = {},
) {
    val vm: SettingsViewModel = viewModel { SettingsViewModel(container.storageRepository) }
    val state by vm.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    // 选中页以 pagerState 为真值；rememberSaveable 只做初始页恢复，落定后回写保存态。
    var savedIndex by rememberSaveable { mutableIntStateOf(initialTab) }
    val pagerState = rememberPagerState(initialPage = savedIndex, pageCount = { 6 })
    val scope = rememberCoroutineScope()

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collect { index ->
            savedIndex = index
            // 滑到「缓存」分页（索引 4）时补刷一次占用，覆盖设置页内 tab 切换、子树不重挂的场景。
            if (index == 4) vm.refresh()
        }
    }

    // 登录引导跳入：pagerState 会被 rememberSaveable 恢复到上次停留的分页，这里强制落回初始分页。
    LaunchedEffect(Unit) {
        if (forceInitialTab && pagerState.currentPage != initialTab) {
            pagerState.scrollToPage(initialTab)
        }
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            vm.consumeMessage()
        }
    }

    // 进入设置页（含从正文/列表返回重挂）重新拉一次占用快照：VM 跨路由保留，init 只跑一次，
    // 否则浏览产生新缓存后切回缓存 tab 仍显示上次的旧值。
    LaunchedEffect(Unit) { vm.refresh() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("设置") },
                navigationIcon = {
                    if (showBack) {
                        IconButton(onClick = onBack) {
                            Icon(NgaIcons.ArrowBack, contentDescription = "返回")
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { vm.refresh() }) {
                        Icon(NgaIcons.Refresh, contentDescription = "刷新缓存占用")
                    }
                    // 通用菜单的提醒 / 私信 / 收藏夹等跳转在本容器没有路由回调，按约定留空标「待接入」。
                    NgaCommonMenuButton(
                        onNotices = onNotices,
                        onMessages = onMessages,
                        onFavorites = onFavorites,
                        onTopicHistory = onTopicHistory,
                        onFindUser = onFindUser,
                        onReplyHistory = onReplyHistory,
                        onReportHistory = onReportHistory,
                        onOpenBase64 = onOpenBase64,
                    )
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            val dual = rememberPaneMode() == PaneMode.DOUBLE
            if (dual) {
                // 16.9 宽屏双栏：左侧分页 rail + 右侧当前分页内容；pagerState 仍是真值，横向手势翻页不受影响。
                AdaptiveTwoPane(
                    modifier = Modifier.fillMaxSize(),
                    splitRatio = 0.2f,
                    primary = { railModifier ->
                        SettingsRail(
                            titles = settingsTabTitles,
                            selected = pagerState.currentPage,
                            onSelect = { index -> scope.launch { pagerState.animateScrollToPage(index) } },
                            modifier = railModifier,
                        )
                    },
                    secondary = { contentModifier ->
                        HorizontalPager(
                            state = pagerState,
                            modifier = contentModifier,
                            // 内容不满一屏的分页（如「更新」在「已是最新」时）要贴顶，不能垂直居中。
                            verticalAlignment = Alignment.Top,
                        ) { page ->
                            SettingsPageContent(
                                page = page,
                                container = container,
                                state = state,
                                vm = vm,
                                onOpenWebLogin = onOpenWebLogin,
                                onOpenEmojiConfig = onOpenEmojiConfig,
                                onOpenExtraBlock = onOpenExtraBlock,
                                onOpenBlockList = onOpenBlockList,
                                onOpenReplyHistory = onOpenReplyHistory,
                                onOpenReportHistory = onOpenReportHistory,
                                onOpenAnonymousReveal = onOpenAnonymousReveal,
                                onOpenProfileAnalysis = onOpenProfileAnalysis,
                                onOpenProxyConfig = onOpenProxyConfig,
                            )
                        }
                    },
                )
            } else {
                TabRow(selectedTabIndex = pagerState.currentPage) {
                    Tab(
                        selected = pagerState.currentPage == 0,
                        onClick = { scope.launch { pagerState.animateScrollToPage(0) } },
                        text = { Text("行为") },
                    )
                    Tab(
                        selected = pagerState.currentPage == 1,
                        onClick = { scope.launch { pagerState.animateScrollToPage(1) } },
                        text = { Text("账号") },
                    )
                    Tab(
                        selected = pagerState.currentPage == 2,
                        onClick = { scope.launch { pagerState.animateScrollToPage(2) } },
                        text = { Text("更新") },
                    )
                    Tab(
                        selected = pagerState.currentPage == 3,
                        onClick = { scope.launch { pagerState.animateScrollToPage(3) } },
                        text = { Text("界面") },
                    )
                    Tab(
                        selected = pagerState.currentPage == 4,
                        onClick = { scope.launch { pagerState.animateScrollToPage(4) } },
                        text = { Text("缓存") },
                    )
                    Tab(
                        selected = pagerState.currentPage == 5,
                        onClick = { scope.launch { pagerState.animateScrollToPage(5) } },
                        text = { Text("增强") },
                    )
                }
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.weight(1f),
                    // 同宽屏右栏：分页内容不满一屏时贴顶（否则「更新」页会被 pager 垂直居中）。
                    verticalAlignment = Alignment.Top,
                ) { page ->
                    SettingsPageContent(
                        page = page,
                        container = container,
                        state = state,
                        vm = vm,
                        onOpenWebLogin = onOpenWebLogin,
                        onOpenEmojiConfig = onOpenEmojiConfig,
                        onOpenExtraBlock = onOpenExtraBlock,
                        onOpenBlockList = onOpenBlockList,
                        onOpenReplyHistory = onOpenReplyHistory,
                        onOpenReportHistory = onOpenReportHistory,
                        onOpenAnonymousReveal = onOpenAnonymousReveal,
                        onOpenProfileAnalysis = onOpenProfileAnalysis,
                        onOpenProxyConfig = onOpenProxyConfig,
                    )
                }
            }
        }
    }
}

/** 设置分页标题有序列表（索引与既有调用约定一致，不要挪动）。 */
private val settingsTabTitles = listOf("行为", "账号", "更新", "界面", "缓存", "增强")

/** 设置分页内容分流：窄屏 pager 与宽屏右栏共用这一份。 */
@Composable
private fun SettingsPageContent(
    page: Int,
    container: AppContainer,
    state: SettingsUiState,
    vm: SettingsViewModel,
    onOpenWebLogin: () -> Unit,
    onOpenEmojiConfig: () -> Unit,
    onOpenExtraBlock: () -> Unit,
    onOpenBlockList: () -> Unit = {},
    onOpenReplyHistory: () -> Unit,
    onOpenReportHistory: () -> Unit,
    onOpenAnonymousReveal: () -> Unit = {},
    onOpenProfileAnalysis: () -> Unit = {},
    onOpenProxyConfig: () -> Unit = {},
) {
    when (page) {
        0 -> BehaviorTab()
        1 -> AccountManagerTab(container, onOpenWebLogin = onOpenWebLogin)
        2 -> ReleaseTab(container, onOpenProxyConfig = onOpenProxyConfig)
        3 -> AppearanceTab()
        4 -> CacheTab(state = state, vm = vm)
        else -> EnhancementsTab(
            onOpenEmojiConfig = onOpenEmojiConfig,
            onOpenExtraBlock = onOpenExtraBlock,
            onOpenBlockList = onOpenBlockList,
            onOpenReplyHistory = onOpenReplyHistory,
            onOpenReportHistory = onOpenReportHistory,
            onOpenAnonymousReveal = onOpenAnonymousReveal,
            onOpenProfileAnalysis = onOpenProfileAnalysis,
        )
    }
}

/** 16.9 宽屏双栏左栏：设置分页竖排 rail，选中态高亮；点击与顶部 tab 同一套 pager 跳转。 */
@Composable
private fun SettingsRail(
    titles: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        titles.forEachIndexed { index, title ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelect(index) }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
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
