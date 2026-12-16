package com.nga.next.routes

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nga.next.app.AppContainer
import com.nga.next.ui.components.NgaCommonMenuButton
import com.nga.next.ui.components.NgaIcons
import com.nga.next.ui.settings.AccountManagerTab
import com.nga.next.ui.settings.EnhancementsTab
import com.nga.next.ui.settings.GlobalPropertyTab
import com.nga.next.ui.settings.ReleaseTab
import com.nga.next.viewmodel.SettingsViewModel
import kotlinx.coroutines.launch

/**
 * 设置页容器（对齐 nga-kot `MainSettingFragment`）：四个分页 ——
 * 全局配置 / 账号管理 / 版本升级 / 增强功能。
 *
 * 默认停「账号管理」：旧 App `viewPager2.currentItem = 1`，这里用 [rememberSaveable] 记住
 * 选中页，配置变更或进程恢复后不被打回第一页。
 *
 * 本轮把本屏从「只点 tab」升级为「tab + 横向手势」双通道，对齐 Material3 `TabRow + HorizontalPager`
 * 的常规做法：点 tab 滚到对应页，横向滑页反向更新选中态。
 *
 * 行为变化：`HorizontalPager` 会预组合相邻页（默认前后各一页），相邻页的内容会提前进入组合；
 * 本屏各页内部若有进入即加载的逻辑，会随预组合提前触发，需真机验收。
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
     * 初始分页（0 全局配置 / 1 账号管理 / 2 版本升级 / 3 增强功能），默认 1（账号管理，与旧 App 一致）。
     *
     * B1.9 启动检查发现新版本时，宿主直接落「版本升级」页（传 2），省掉用户自己翻 tab。
     */
    initialTab: Int = 1,
    /** B2.7 / B3.5：打开屏蔽列表管理页（宿主路由到 `Screen.BlockList`）。 */
    onOpenBlockList: () -> Unit = {},
) {
    val vm: SettingsViewModel = viewModel { SettingsViewModel(container.storageRepository) }
    val state by vm.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    // 选中页以 pagerState 为真值；rememberSaveable 只做初始页恢复，落定后回写保存态。
    var savedIndex by rememberSaveable { mutableIntStateOf(initialTab) }
    val pagerState = rememberPagerState(initialPage = savedIndex, pageCount = { 4 })
    val scope = rememberCoroutineScope()

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collect { savedIndex = it }
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            vm.consumeMessage()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("设置") },
                actions = {
                    IconButton(onClick = { vm.refresh() }) {
                        Icon(NgaIcons.Refresh, contentDescription = "刷新缓存占用")
                    }
                    // 通用菜单的提醒 / 私信 / 收藏夹等跳转在本容器没有路由回调，按约定留空标「待接入」。
                    NgaCommonMenuButton()
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            TabRow(selectedTabIndex = pagerState.currentPage) {
                Tab(
                    selected = pagerState.currentPage == 0,
                    onClick = { scope.launch { pagerState.animateScrollToPage(0) } },
                    text = { Text("全局配置") },
                )
                Tab(
                    selected = pagerState.currentPage == 1,
                    onClick = { scope.launch { pagerState.animateScrollToPage(1) } },
                    text = { Text("账号管理") },
                )
                Tab(
                    selected = pagerState.currentPage == 2,
                    onClick = { scope.launch { pagerState.animateScrollToPage(2) } },
                    text = { Text("版本升级") },
                )
                Tab(
                    selected = pagerState.currentPage == 3,
                    onClick = { scope.launch { pagerState.animateScrollToPage(3) } },
                    text = { Text("增强功能") },
                )
            }
            HorizontalPager(state = pagerState, modifier = Modifier.weight(1f)) { page ->
                when (page) {
                    0 -> GlobalPropertyTab(
                        container = container,
                        state = state,
                        vm = vm,
                        // 「关于 → 版本升级 → 打开」直接切到 tab 2（本页自带版本升级分页，
                        // 不再单独开一级路由，避免设置里出现两套「版本升级」入口）
                        onOpenRelease = { scope.launch { pagerState.animateScrollToPage(2) } },
                    )
                    1 -> AccountManagerTab(container)
                    2 -> ReleaseTab(container)
                    else -> EnhancementsTab(onOpenBlockList = onOpenBlockList)
                }
            }
        }
    }
}
