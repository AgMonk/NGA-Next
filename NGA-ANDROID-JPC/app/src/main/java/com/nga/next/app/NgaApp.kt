package com.nga.next.app

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.nga.next.data.AccountRepository
import com.nga.next.data.AnalyticsDataManager
import com.nga.next.data.AutoCheckInStore
import com.nga.next.data.BlockStore
import com.nga.next.data.OfficialBlockRepository
import com.nga.next.data.OfficialBlockStore
import com.nga.next.data.ExtraBlockStore
import com.nga.next.data.CacheRepository
import com.nga.next.data.CheckInRepository
import com.nga.next.data.DefaultCheckInRepository
import com.nga.next.data.DefaultFavoriteRepository
import com.nga.next.data.DefaultTopicListRepository
import com.nga.next.data.TopicListRepository
import com.nga.next.data.DefaultPostDraftRepository
import com.nga.next.data.DefaultTopicHistoryRepository
import com.nga.next.data.DefaultTopicBookmarkRepository
import com.nga.next.data.TopicBookmarkRepository
import com.nga.next.data.DefaultEmojiHistoryRepository
import com.nga.next.data.EmojiHistoryRepository
import com.nga.next.data.DefaultUserRepository
import com.nga.next.data.PostDraftRepository
import com.nga.next.data.UserRepository
import com.nga.next.data.FavoriteRepository
import com.nga.next.data.ForumIndexRepository
import com.nga.next.data.IpTraceRepository
import com.nga.next.data.MmkvAutoCheckInStore
import com.nga.next.data.DefaultReplyHistoryRepository
import com.nga.next.data.DefaultReportHistoryRepository
import com.nga.next.data.ReplyHistoryRepository
import com.nga.next.data.ReportHistoryRepository
import com.nga.next.data.AnonymousRevealRepository
import com.nga.next.data.DefaultAnonymousRevealRepository
import com.nga.next.data.ProfileAnalysisRepository
import com.nga.next.data.NgaProfileForumNameProvider
import com.nga.next.data.ProfileForumNameProvider
import com.nga.next.data.DefaultProfileAnalysisRepository
import com.nga.next.data.DefaultSearchHistoryRepository
import com.nga.next.data.SearchHistoryRepository
import com.nga.next.data.StorageRepository
import com.nga.next.data.GithubProxyRepository
import com.nga.next.data.TopicHistoryRepository
import com.nga.next.data.TopicReadCacheRepository
import com.nga.next.database.NgaDatabase
import com.nga.next.mmkv.BlockPrefs
import com.nga.next.mmkv.ExtraBlockPrefs
import com.nga.next.mmkv.ForumReputationStore
import com.nga.next.mmkv.OfficialBlockPrefs
import com.nga.next.mmkv.SettingsStore
import com.nga.next.network.NgaClients
import com.nga.next.ui.webview.BbsCodeWebViewPool
import com.nga.next.worker.AutoCheckInWorker
import com.nga.next.worker.CacheCleanupWorker
import com.nga.next.worker.EmojiPreloadWorker
import com.nga.next.worker.NoticeNotifyWorker
import com.nga.next.worker.ReplyHistoryWorker
import com.nga.next.worker.ReplyHistoryMonitorWorker
import com.nga.webapi.api.AccountApi
import com.tencent.mmkv.MMKV
import com.nga.webapi.api.FavoriteApi
import com.nga.webapi.api.FollowApi
import com.nga.webapi.api.ForumApi
import com.nga.webapi.api.ForumIndexApi
import com.nga.webapi.api.MissionApi
import com.nga.webapi.api.ReplyDiagnosisApi
import com.nga.webapi.api.TopicListApi
import com.nga.webapi.api.TopicReadApi
import com.nga.webapi.api.UserApi
import com.nga.webapi.core.NgaClient
import com.nga.webapi.model.NgaCookie
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.HttpUrl.Companion.toHttpUrl
import okio.Path.Companion.toPath

/**
 * 应用级容器（沿用 GF2 的轻量方式，不引 Hilt/Koin，见 开发计划 §4.1）。
 * 依赖图很扁：一个数据库 + 几个 Repository + 两套客户端，后续按需加 lazy 字段。
 */
class AppContainer(context: Context) {
    /** 与进程同生命周期的作用域；不要往里丢 UI 任务。 */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: NgaDatabase by lazy { NgaDatabase.create(context) }
    val cacheRepository: CacheRepository by lazy { CacheRepository(database.cacheEntryDao()) }

    /**
     * 全站共享的用户数据层：用户中心与正文页 IP 属地查询复用**同一个**仓库实例与同一套
     * `cache_entry`(scope=`user`) 缓存语义（资料 / 曾用名 / 签名 / IP，TTL 3h，按当前登录
     * uid 隔离）。不要在页面里再各自 new 一份，避免两套缓存互相污染、重复打 ucp。
     */
    val userRepository: UserRepository by lazy {
        DefaultUserRepository(
            api = UserApi(ngaClient),
            accountApi = accountApi,
            followApi = FollowApi(ngaClient),
            cache = cacheRepository,
            currentUid = { accountRepository.cachedUid ?: 0L },
            recordIpTrace = { uid, location -> ipTraceRepository.record(uid, location) },
        )
    }

    /** 正文按页缓存（独立表，键含 view_mode / anon_key / uid，见 D22）。 */
    val topicReadCache: TopicReadCacheRepository by lazy {
        TopicReadCacheRepository(database.topicReadCacheDao())
    }

    /** 搜索历史（搜贴 / 搜版面 / 搜人 共用 `search_history` 一张表，每类保留最近 20 条）。 */
    val searchHistoryRepository: SearchHistoryRepository by lazy {
        DefaultSearchHistoryRepository(database.searchHistoryDao())
    }

    /** 更新页 GitHub 代理地址配置（本地 Room 表 `github_proxy`）。 */
    val githubProxyRepository: GithubProxyRepository by lazy {
        GithubProxyRepository(database.githubProxyDao())
    }

    /** B1.5 / A11 主题浏览历史（本地 Room 表 `topic_history`，只记最近 100 条）。 */
    val topicHistoryRepository: TopicHistoryRepository by lazy {
        DefaultTopicHistoryRepository(database.topicHistoryDao())
    }

    /** A02 / B4.2 楼层书签（本地 Room 表 `topic_bookmark`，按 `(tid, pid)` 收藏楼层，上限 100 条）。 */
    val bookmarkRepository: TopicBookmarkRepository by lazy {
        DefaultTopicBookmarkRepository(database.bookmarkDao())
    }

    /** 表情使用历史（本地 Room 表 `emoji_history`，最常 / 最近分组）。 */
    val emojiHistoryRepository: EmojiHistoryRepository by lazy {
        DefaultEmojiHistoryRepository(database.emojiHistoryDao())
    }

    /**
     * 7.7 / A23 IP 属地轨迹：**持久表 `ip_trace`** 是唯一事实源（同一 uid 3 小时内不重复请求）。
     * 回源 provider 不直连 `UserApi.ipLocation`，而是走共享 [userRepository] 的缓存化 IP 查询
     * （`cache_entry` scope=`user`，key=`ip:<uid>`，TTL 3h）：正文页逐作者查询与用户中心
     * 进入时的 IP 查询共用同一层用户缓存，命中即不再打 ucp；`ip_trace` 仍负责多条历史轨迹
     * 落表 / 读取，两条职责不混为一条事实源。
     */
    val ipTraceRepository: IpTraceRepository by lazy {
        IpTraceRepository(
            dao = database.ipTraceDao(),
            tracingEnabled = { SettingsStore.ipTraceEnabled },
            provider = { uid -> userRepository.ipLocationCached(uid) },
        )
    }

    /** A24 分析数据管理（设置页占用统计 / 清空；覆盖 `ip_trace` / `reveal_result` / `profile_report` 三表）。 */
    val analyticsDataManager: AnalyticsDataManager by lazy {
        AnalyticsDataManager(
            ipTraceDao = database.ipTraceDao(),
            revealResultDao = database.revealResultDao(),
            profileReportDao = database.profileReportDao(),
        )
    }

    /** 发帖 / 回复 / 编辑草稿（`post_draft` 表）：进页回填、编辑防抖保存、发布成功删除。 */
    val postDraftRepository: PostDraftRepository by lazy {
        DefaultPostDraftRepository(database.postDraftDao())
    }

    /**
     * Cookie 由账号层注入：拦截器**同步**读缓存头，账号切换后自动跟随
     * （见 [AccountRepository] 的 `observeActive` 订阅）。
     *
     * 粘贴导入缺 `ngaPassportUrlencodedUname` 时，用 uid + cid 两段 Cookie 临时建一个客户端，
     * 查一次「自己的用户信息」补出用户名：优先 `func=ucp` HTML 形态（不占 ucp get 的 8 次/90s
     * 限流），失败再回退 `__lib=ucp&__act=get` JSON 形态。
     */
    val accountRepository: AccountRepository by lazy {
        AccountRepository(database.accountDao(), appScope) { cookie ->
            lookupOwnUname(cookie)
        }
    }

    private suspend fun lookupOwnUname(cookie: NgaCookie): String? {
        val client = NgaClient(
            client = clients.apiWithCookie(cookie.toHeader()),
            baseUrl = API_BASE.toHttpUrl(),
        )
        val api = UserApi(client)
        val htmlName = runCatching { api.infoHtml(cookie.uid).username }.getOrNull()?.trim()
        if (!htmlName.isNullOrEmpty()) return htmlName
        return runCatching { api.info(cookie.uid).username }.getOrNull()?.trim()
    }

    /** 四个场景的 OkHttp（大写 SNI / IP 池 / 302 拦截 / 超时档）。 */
    val clients: NgaClients by lazy {
        NgaClients(cookieHeader = { accountRepository.cachedHeader })
    }

    /** API 模块的薄客户端：复用 App 装配好的网络底座，模块本身不依赖 Android。 */
    val ngaClient: NgaClient by lazy {
        NgaClient(client = clients.api, baseUrl = API_BASE.toHttpUrl())
    }

    val accountApi: AccountApi by lazy { AccountApi(ngaClient) }

    /** 任务（14.1）：签到任务列表与完成回执。 */
    val missionApi: MissionApi by lazy { MissionApi(ngaClient) }

    /**
     * 指定账号的 API 对（14.2 多账号自动签到/任务）。
     *
     * Cookie 按 uid 从库里取（[AccountRepository.headerOf]），**不切号**——
     * 切号会改全局登录态，用户正在浏览的页面会跟着变账号。
     * 库里没有该账号（被登出/删了）时返回 null，调用方按「该账号跳过」处理。
     */
    suspend fun apisForAccount(uid: Long): Pair<AccountApi, MissionApi>? {
        val header = accountRepository.headerOf(uid) ?: return null
        val client = NgaClient(client = clients.apiWithCookie(header), baseUrl = API_BASE.toHttpUrl())
        return AccountApi(client) to MissionApi(client)
    }

    /** 签到与任务（2.3 / 14.1 / 14.2）：当前账号用上面那对单例，其余账号现造。 */
    val checkInRepository: CheckInRepository by lazy {
        DefaultCheckInRepository(accountApi, missionApi) { uid -> apisForAccount(uid) }
    }

    /** 14.2 的「按账号」自动开关（MMKV）。 */
    val autoCheckInStore: AutoCheckInStore by lazy { MmkvAutoCheckInStore() }

    /** B2.7 / B3.5 本地屏蔽规则（MMKV，纯客户端，不写服务端）。 */
    val blockStore: BlockStore by lazy { BlockPrefs }

    /** A04 / A05 额外屏蔽名单（用户 + 关键字，兼容「NGA优化摸鱼体验」脚本 JSON；MMKV，纯本地）。 */
    val extraBlockStore: ExtraBlockStore by lazy { ExtraBlockPrefs }

    /**
     * 官方屏蔽名单（`ucp get_block_word`）：服务端不提供过滤，页面层用这里的状态在本地判定。
     * 全容器单例：按当前账号 ensure 一次、结果缓存 MMKV，管理页保存 / 用户中心拉黑后 invalidate 重拉。
     */
    val officialBlockStore: OfficialBlockStore by lazy {
        OfficialBlockRepository(
            fetch = { uid -> accountApi.getBlockConfig(uid) },
            cache = OfficialBlockPrefs,
            scope = appScope,
        )
    }

    /** A09 / B1.6 回复历史（本地 Room 5 表：记录 / 任务 / 任务日志 / 主题观察 / 用户观察）。 */
    val replyHistoryRepository: ReplyHistoryRepository by lazy {
        DefaultReplyHistoryRepository(database.replyHistoryDao())
    }

    /** A10 / B1.7 举报历史（本地 Room 表 `report_history`；服务端无查询接口）。 */
    val reportHistoryRepository: ReportHistoryRepository by lazy {
        DefaultReportHistoryRepository(database.reportHistoryDao())
    }

    /** A20 / D15 匿名识破结论（本地 Room 表 `reveal_result`；唯一键 tid+anon_key+target_uid，可续跑）。 */
    val revealResultRepository: AnonymousRevealRepository by lazy {
        DefaultAnonymousRevealRepository(database.revealResultDao())
    }

    /** A21 / D16 画像分析历史报告（本地 Room 表 `profile_report`；最多 20 份非收藏自动淘汰）。 */
    val profileAnalysisRepository: ProfileAnalysisRepository by lazy {
        DefaultProfileAnalysisRepository(database.profileReportDao())
    }

    /** 低优先级客户端（maxRequestsPerHost = 1）：A21 画像抓取用，不与正常浏览抢连接池。 */
    val lowPriorityNgaClient: NgaClient by lazy {
        NgaClient(client = clients.lowPriority, baseUrl = API_BASE.toHttpUrl())
    }

    /** 版面读接口（搜索/收藏/管理）与主题列表、主题正文，共用同一个客户端实例。 */
    val forumApi: ForumApi by lazy { ForumApi(ngaClient) }
    val topicListApi: TopicListApi by lazy { TopicListApi(ngaClient) }
    val topicReadApi: TopicReadApi by lazy { TopicReadApi(ngaClient) }

    /**
     * 主题列表仓库：列表页缓存走 `cache_entry`(scope=`topic_list`) 2 分钟，按当前登录账号隔离；
     * 全站共用一份，避免页面各自 new 出不同缓存口径。
     */
    val topicListRepository: TopicListRepository by lazy {
        DefaultTopicListRepository(
            api = topicListApi,
            cache = cacheRepository,
            currentUid = { accountRepository.cachedUid ?: 0L },
        )
    }

    /** 5.21 回复不可见诊断（`read.php?pid=` 定位 + `post.php` 只读 prepare）；纯读，不写。 */
    val replyDiagnosisApi: ReplyDiagnosisApi by lazy { ReplyDiagnosisApi(ngaClient) }

    /** 收藏（10.1–10.9）：夹列表/夹内分页 + 写操作（add/del/modify/del_folder）。 */
    val favoriteApi: FavoriteApi by lazy { FavoriteApi(ngaClient) }
    val favoriteRepository: FavoriteRepository by lazy { DefaultFavoriteRepository(favoriteApi) }

    /** 首页版面索引（D21）：走 `nuke.php?__lib=nga_index`，结果在 `cache_entry` 里放 12h。 */
    val forumIndexApi: ForumIndexApi by lazy { ForumIndexApi(ngaClient) }
    val forumIndexRepository: ForumIndexRepository by lazy {
        ForumIndexRepository(forumIndexApi, cacheRepository)
    }

    /** A21 画像分析版面名解析：索引 + 低优先级合集单查，抓取与旧报告回填共用。 */
    val profileForumNameProvider: ProfileForumNameProvider by lazy {
        NgaProfileForumNameProvider(
            forumIndexRepository = forumIndexRepository,
            topicListApi = TopicListApi(lowPriorityNgaClient),
        )
    }

    /** 设置页的占用统计 / 清空缓存（`clearImageCache` 由 Application 层塞进来，避免 repo 依赖 Coil 单例）。 */
    val storageRepository: StorageRepository by lazy {
        StorageRepository(
            context = context.applicationContext,
            cacheRepository = cacheRepository,
            topicReadCache = topicReadCache,
            accountDao = database.accountDao(),
            clearImageCache = {
                // Coil 的 DiskCache 是它自己的目录，必须让它自己清（不然索引还指着一堆死文件）
                SingletonImageLoader.get(context).diskCache?.clear()
            },
            ipTraceDao = database.ipTraceDao(),
        )
    }

    /** BBCode WebView 引擎的实例池（上限 8，LRU 复用；见 ui/webview/）。 */
    val webViewPool: BbsCodeWebViewPool by lazy { BbsCodeWebViewPool(context.applicationContext) }

    private companion object {
        /** 论坛主站地址；多账号客户端（14.2）也要用它，别在两处各写一份。 */
        const val API_BASE = "https://bbs.nga.cn"
    }
}

class NgaApp : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        // MMKV 必须先于任何 SettingsStore 读取（开屏首帧就读引擎设置）
        MMKV.initialize(this)
        // 声望种类名 / 版面发布主题声望门槛：读取随包基线（assets/forum-privilege.json）
        runCatching { ForumReputationStore.init(this) }
        container = AppContainer(this)
        CacheCleanupWorker.enqueue(this)
        // 14.2 自动签到：改成**后台**执行，不再依赖用户打开「我的 → 签到」页。
        // 启动先补一次（当天没签就签，已签是幂等的状态查询），再挂一条 24h 周期兜底；
        // 两条都要求联网，且在 `AutoCheckInStore` 里没开自动签到的账号集合为空时直接退出。
        AutoCheckInWorker.enqueueOnStart(this)
        AutoCheckInWorker.enqueueDaily(this)
        // A18 提醒通知：60 秒链式一次任务（对齐旧 App）+ 15 分钟周期兜底；是否真推送由 Worker 内部读
        // SettingsStore.noticeNotifyEnabled 门控（默认开），未登录 / 开关关时 Worker 直接收尾。
        NoticeNotifyWorker.sync(this)
        // A08 WiFi 下预加载表情图：一次性任务 + UNMETERED 约束；是否执行由 Worker 内部读
        // SettingsStore.emojiPreloadWifi 门控（默认关）。
        EmojiPreloadWorker.enqueueOnStart(this)
        // A09 / B1.6 回复历史：扫描（15 秒）与监控（5 分钟）两条独立链式任务 + 15 分钟周期兜底，常态开启。
        ReplyHistoryWorker.enqueue(this)
        ReplyHistoryMonitorWorker.enqueue(this)
        // 预热 BBCode 引擎设置（首次读取触发 MMKV 文件加载，避免主线程偶发 IO）
        SettingsStore.bbcodeEngine
    }

    /**
     * Coil 单例（`SingletonImageLoader.Factory` 是 Coil3 的官方扩展点）。
     *
     * 三个必须自己配的点：
     * 1. **网络层要复用 [NgaClients.image]**：图床需要 `User-Agent: NGA_WP_JW` 与大写 SNI，
     *    默认 OkHttp 直接 403/握手失败；
     * 2. **磁盘缓存单独目录**：方便设置页「清空图片缓存」按目录整体删；
     * 3. **不跟随 Cookie**：`NgaClients` 只对 `.php` 附 Cookie，图片请求因此天然不带登录态。
     */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(
                    OkHttpNetworkFetcherFactory(
                        callFactory = { container.clients.image },
                    ),
                )
            }
            .diskCache {
                DiskCache.Builder()
                    // Coil3 的 directory 要 okio.Path：由 java.io.File 显式转一次
                    .directory(cacheDir.resolve("image_cache").absolutePath.toPath())
                    .maxSizeBytes(IMAGE_DISK_CACHE_BYTES)
                    .build()
            }
            .crossfade(true)
            .build()

    private companion object {
        /** 图片磁盘缓存上限：256 MB（正文配图会长期复用，太小会反复回源）。 */
        const val IMAGE_DISK_CACHE_BYTES = 256L * 1024 * 1024
    }
}
