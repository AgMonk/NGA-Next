package com.nga.next.routes

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.data.BlockEntry
import com.nga.next.ui.components.NgaCommonMenuButton
import com.nga.next.ui.components.NgaIcons
import com.nga.next.ui.components.SelfAvatar
import com.nga.next.ui.forum.ForumFavorPanel
import com.nga.next.ui.forum.ForumGroupList
import com.nga.next.ui.forum.clampPrimaryTab
import com.nga.next.ui.forum.nextResetEpoch
import com.nga.next.ui.theme.AdaptiveTwoPane
import com.nga.next.ui.theme.PaneMode
import com.nga.next.ui.theme.rememberPaneMode
import com.nga.next.viewmodel.BlockListViewModel
import com.nga.next.viewmodel.ForumFavorUiState
import com.nga.next.viewmodel.ForumFavorViewModel
import com.nga.next.viewmodel.ForumIndexUiState
import com.nga.next.viewmodel.ForumIndexViewModel
import com.nga.webapi.model.ForumGroup

/**
 * 社区页：版面索引（D21，`nuke.php?__lib=nga_index&__act=get_all_forums`）+ 收藏版面。
 *
 * 结构对齐 nga-kot `MainCommunityFragment`：顶栏（左头像、右搜索/通用菜单）→ 一级 tab。
 * tab0「收藏版面」（旧 App `MainFavorForumFragment`），其后是**接口返回的每个 ForumGroup
 * 各一页**（旧 App `MainForumEntryGroupFragment`；接口回来后 `notifyItemRangeInserted(1, n)`
 * 追加）——中间没有「全部版面」这一层。分组较多时一级 tab 横向可滚动（ScrollableTabRow），
 * 组内子组提升为二级 tab + HorizontalPager（有意偏离 D35，详见 `ForumGroupContent` KDoc），
 * tab 页内是 3 列入口网格（图标在上、名称在下）。合集条目带 `stid`，点进去照样走主题列表，
 * 只是 `fid` 可能没有（传 0）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForumIndexScreen(
    container: AppContainer,
    modifier: Modifier = Modifier,
    onOpenForum: (Long, Long?, String) -> Unit,
    onAccount: () -> Unit,
    /** 11.x 搜索入口（旧 App 挂在 toolbar 菜单 `search.xml`，不占 tab）。 */
    onSearch: () -> Unit = {},
    /** 通用菜单「找人」入口：直达搜索页「搜人」标签；默认退回普通搜索。 */
    onFindUser: () -> Unit = onSearch,
    /** 顶栏链接按钮：读取剪贴板里的官方链接并在本应用内打开。 */
    onOpenClipboardLink: () -> Unit = {},
    /** 10.1/10.2 收藏夹入口（进通用菜单 `common_menu.xml`）。 */
    onFavorites: () -> Unit = {},
    /** B1.5 / A11 主题浏览历史入口（进通用菜单，旧 App 同位置）。 */
    onTopicHistory: () -> Unit = {},
    /** A09 / B1.6：通用菜单「回复历史」入口（宿主挂 `Screen.ReplyHistory`）。 */
    onReplyHistory: (() -> Unit)? = null,
    /** A10 / B1.7：通用菜单「举报记录」入口（宿主挂 `Screen.ReportHistory`）。 */
    onReportHistory: (() -> Unit)? = null,
    /** 通用菜单「Base64转换器」入口：宿主跳独立 Base64 路由页。 */
    onOpenBase64: (() -> Unit)? = null,
    /**
     * 8.12 / 10.8 关注与关注动态入口。
     * 本屏通用菜单未挂该项，参数保留以兼容 HomeScreen 的既有调用，不增删签名。
     */
    @Suppress("UNUSED_PARAMETER") onFollows: () -> Unit = {},
    /** 9.1–9.4 提醒消息入口（进通用菜单）。 */
    onNotices: () -> Unit = {},
    /** 9.5–9.7 私信入口（进通用菜单）。 */
    onMessages: () -> Unit = {},
    /** 15.2 左上角头像：点自己进用户中心，未登录 → 账号页。 */
    onOpenSelf: (Long) -> Unit = {},
) {
    val vm: ForumIndexViewModel = viewModel {
        ForumIndexViewModel(container.forumIndexRepository)
    }
    val state by vm.uiState.collectAsStateWithLifecycle()
    // 收藏版面 tab 的数据源是 3.4/10.7 的 forum_favor2，和版面索引各走各的。
    // key 里带当前账号：未登录建的是「需要登录」VM（不发请求），登录 / 切号后换成新 VM 重新拉取。
    val activeUid by container.accountRepository.activeUid.collectAsState(
        initial = container.accountRepository.cachedUid,
    )
    val favorVm: ForumFavorViewModel = viewModel(key = "forum-favor-${activeUid ?: 0}") {
        ForumFavorViewModel(
            loadFavor = { container.forumApi.favorList() },
            selfUidProvider = { activeUid },
        )
    }
    val favorState by favorVm.uiState.collectAsStateWithLifecycle()

    // B2.7 本地屏蔽规则：社区页分组网格与收藏版面网格按规则隐藏 / 置灰 / 占位。
    val blockVm: BlockListViewModel = viewModel(key = "forum-block") {
        BlockListViewModel(container.blockStore)
    }
    val blockState by blockVm.uiState.collectAsStateWithLifecycle()

    // 一级 tab：0 = 收藏版面，1..n = 接口返回的各 ForumGroup；
    // 刷新后分组数可能变少，选中项夹回合法区间。
    var tabIndex by remember { mutableIntStateOf(0) }

    // 复位纪元：每次切一级 tab（含切回收藏版面、分组之间互切）都递增一次；各分组的二级 tab
    // 凭此纪元复位到子组 0，不保留上次停留的子组。
    var groupResetEpoch by remember { mutableIntStateOf(0) }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                // 旧 App 首屏那个返回键点了只 finish()，这里换成当前账号头像（15.2）
                navigationIcon = {
                    SelfAvatar(
                        container = container,
                        onOpenSelf = onOpenSelf,
                        onNeedLogin = onAccount,
                    )
                },
                title = { Text("社区") },
                actions = {
                    // 粘贴剪贴板里的官方链接，直接在本应用内打开
                    IconButton(onClick = onOpenClipboardLink) {
                        Icon(NgaIcons.Link, contentDescription = "打开剪贴板链接")
                    }
                    // 搜索是 toolbar 菜单项（旧 App `search.xml`），不占 tab
                    IconButton(onClick = onSearch) {
                        Icon(NgaIcons.Search, contentDescription = "搜索")
                    }
                    // 提醒 / 私信 / 主题历史 / 收藏夹 / 找人等进通用菜单（旧 App `common_menu.xml`）
                    NgaCommonMenuButton(
                        onNotices = onNotices,
                        onMessages = onMessages,
                        onFavorites = onFavorites,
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
        when (val s = state) {
            ForumIndexUiState.Loading -> Column(
                modifier = Modifier.padding(padding).fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) { CircularProgressIndicator() }

            is ForumIndexUiState.Error -> Column(
                modifier = Modifier.padding(padding).fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(s.message, color = MaterialTheme.colorScheme.error)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextButton(onClick = { vm.refresh() }) { Text("重试") }
                    if (s.needLogin) TextButton(onClick = onAccount) { Text("去登录") }
                }
            }

            is ForumIndexUiState.Success -> {
                val groups = s.groups
                val selected = clampPrimaryTab(tabIndex, groups.size + 1)
                val dual = rememberPaneMode() == PaneMode.DOUBLE
                if (dual) {
                    // 16.9 宽屏双栏：左栏一级 tab 竖排 rail（收藏版面 + 各分组），右栏当前 tab 内容。
                    AdaptiveTwoPane(
                        modifier = Modifier.padding(padding).fillMaxSize(),
                        primary = { railModifier ->
                            ForumIndexRail(
                                groups = groups,
                                selected = selected,
                                onSelect = { index ->
                                    tabIndex = index
                                    groupResetEpoch = nextResetEpoch(groupResetEpoch)
                                },
                                modifier = railModifier,
                            )
                        },
                        secondary = { contentModifier ->
                            ForumIndexSelectedContent(
                                groups = groups,
                                selected = selected,
                                favorState = favorState,
                                onOpenForum = onOpenForum,
                                onRetry = { favorVm.load() },
                                onNeedLogin = onAccount,
                                rules = blockState.entries,
                                onMoveForum = favorVm::moveForum,
                                onResetOrder = favorVm::resetOrder,
                                groupEpoch = groupResetEpoch,
                                modifier = contentModifier,
                            )
                        },
                    )
                } else {
                    // 窄屏：原有顶部横向 TabRow / ScrollableTabRow + 内容，布局与行为保持不变。
                    Column(modifier = Modifier.padding(padding).fillMaxSize()) {
                        // 对齐旧 App TabLayout(tabMode=auto)：含收藏 tab 共 ≤3 个分组时固定均分，
                        // 分组多了才横向滚动（ScrollableTabRow），避免长组名把标题挤掉。
                        // tabs 内容直接作尾随 lambda 内联：接收者由 TabRow/ScrollableTabRow 的签名推断，
                        // 抽取成带 RowScope 接收者的局部 lambda 会被当成普通 () -> Unit 导致类型不匹配。
                        if (groups.size + 1 <= 3) {
                            TabRow(selectedTabIndex = selected) {
                                Tab(
                                    selected = selected == 0,
                                    onClick = { tabIndex = 0; groupResetEpoch = nextResetEpoch(groupResetEpoch) },
                                    text = { Text("收藏版面") },
                                )
                                groups.forEachIndexed { index, group ->
                                    Tab(
                                        selected = selected == index + 1,
                                        onClick = { tabIndex = index + 1; groupResetEpoch = nextResetEpoch(groupResetEpoch) },
                                        text = {
                                            Text(
                                                group.name.ifBlank { "分组 ${index + 1}" },
                                                maxLines = 1,
                                            )
                                        },
                                    )
                                }
                            }
                        } else {
                            ScrollableTabRow(
                                selectedTabIndex = selected,
                                edgePadding = 12.dp,
                                divider = {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                    )
                                },
                            ) {
                                Tab(
                                    selected = selected == 0,
                                    onClick = { tabIndex = 0; groupResetEpoch = nextResetEpoch(groupResetEpoch) },
                                    text = { Text("收藏版面") },
                                )
                                groups.forEachIndexed { index, group ->
                                    Tab(
                                        selected = selected == index + 1,
                                        onClick = { tabIndex = index + 1; groupResetEpoch = nextResetEpoch(groupResetEpoch) },
                                        text = {
                                            Text(
                                                group.name.ifBlank { "分组 ${index + 1}" },
                                                maxLines = 1,
                                            )
                                        },
                                    )
                                }
                            }
                        }
                        ForumIndexSelectedContent(
                            groups = groups,
                            selected = selected,
                            favorState = favorState,
                            onOpenForum = onOpenForum,
                            onRetry = { favorVm.load() },
                            onNeedLogin = onAccount,
                            rules = blockState.entries,
                            onMoveForum = favorVm::moveForum,
                            onResetOrder = favorVm::resetOrder,
                            groupEpoch = groupResetEpoch,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 16.9 宽屏双栏左栏：一级 tab 竖排列表（0 = 收藏版面，1..n = 各 ForumGroup）。
 * 选中态用主题色高亮；点击回调与窄屏顶部 tab 同一套（切 tab + 递增复位纪元）。
 */
@Composable
private fun ForumIndexRail(
    groups: List<ForumGroup>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(modifier = modifier.fillMaxSize()) {
        item(key = "favor") {
            ForumRailRow(
                title = "收藏版面",
                selected = selected == 0,
                onClick = { onSelect(0) },
            )
        }
        itemsIndexed(groups, key = { index, group -> "g-${group.id}-$index" }) { index, group ->
            ForumRailRow(
                title = group.name.ifBlank { "分组 ${index + 1}" },
                selected = selected == index + 1,
                onClick = { onSelect(index + 1) },
            )
        }
    }
}

/** 宽屏 rail 单行：标题 + 选中高亮，底部细分隔线。 */
@Composable
private fun ForumRailRow(title: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            style = if (selected) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyLarge,
        )
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
}

/**
 * 一级 tab 当前页内容：收藏版面面板 / 某个分组的二级 tab + 网格。
 * 窄屏顶部 tab 行与宽屏右栏共用这一份，避免两套分流逻辑。
 */
@Composable
private fun ForumIndexSelectedContent(
    groups: List<ForumGroup>,
    selected: Int,
    favorState: ForumFavorUiState,
    onOpenForum: (Long, Long?, String) -> Unit,
    onRetry: () -> Unit,
    onNeedLogin: () -> Unit,
    rules: List<BlockEntry>,
    onMoveForum: (Int, Int) -> Unit,
    onResetOrder: () -> Unit,
    groupEpoch: Int,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        if (selected == 0) {
            ForumFavorPanel(
                state = favorState,
                onOpenForum = onOpenForum,
                onRetry = onRetry,
                onNeedLogin = onNeedLogin,
                rules = rules,
                onMoveForum = onMoveForum,
                onResetOrder = onResetOrder,
            )
        } else {
            ForumGroupList(
                group = groups[selected - 1],
                onOpenForum = onOpenForum,
                rules = rules,
                groupEpoch = groupEpoch,
            )
        }
    }
}
