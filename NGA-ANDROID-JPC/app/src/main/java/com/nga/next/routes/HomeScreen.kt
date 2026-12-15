package com.nga.next.routes

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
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
import com.nga.next.viewmodel.QuickReplyKind
import com.nga.next.viewmodel.UserPostTab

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
fun NgaAppRoot(container: AppContainer) {
    var screen by remember { mutableStateOf<Screen>(Screen.Home) }

    // 当前账号：底部「我的」要分辨「这是自己的用户中心」还是别人的（后者不算 tab 根页）
    val selfUid by container.accountRepository.activeUid
        .collectAsState(initial = container.accountRepository.cachedUid)

    // 系统返回键：二级页先回上一级，只在 tab 根页才交给系统退出。
    // 之前没有任何 BackHandler，二级页按 BACK 直接把 Activity 结束掉（真机踩过两次）。
    val parent = screen.parent()
    BackHandler(enabled = parent != null) { parent?.let { screen = it } }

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
                            MainTab.Settings -> Screen.Settings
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
            when (val s = screen) {
                Screen.Me -> MeScreen(
                    container = container,
                    onOpenTopic = { tid -> screen = Screen.TopicRead(tid, Screen.Me) },
                    onOpenUser = { uid -> screen = Screen.User(uid, Screen.Me) },
                    onOpenNotices = { screen = Screen.Notices(Screen.Me) },
                    onOpenMessages = { screen = Screen.Messages(Screen.Me) },
                    onOpenFavorites = { screen = Screen.Favorites(Screen.Me) },
                    onFindUser = { screen = Screen.Search(Screen.Me) },
                    onNeedLogin = { screen = Screen.Account(Screen.Me) },
                )
                is Screen.Account -> AccountScreen(container = container, onBack = { screen = s.from })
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
                    onNeedLogin = { screen = Screen.Account(s) },
                )
is Screen.User -> UserScreen(
                    container = container,
                    uid = s.uid,
                    onBack = { screen = s.from },
                    onOpenTopic = { tid -> screen = Screen.TopicRead(tid, s) },
                    // 8.10 用户收藏夹（只读）
                    onOpenFavorites = { uid -> screen = Screen.UserFavorites(uid, s) },
                    // 2.4 编辑签名：独立编辑页（用户口径：不再用弹窗）
                    onEditSignature = { uid, raw -> screen = Screen.SignatureEdit(uid, s, raw) },
                    // 8.9 / 8.17 / 8.11：主题 / 回复 / 最近主题都走专门列表页，用户中心不再内嵌查询
                    onOpenUserTopics = { uid -> screen = Screen.UserPostList(uid, UserPostTab.TOPICS, s) },
                    onOpenUserReplies = { uid -> screen = Screen.UserPostList(uid, UserPostTab.REPLIES, s) },
                    onOpenUserRecent = { uid -> screen = Screen.UserPostList(uid, UserPostTab.RECENT, s) },
                )
                is Screen.UserFavorites -> UserFavorScreen(
                    container = container,
                    uid = s.uid,
                    onBack = { screen = s.from },
                    onOpenTopic = { tid -> screen = Screen.TopicRead(tid, s) },
                )
                // 8.12 / 10.8 关注列表与关注动态（我的 tab 内也各有一页，这里是独立整页入口）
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
                    titleHint = s.titleHint,
                    onBack = { screen = s.from },
                    onNeedLogin = { screen = Screen.Account(s) },
                    onOpenTopic = { tid -> screen = Screen.TopicRead(tid, s) },
                    onNotices = { screen = Screen.Notices(s) },
                    // 12.1 发新帖：版面列表浮动按钮组进 PostScreen，发出后直接进新帖
                    onComposeTopic = { fid -> screen = Screen.Post(fid, s) },
                )
is Screen.TopicRead -> TopicReadScreen(
                    container = container,
                    tid = s.tid,
                    onBack = { screen = s.from },
                    onNeedLogin = { screen = Screen.Account(s) },
                    // 7.17「本版主题」：进该主题所在版面的列表，返回回到这篇主题
                    onOpenForum = { fid -> screen = Screen.TopicList(fid, null, s) },
                    // 8.1 用户中心：楼层头像 / 用户名直跳
                    onOpenUser = { uid -> screen = Screen.User(uid, s) },
                    // 16.8 站内链接：正文里 read.php?tid= 指向别的主题时站内切过去（之前默认空 lambda，
                    // 点跨主题链接没有任何反应）
                    onOpenTopic = { tid -> screen = Screen.TopicRead(tid, s) },
                    // 7.18 回复 / 引用 / 评论：独立编辑页（成功后回本页，正文按 force 重拉）
                    onOpenReply = { kind, tid, fid, pid ->
                        screen = Screen.Reply(tid = tid, fid = fid, pid = pid, kind = kind, from = s)
                    },
                    // 8.9 / 8.17：楼层用户菜单进「TA 的主题 / TA 的回复」专门列表页
                    onOpenUserTopics = { uid -> screen = Screen.UserPostList(uid, UserPostTab.TOPICS, s) },
                    onOpenUserReplies = { uid -> screen = Screen.UserPostList(uid, UserPostTab.REPLIES, s) },
                )
                // 7.18 回复 / 引用 / 评论编辑页：提交成功回正文页（缓存已由 VM 失效，正文自行重拉）
                is Screen.Reply -> ReplyScreen(
                    container = container,
                    tid = s.tid,
                    fid = s.fid,
                    pid = s.pid,
                    kind = s.kind,
                    onBack = { screen = s.from },
                    onPosted = { screen = s.from },
                )
                // 8.9 / 8.17 用户主题 / 回复列表（专门路由，user center 只留入口）
                is Screen.UserPostList -> UserPostListScreen(
                    container = container,
                    uid = s.uid,
                    initialTab = s.tab,
                    onBack = { screen = s.from },
                    onOpenTopic = { tid -> screen = Screen.TopicRead(tid, s) },
                )
                is Screen.Post -> PostScreen(
                    container = container,
                    fid = s.fid,
                    onBack = { screen = s.from },
                    // 发帖成功：能拿到新 tid 就直接进新帖，拿不到退回列表（列表刷新交给用户下拉/浮动刷新）
                    onPosted = { tid -> screen = if (tid != null && tid > 0) Screen.TopicRead(tid, s.from) else s.from },
                )
                is Screen.Edit -> EditScreen(
                    container = container,
                    tid = s.tid,
                    pid = s.pid,
                    onBack = { screen = s.from },
                    // 保存成功回到正文页（正文页自己按 pid 重载一次，见 onEdited 回调）
                    onSaved = { screen = s.from },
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
                    onOpenTopic = { tid -> screen = Screen.TopicRead(tid, s) },
                    onOpenMessage = { mid -> screen = Screen.Messages(s, mid) },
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
                        screen = Screen.TopicList(fid, stid, Screen.Home, name)
                    },
                    onAccount = { screen = Screen.Account(Screen.Home) },
                    onSearch = { screen = Screen.Search(Screen.Home) },
                    onFavorites = { screen = Screen.Favorites(Screen.Home) },
                    onFollows = { screen = Screen.Follows(Screen.Home) },
                    onNotices = { screen = Screen.Notices(Screen.Home) },
                    onMessages = { screen = Screen.Messages(Screen.Home) },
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
 * 与 15.5 的差别：用户中心**不再是**「我的」tab 的载体（nga-kot 里 UserCenter 是独立 Activity），
 * 「我的」是 `MeScreen` 的多页容器，所以 `Screen.User` 一律收起底栏。
 */
private fun Screen.tab(): MainTab? = when (this) {
    Screen.Home -> MainTab.Community
    Screen.Me -> MainTab.Me
    Screen.Settings -> MainTab.Settings
    else -> null
}

/** 上一级目的地：tab 根页返回 null（交给系统退出）。 */
private fun Screen.parent(): Screen? = when (this) {
    Screen.Home, Screen.Me, Screen.Settings -> null
    is Screen.Account -> from
    is Screen.Search -> from
    is Screen.Favorites -> from
    is Screen.User -> from
    is Screen.UserFavorites -> from
    is Screen.Follows -> from
    is Screen.TopicList -> from
    is Screen.TopicRead -> from
    is Screen.Notices -> from
    is Screen.Messages -> from
is Screen.Post -> from
    is Screen.Edit -> from
    is Screen.SignatureEdit -> from
    is Screen.Reply -> from
    is Screen.UserPostList -> from
}

private sealed interface Screen {
    data object Home : Screen

    /** 「我的」tab 根页（nga-kot `MainMeFragment`：签到/任务/关注动态/关注列表/屏蔽管理/道具…）。 */
    data object Me : Screen

    data object Settings : Screen

    /** 账号管理页（登录 / 导入 / 切号）；[from] 决定返回回到哪一屏。 */
    data class Account(val from: Screen = Home) : Screen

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
        /** 入口格显示名，合集（fid=0）必传，否则顶栏显示「版面 0」。 */
        val titleHint: String? = null,
    ) : Screen

    /** 正文从列表进，返回时回到原来的列表（丢了这个就回不到合集/版面）。 */
    data class TopicRead(val tid: Long, val from: Screen) : Screen

    /** 提醒消息（9.1–9.4），入口在三个 tab 的通用菜单里。 */
    data class Notices(val from: Screen = Home) : Screen

    /** 私信（9.5–9.7），入口在通用菜单与提醒里的私信提醒。 */
    data class Messages(val from: Screen = Home, val mid: Long = 0L) : Screen

    /**
     * 12.1 发新主题（[fid] 版面）。二级页：返回回到列表，发出成功后直接进新帖。
     * 合集没有发帖口径，只有版面列表会进这里。
     */
    data class Post(val fid: Long, val from: Screen) : Screen

    /** 12.3 编辑楼层（[tid]+[pid] 定位）。返回回到正文页，保存成功后回正文页并刷新。 */
    data class Edit(val tid: Long, val pid: Long, val from: Screen) : Screen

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
    ) : Screen

    /**
     * 8.9 / 8.17 用户发布的主题 / 回复过的主题：专门列表页（用户中心不再内嵌查这两类列表）。
     * [tab] 决定进页时的初始分页（主题 / 回复 / 最近主题）。
     */
    data class UserPostList(val uid: Long, val tab: UserPostTab = UserPostTab.TOPICS, val from: Screen = Home) : Screen
}