package com.nga.next.routes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.data.AppIpLocations
import com.nga.next.data.DefaultUserRepository
import com.nga.next.ui.components.NgaCommonMenuButton
import com.nga.next.ui.components.NgaIcons
import com.nga.next.ui.user.IpLocationPanel
import com.nga.next.ui.user.ListTabs
import com.nga.next.ui.user.PagerRow
import com.nga.next.ui.user.ProfileHeaderCard
import com.nga.next.ui.user.SignaturePanel
import com.nga.next.ui.user.UserTopicRow
import com.nga.next.ui.user.formatVersion
import com.nga.next.viewmodel.UserListTab
import com.nga.next.viewmodel.UserUiState
import com.nga.next.viewmodel.UserViewModel
import com.nga.webapi.api.UserApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * 用户中心（B5.1 三分页骨架，对齐 nga-kot `UserCenterActivity`）：
 *
 * 顶栏标题 = 用户名，左上返回；actions = 刷新 + 通用菜单（收藏夹入口接回调，其余待接入）。
 * 主体三页：**基础信息**（概要卡 + 主题/回复/最近列表）、**签名**（BBCode 展示；仅本人可进编辑页写回）、
 * **IP 轨迹**（属地快照时间线）；页面底部居中显示「数据版本：<取回时间>」。
 *
 * 概要与列表失败互不影响；Loading / Error / needLogin 三态保留，错误态居中提示 + 重试。
 * 依赖在 VM 工厂自建（AppContainer 未加字段，导航挂载由 HomeScreen 统一合并）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserScreen(
    container: AppContainer,
    uid: Long,
    onBack: () -> Unit,
    onOpenTopic: (Long) -> Unit = {},
    /** 8.10 用户收藏夹（只读）：从通用菜单进。 */
    onOpenFavorites: (Long) -> Unit = {},
    /**
     * 2.4 编辑签名：开独立编辑页（`Screen.SignatureEdit`），只对本人可用。
     *
     * 第二个参数是本页已读到的 BBCode 原文（`null` = 本页还没读到），编辑页拿它当初始值，
     * 就省掉一次读请求；传 `null` 时编辑页自己读。
     */
    onEditSignature: (Long, String?) -> Unit = { _, _ -> },
) {
    val vm: UserViewModel = viewModel(key = "user-$uid") {
        UserViewModel(
            repo = DefaultUserRepository(
                UserApi(container.ngaClient),
                container.accountApi,
                com.nga.webapi.api.FollowApi(container.ngaClient),
            ),
            selfUidProvider = { container.accountRepository.cachedUid },
            accountApi = container.accountApi,
            ipLocation = AppIpLocations,
        )
    }
    val state by vm.uiState.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    // 签名编辑（2.4）：仅本人用户中心可进，点按钮走独立编辑页（宿主路由），不再用弹窗
    var signatureOverride by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(uid) {
        vm.load(uid)
        // 切到别人的资料时清掉上一份本地覆盖，避免串签名
        signatureOverride = null
    }

    // 7.7 IP 属地数据源装一次（与正文页同一套缓存；未进过正文页直接进用户中心时这里兜底装上）
    remember(container) {
        UserApi(container.ngaClient).let { userApi ->
            AppIpLocations.install { uid -> userApi.ipLocation(uid) }
        }
    }

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            vm.consumeMessage()
        }
    }

    // 三页选中态：rememberSaveable 保留（页面重建 / 旋转后不丢当前页）
    val tabTitles = listOf("基础信息", "签名", "IP轨迹")
    val selectedTab = rememberSaveable { mutableIntStateOf(0) }
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { tabTitles.size })

    // TabRow 点击 ↔ 滑动翻页双向同步
    LaunchedEffect(pagerState.currentPage) { selectedTab.intValue = pagerState.currentPage }
    LaunchedEffect(selectedTab.intValue) {
        if (pagerState.currentPage != selectedTab.intValue) pagerState.scrollToPage(selectedTab.intValue)
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    val name = (state as? UserUiState.Ready)?.user?.username
                    Text(
                        name?.takeIf { it.isNotBlank() } ?: "UID $uid",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = { TextButton(onClick = onBack) { Text("返回") } },
                actions = {
                    IconButton(onClick = { vm.load(uid, force = true) }) {
                        Icon(NgaIcons.Refresh, contentDescription = "刷新")
                    }
                    // 本屏能接的只有收藏夹；提醒/私信/历史等回调未挂，菜单内标「待接入」
                    NgaCommonMenuButton(onFavorites = { onOpenFavorites(uid) })
                },
            )
        },
    ) { padding ->
        when (val s = state) {
            UserUiState.Loading -> Column(
                modifier = Modifier.padding(padding).fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) { CircularProgressIndicator() }

            is UserUiState.Error -> Column(
                modifier = Modifier.padding(padding).fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    s.message,
                    color = if (s.needLogin) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.error,
                )
                TextButton(onClick = { vm.load(uid, force = true) }) { Text("重试") }
                TextButton(onClick = onBack) { Text("返回") }
            }

            is UserUiState.Ready -> Column(
                modifier = Modifier.padding(padding).fillMaxSize(),
            ) {
                TabRow(selectedTabIndex = selectedTab.intValue) {
                    tabTitles.forEachIndexed { index, title ->
                        Tab(
                            selected = selectedTab.intValue == index,
                            onClick = { selectedTab.intValue = index },
                            text = { Text(title, maxLines = 1) },
                        )
                    }
                }

                HorizontalPager(state = pagerState, modifier = Modifier.weight(1f)) { page ->
                    when (page) {
                        0 -> BaseInfoContent(
                            state = s,
                            selfUid = container.accountRepository.cachedUid,
                            onToggleFollow = { vm.toggleFollow(s.user.uid, !s.user.isFollowed) },
                            onOpenTopic = onOpenTopic,
                            vm = vm,
                            scope = scope,
                            listState = listState,
                        )
                        1 -> SignaturePanel(
                            state = s,
                            selfUid = container.accountRepository.cachedUid,
                            signatureOverride = signatureOverride,
                            // 2.4 改版：编辑签名开独立页面（宿主路由），不再用弹窗。
                            // 把本页**已读到的 BBCode 原文**带过去，避免编辑页再发一次读请求
                            // （实测该读接口会概率性回 HTML 异常页，能省一次就省一次）
                            onEdit = { onEditSignature(uid, s.signature) },
                        )
                        else -> IpLocationPanel(s.ipRecords)
                    }
                }

                // 底部「数据版本」：取本次概要请求的本地取回时间（对齐 nga-kot tv_timestamp）
                Text(
                    text = "数据版本：${formatVersion(s.dataVersion)}",
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    // 签名编辑已改为独立页面（Screen.SignatureEdit）：本页只负责把入口抛给宿主
}

// ==================== 基础信息页（概要卡 + 主题/回复/最近列表） ====================

@Composable
private fun BaseInfoContent(
    state: UserUiState.Ready,
    selfUid: Long?,
    onToggleFollow: () -> Unit,
    onOpenTopic: (Long) -> Unit,
    vm: UserViewModel,
    scope: CoroutineScope,
    listState: LazyListState,
) {
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
        item { ProfileHeaderCard(state, selfUid, onToggleFollow) }
        item { ListTabs(state, onSwitch = { vm.switchTab(it) }) }

        if (state.list.loading) {
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) { CircularProgressIndicator() }
            }
        }
        state.list.error?.let { err ->
            item {
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
        items(state.list.items, key = { "${it.tid}-${it.hitPid ?: 0}" }) { topic ->
            UserTopicRow(topic, onClick = { onOpenTopic(topic.tid) })
            HorizontalDivider()
        }
        // 8.11 最近主题整份返回，没有翻页
        if (state.list.tab != UserListTab.RECENT) {
            item {
                PagerRow(
                    page = state.list.page,
                    hasPrev = state.list.hasPrev,
                    hasNext = state.list.hasNext,
                    onPrev = {
                        vm.gotoPage(state.list.page - 1)
                        scope.launch { listState.scrollToItem(0) }
                    },
                    onNext = {
                        vm.gotoPage(state.list.page + 1)
                        scope.launch { listState.scrollToItem(0) }
                    },
                )
            }
        }
    }
}
