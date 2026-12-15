package com.nga.next.routes

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.nga.next.app.AppContainer
import com.nga.next.ui.account.AccountScreen
import com.nga.next.ui.components.MainTab
import com.nga.next.ui.components.NgaBottomBar

/**
 * 应用根：底部三个 tab（我的 / 社区 / 设置）+ 二级页（主题正文 / 版面列表 / 用户中心…），用状态切换。
 *
 * 首屏骨架照旧 App `activity_main.xml`（15.1）：`Toolbar + ViewPager2 + BottomNavigationView`，
 * 三个 tab 的顺序与旧 App 一致，默认停「社区」（旧 App `index = 1`）。
 * 底部栏只在 tab 根页显示，进二级页时收起——旧 App 的 ViewPager2 是整页切换，
 * 这里用同一套状态栈，二级页仍然压在 tab 之上。
 *
 * 首页是 D21 的真实版面索引（`nuke.php?__lib=nga_index&__act=get_all_forums`）。
 *
 * M1 后续换成 navigation3 的 `NavDisplay`，把这些路由变成真正的目的地并支持深链
 * （`nga://topic/<tid>`、`nga://forum/<fid>`）。
 */
@Composable
fun NgaAppRoot(container: AppContainer) {
    var screen by remember { mutableStateOf<Screen>(Screen.Home) }

    // 当前账号：底部「我的」要分辨「这是自己的用户中心」还是别人的（后者不算 tab 根页）
    val selfUid by container.accountRepository.activeUid
        .collectAsState(initial = container.accountRepository.cachedUid)

    // 系统返回键：二级页先回上一级，只在首页才交给系统退出。
    // 之前没有任何 BackHandler，二级页按 BACK 直接把 Activity 结束掉（真机踩过两次）。
    val parent = screen.parent()
    BackHandler(enabled = parent != null) { parent?.let { screen = it } }

    val tab = screen.tab(selfUid)

    Scaffold(
        bottomBar = {
            if (tab != null) {
                NgaBottomBar(
                    selected = tab,
                    onSelect = { target ->
                        screen = when (target) {
                            // 「我的」＝ 自己的用户中心；未登录先去账号页
                            MainTab.Me -> selfUid?.takeIf { it > 0 }?.let { Screen.User(it, Screen.Home) }
                                ?: Screen.Account
                            MainTab.Community -> Screen.Home
                            MainTab.Settings -> Screen.Settings
                        }
                    },
                )
            }
        },
    ) { padding ->
        Box(modifier = Modifier.padding(padding)) {
            when (val s = screen) {
                Screen.Account -> AccountScreen(container = container, onBack = { screen = Screen.Home })
                Screen.Settings -> SettingsScreen(container = container, onBack = { screen = Screen.Home })
                is Screen.Search -> SearchScreen(
                    container = container,
                    onBack = { screen = s.from },
                    onOpenTopic = { tid -> screen = Screen.TopicRead(tid, s) },
                    onOpenUser = { uid -> screen = Screen.User(uid, s) },
                )
                is Screen.Favorites -> FavoriteScreen(
                    container = container,
                    onBack = { screen = s.from },
                    onOpenTopic = { tid -> screen = Screen.TopicRead(tid, s) },
                    onNeedLogin = { screen = Screen.Account },
                )
                is Screen.User -> UserScreen(
                    container = container,
                    uid = s.uid,
                    onBack = { screen = s.from },
                    onOpenTopic = { tid -> screen = Screen.TopicRead(tid, s) },
                    // 8.10 用户收藏夹（只读）
                    onOpenFavorites = { uid -> screen = Screen.UserFavorites(uid, s) },
                )
                is Screen.UserFavorites -> UserFavorScreen(
                    container = container,
                    uid = s.uid,
                    onBack = { screen = s.from },
                    onOpenTopic = { tid -> screen = Screen.TopicRead(tid, s) },
                )
                // 8.12 / 10.8 关注列表与关注动态
                is Screen.Follows -> FollowScreen(
                    container = container,
                    onBack = { screen = s.from },
                    onOpenTopic = { tid -> screen = Screen.TopicRead(tid, s) },
                    onOpenUser = { uid -> screen = Screen.User(uid, s) },
                )
                is Screen.TopicList -> TopicListScreen(
                    container = container,
                    fid = s.fid,
                    stid = s.stid,
                    onBack = { screen = s.from },
                    onNeedLogin = { screen = Screen.Account },
                    onOpenTopic = { tid -> screen = Screen.TopicRead(tid, s) },
                )
                is Screen.TopicRead -> TopicReadScreen(
                    container = container,
                    tid = s.tid,
                    onBack = { screen = s.from },
                    onNeedLogin = { screen = Screen.Account },
                    // 7.17「本版主题」：进该主题所在版面的列表，返回回到这篇主题
                    onOpenForum = { fid -> screen = Screen.TopicList(fid, null, s) },
                    // 8.1 用户中心：从楼层用户名菜单进
                    onOpenUser = { uid -> screen = Screen.User(uid, s) },
                )
                // 9.1–9.4 提醒消息：楼层提醒回到对应主题，私信类提醒直达私信
                Screen.Notices -> NoticeScreen(
                    container = container,
                    onBack = { screen = Screen.Home },
                    onOpenTopic = { tid -> screen = Screen.TopicRead(tid, Screen.Notices) },
                    onOpenMessage = { screen = Screen.Messages },
                )
                // 9.5–9.7 私信
                Screen.Messages -> MessagesScreen(
                    container = container,
                    onBack = { screen = Screen.Home },
                )
                Screen.Home -> ForumIndexScreen(
                    container = container,
                    onOpenForum = { fid, stid -> screen = Screen.TopicList(fid, stid, Screen.Home) },
                    onAccount = { screen = Screen.Account },
                    onSearch = { screen = Screen.Search(Screen.Home) },
                    onFavorites = { screen = Screen.Favorites(Screen.Home) },
                    onFollows = { screen = Screen.Follows(Screen.Home) },
                    onNotices = { screen = Screen.Notices },
                    onMessages = { screen = Screen.Messages },
                    // 15.2 左上角头像 → 自己的用户中心
                    onOpenSelf = { uid -> screen = Screen.User(uid, Screen.Home) },
                )
            }
        }
    }
}

/**
 * 当前目的地属于哪个底部 tab；二级页返回 null（收起底部栏）。
 *
 * 「我的」只认「自己 + 从 tab 根进的用户中心」：从楼层用户名点进自己的主页时不算 tab 根页，
 * 否则底部栏会在别人帖子上面冒出来。
 */
private fun Screen.tab(selfUid: Long?): MainTab? = when (this) {
    Screen.Home -> MainTab.Community
    Screen.Settings -> MainTab.Settings
    is Screen.User -> if (from == Screen.Home && selfUid != null && selfUid > 0 && uid == selfUid) {
        MainTab.Me
    } else {
        null
    }
    else -> null
}

/** 上一级目的地：首页返回 null（交给系统退出）。 */
private fun Screen.parent(): Screen? = when (this) {
    Screen.Home -> null
    Screen.Account, Screen.Settings -> Screen.Home
    is Screen.Search -> from
    is Screen.Favorites -> from
    is Screen.User -> from
    is Screen.UserFavorites -> from
    is Screen.Follows -> from
    is Screen.TopicList -> from
    is Screen.TopicRead -> from
    Screen.Notices, Screen.Messages -> Screen.Home
}

private sealed interface Screen {
    data object Home : Screen
    data object Account : Screen
    data object Settings : Screen

    /** 搜索（11.x）；[from] 决定返回回到哪一屏。 */
    data class Search(val from: Screen = Home) : Screen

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
    ) : Screen

    /** 正文从列表进，返回时回到原来的列表（丢了这个就回不到合集/版面）。 */
    data class TopicRead(val tid: Long, val from: Screen) : Screen

    /** 提醒消息（9.1–9.4），入口在首页「更多」。 */
    data object Notices : Screen

    /** 私信（9.5–9.7），入口在首页「更多」与提醒里的私信提醒。 */
    data object Messages : Screen
}