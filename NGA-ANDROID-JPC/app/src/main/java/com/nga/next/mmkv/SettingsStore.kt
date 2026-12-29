package com.nga.next.mmkv

import com.tencent.mmkv.MMKV

/**
 * 全局设置（MMKV，开发计划 §3：MMKV 2.4.3 管设置/主题/字号/图片策略）。
 *
 * 当前条目很少，按 key 直读直写；条目多起来再按域拆对象。
 */
object SettingsStore {

    private val kv: MMKV by lazy { MMKV.defaultMMKV() }

    /** 点按主题打开页数：总是打开第一页（默认）。 */
    const val TOPIC_CLICK_FIRST = "first"

    /** 点按主题打开页数：回到上次看到的页数。 */
    const val TOPIC_CLICK_LAST_READ = "lastRead"

    /** 长按主题打开页数：直达最后一页（默认）。 */
    const val TOPIC_LONG_PRESS_LAST = "lastPage"

    /** 长按主题打开页数：弹窗选择要打开的页数。 */
    const val TOPIC_LONG_PRESS_CHOOSE = "choosePage"

    /** BBCode 渲染引擎：`auto`（默认）/ `native` / `webview`（见 [com.nga.next.ui.bbcode.BbCodeEngine]）。 */
    var bbcodeEngine: String
        get() = kv.decodeString(KEY_BBCODE_ENGINE, "auto") ?: "auto"
        set(value) {
            kv.encode(KEY_BBCODE_ENGINE, value)
        }

    /**
     * 当前生效账号的 Cookie 头（与 [com.nga.next.data.AccountRepository] 双写）。
     *
     * 存在的理由只有一个：**冷启动竞态**。库里的账号要等 Room `observeActive()` 首次发射
     * 才进内存，而首页/搜索/收藏夹往往在启动后 1–2 秒内就发请求——那批请求会没有 Cookie，
     * 服务端按游客处理（搜索报「注册用户/威望大于0方可使用搜索」、收藏夹报空）。
     * MMKV 是同步读，启动即可把上次的登录态先顶上。
     */
    var activeCookieHeader: String?
        get() = kv.decodeString(KEY_ACTIVE_COOKIE)
        set(value) {
            if (value.isNullOrEmpty()) kv.removeValueForKey(KEY_ACTIVE_COOKIE) else kv.encode(KEY_ACTIVE_COOKIE, value)
        }

    /** 与 [activeCookieHeader] 配套的 uid（缓存主键、多账号隔离用）。 */
    var activeUid: Long
        get() = kv.decodeLong(KEY_ACTIVE_UID, 0L)
        set(value) {
            if (value <= 0) kv.removeValueForKey(KEY_ACTIVE_UID) else kv.encode(KEY_ACTIVE_UID, value)
        }

    /**
     * 正文页是否显示作者 IP 属地（7.7）。默认**关**：开了要逐作者额外请求 `func=ucp`，
     * 与 web-vite `showIpLoc` 的默认值一致。
     */
    var showIpLoc: Boolean
        get() = kv.decodeBool(KEY_SHOW_IP_LOC, false)
        set(value) {
            kv.encode(KEY_SHOW_IP_LOC, value)
        }

    /**
     * 14.2 自动签到：开启了自动签到的账号 uid（逗号分隔，空串=一个都没开）。
     *
     * 没放进 `AccountEntity`：加列要 Room 迁移，而这两个开关只决定后台 Worker 的签到/任务范围，
     * 与账号登录态无关；MMKV 同步读，Worker 与页面都能直读。
     */
    var autoCheckInUids: String
        get() = kv.decodeString(KEY_AUTO_CHECK_IN_UIDS, "").orEmpty()
        set(value) {
            if (value.isBlank()) kv.removeValueForKey(KEY_AUTO_CHECK_IN_UIDS) else kv.encode(KEY_AUTO_CHECK_IN_UIDS, value)
        }

    /** 14.2 自动做任务：开启了「签到后顺手把可做任务做掉」的账号 uid（逗号分隔）。 */
    var autoMissionUids: String
        get() = kv.decodeString(KEY_AUTO_MISSION_UIDS, "").orEmpty()
        set(value) {
            if (value.isBlank()) kv.removeValueForKey(KEY_AUTO_MISSION_UIDS) else kv.encode(KEY_AUTO_MISSION_UIDS, value)
        }

    /**
     * 后台自动签到 Worker 上次执行的回执文案（页面只读展示，见 [com.nga.next.worker.AutoCheckInWorker]）。
     *
     * 由 Worker 跑完覆盖；空串表示后台还没跑过，签到页对应位置留空。
     */
    var autoCheckInLastReport: String
        get() = kv.decodeString(KEY_AUTO_CHECK_IN_LAST_REPORT, "").orEmpty()
        set(value) {
            if (value.isBlank()) kv.removeValueForKey(KEY_AUTO_CHECK_IN_LAST_REPORT)
            else kv.encode(KEY_AUTO_CHECK_IN_LAST_REPORT, value)
        }

    /**
     * 正文页是否显示作者签名（7.9）。默认**关**：与 web-vite `showSignature` 的默认值一致。
     */
    var showSignature: Boolean
        get() = kv.decodeBool(KEY_SHOW_SIGNATURE, false)
        set(value) {
            kv.encode(KEY_SHOW_SIGNATURE, value)
        }

    /**
     * 后台提醒通知：发现新未读提醒时是否推成系统通知。默认**开**（可在「设置 → 行为」关闭）。
     *
     * 开启后后台按 60 秒链式轮询（对齐旧 App）+ 15 分钟周期兜底检查；一批新未读提醒合并成一条通知，
     * 已有同类通知时原地覆盖。只影响系统通知，提醒页展示不受影响。
     */
    var noticeNotifyEnabled: Boolean
        get() = kv.decodeBool(KEY_NOTICE_NOTIFY_ENABLED, true)
        set(value) {
            kv.encode(KEY_NOTICE_NOTIFY_ENABLED, value)
        }

    /** 清空提醒消息方式：`local`（默认，只清本地水位）/ `remote`（同时清空服务端提醒，不可逆）。 */
    const val NOTICE_CLEAR_LOCAL = "local"
    const val NOTICE_CLEAR_REMOTE = "remote"

    /**
     * 提醒页点「清空」时采用的方式（对齐 web-vite `noticeClearMode`）：默认只清本地；
     * 未知值回落 [NOTICE_CLEAR_LOCAL]。在「设置 → 行为」选择，提醒页读取本值执行清空。
     */
    var noticeClearMode: String
        get() = noticeClearModeOf(kv.decodeString(KEY_NOTICE_CLEAR_MODE, NOTICE_CLEAR_LOCAL))
        set(value) {
            kv.encode(KEY_NOTICE_CLEAR_MODE, noticeClearModeOf(value))
        }

/**
     * 长按主题列表行是否弹「跳转页码」（A01）。
     *
     * 对齐旧 App 的全局属性 `GlobalProperty.showPagerDialog`：默认**开**，
     * 关掉后长按不再弹页码框（列表其余交互不变）。
     */
    var showPagerDialog: Boolean
        get() = kv.decodeBool(KEY_SHOW_PAGER_DIALOG, true)
        set(value) {
            kv.encode(KEY_SHOW_PAGER_DIALOG, value)
        }

    /**
     * 点按主题行时打开的页数模式：[TOPIC_CLICK_FIRST]（默认，总是第一页）/
     * [TOPIC_CLICK_LAST_READ]（上次看到的页数）。未知 / 空串回落默认档。
     */
    var topicClickPageMode: String
        get() = topicClickPageModeOf(kv.decodeString(KEY_TOPIC_CLICK_MODE, TOPIC_CLICK_FIRST))
        set(value) {
            kv.encode(KEY_TOPIC_CLICK_MODE, topicClickPageModeOf(value))
        }

    /**
     * 长按主题行时打开的页数模式：[TOPIC_LONG_PRESS_LAST]（默认，直达最后一页）/
     * [TOPIC_LONG_PRESS_CHOOSE]（弹窗选择打开的页数）。未知 / 空串回落默认档。
     */
    var topicLongPressMode: String
        get() = topicLongPressModeOf(kv.decodeString(KEY_TOPIC_LONG_PRESS_MODE, TOPIC_LONG_PRESS_LAST))
        set(value) {
            kv.encode(KEY_TOPIC_LONG_PRESS_MODE, topicLongPressModeOf(value))
        }

    /**
     * 头像显示形状（16.4）：`circle`（默认，圆形裁切，照旧 App `circleCrop()`）/ `square`
     * （方形原图）/ `rounded`（圆角方形）。空串 / 空白回落 `circle`；未知 key 由
     * `ui/user/AvatarStyle.kt` 的 `avatarShapeOf` 兜底，升级后老用户头像观感不变。
     */
    var avatarShape: String
        get() = kv.decodeString(KEY_AVATAR_SHAPE, DEFAULT_AVATAR_SHAPE).orEmpty().ifBlank { DEFAULT_AVATAR_SHAPE }
        set(value) {
            kv.encode(KEY_AVATAR_SHAPE, value.ifBlank { DEFAULT_AVATAR_SHAPE })
        }

    /**
     * 启动时检查新版本（B1.9）：默认开。
     *
     * 只发一次 `GET .../releases/latest`，失败静默；真正的节流在 [lastReleaseCheckAt]，
     * 不是每次冷启动都发（见 `routes/HomeScreen.kt` 的 `RELEASE_CHECK_INTERVAL_MS`）。
     */
    var checkReleaseOnStartup: Boolean
        get() = kv.decodeBool(KEY_CHECK_RELEASE_ON_STARTUP, true)
        set(value) {
            kv.encode(KEY_CHECK_RELEASE_ON_STARTUP, value)
        }

    /** 更新页当前选中的 GitHub 代理前缀（空 = 未选择，按最快可达兜底）。 */
    var githubProxyPrefix: String
        get() = kv.decodeString(KEY_GITHUB_PROXY_PREFIX, "").orEmpty()
        set(value) {
            if (value.isBlank()) kv.removeValueForKey(KEY_GITHUB_PROXY_PREFIX)
            else kv.encode(KEY_GITHUB_PROXY_PREFIX, value)
        }

    private const val KEY_GITHUB_PROXY_PREFIX = "github_proxy_prefix"

    /** 上次启动检查的时刻（epoch 毫秒，0 = 从未查过），用于 B1.9 的 24h 节流。 */
    var lastReleaseCheckAt: Long
        get() = kv.decodeLong(KEY_LAST_RELEASE_CHECK_AT, 0L)
        set(value) {
            if (value <= 0L) kv.removeValueForKey(KEY_LAST_RELEASE_CHECK_AT) else kv.encode(KEY_LAST_RELEASE_CHECK_AT, value)
        }

    /**
     * 界面配色：NGA 官方四套色板 key（`teal` / `default` / `purple` / `dark`），默认 `teal`（绿色）。
     * 空串 / 空白回落 `teal`；key 与 web-vite `THEMES` 逐字同字面。
     */
    var themeKey: String
        get() = kv.decodeString(KEY_THEME_KEY, DEFAULT_THEME_KEY).orEmpty().ifBlank { DEFAULT_THEME_KEY }
        set(value) {
            kv.encode(KEY_THEME_KEY, value.ifBlank { DEFAULT_THEME_KEY })
        }

    /**
     * 非动态配色的官方色板是否跟随系统深色模式（10）。默认**关**：官方浅色三档始终浅色、
     * 暗黑档始终深色；开启后浅色档在系统深色模式下按深色方案渲染。动态配色本身跟随系统，不受本开关影响。
     */
    var followSystemDarkTheme: Boolean
        get() = kv.decodeBool(KEY_FOLLOW_SYSTEM_DARK, false)
        set(value) {
            kv.encode(KEY_FOLLOW_SYSTEM_DARK, value)
        }

    /**
     * 被关闭（隐藏）的表情分组唯一键集合，逗号分隔；空串 = 全部分组启用。
     *
     * 对齐旧 App `GlobalProperty.hiddenGenericEmojiGroup`（旧端存在 `SharedPreferences` / DataStore
     * 本地落盘，不落服务端）；本端只落盘开关，发帖面板按这份集合过滤分组标签的消费口径在后续接线。
     * 字符串归一化见 [hiddenEmojiGroupKeysOf]，便于 JVM 单测覆盖。
     */
    var hiddenEmojiGroupKeys: String
        get() = kv.decodeString(KEY_HIDDEN_EMOJI_GROUP_KEYS, "").orEmpty()
        set(value) {
            if (value.isBlank()) kv.removeValueForKey(KEY_HIDDEN_EMOJI_GROUP_KEYS)
            else kv.encode(KEY_HIDDEN_EMOJI_GROUP_KEYS, value)
        }

    /**
     * A06 智能发帖优化 · 预填处理：默认**关**。
     *
     * 对齐旧 App `GlobalProperty.autoQuoteContent` 的 prepare 预填部分：
     * 开启后长引用加折叠 / 截断折叠替换为删除线提示、破坏回复模板。
     */
    var smartPostPrefillOptimize: Boolean
        get() = kv.decodeBool(KEY_SMART_POST_PREFILL_OPTIMIZE, legacySmartPostOptimize)
        set(value) {
            kv.encode(KEY_SMART_POST_PREFILL_OPTIMIZE, value)
        }

    /**
     * A06 智能发帖优化 · 发送前包装：默认**关**。
     *
     * 对齐旧 App `GlobalProperty.autoQuoteContent` 的提交部分：
     * 开启后正文超 250 字（去掉回复模板与引用框后仍超）发送前自动加一层引用框。
     */
    var smartPostSubmitOptimize: Boolean
        get() = kv.decodeBool(KEY_SMART_POST_SUBMIT_OPTIMIZE, legacySmartPostOptimize)
        set(value) {
            kv.encode(KEY_SMART_POST_SUBMIT_OPTIMIZE, value)
        }

    /** 旧版单一开关值：两个新选项尚未写入过时沿用旧值，避免升级后丢配置。 */
    private val legacySmartPostOptimize: Boolean
        get() = kv.decodeBool(KEY_SMART_POST_OPTIMIZE, false)

    /**
     * A08 WiFi（不计费网络）下预加载表情图：默认**关**。
     *
     * 只控制后台预加载 Worker 是否执行；正文表情渲染不受影响。
     */
    var emojiPreloadWifi: Boolean
        get() = kv.decodeBool(KEY_EMOJI_PRELOAD_WIFI, false)
        set(value) {
            kv.encode(KEY_EMOJI_PRELOAD_WIFI, value)
        }

    /**
     * A09 / B1.6 回复历史自动扫描监控：默认**关**。
     *
     * 关闭时后台 Worker 直接收尾；手动扫描 / 查看历史记录不受此开关影响。
     */
    var replyHistoryAutoScan: Boolean
        get() = kv.decodeBool(KEY_REPLY_HISTORY_AUTO_SCAN, false)
        set(value) {
            kv.encode(KEY_REPLY_HISTORY_AUTO_SCAN, value)
        }

    /**
     * 6.14 Markdown 兼容解析（服务端 `opt & 65536` / 官方 `bbscodeMd.js`）：默认**关**。
     *
     * 仅少数版块使用 Markdown 形态正文；开启后各处 BBCode 解析带 `ParseOptions.markdownCompat`。
     */
    var markdownCompat: Boolean
        get() = kv.decodeBool(KEY_MARKDOWN_COMPAT, false)
        set(value) {
            kv.encode(KEY_MARKDOWN_COMPAT, value)
        }

    /**
     * A16 站点主域名（`bbs.nga.cn` / `ngabbs.com` 二选一，均为实测等效站点域）。
     * 默认 [DEFAULT_WEB_DOMAIN]；切换后由域名切换逻辑与网络层读取。
     */
    var webDomain: String
        get() = kv.decodeString(KEY_WEB_DOMAIN, DEFAULT_WEB_DOMAIN)?.takeIf { it.isNotBlank() }
            ?: DEFAULT_WEB_DOMAIN
        set(value) {
            kv.encode(KEY_WEB_DOMAIN, value)
        }

    /**
     * A24 分析数据管理：是否允许记录 IP 属地轨迹（`ip_trace` 表，A23）。默认**开**（保持既有行为）。
     *
     * 关闭后 [com.nga.next.data.IpTraceRepository] 不再落库；已有轨迹保留，由「清空分析数据」手动清理。
     */
    var ipTraceEnabled: Boolean
        get() = kv.decodeBool(KEY_IP_TRACE_ENABLED, true)
        set(value) {
            kv.encode(KEY_IP_TRACE_ENABLED, value)
        }

    private const val KEY_THEME_KEY = "theme_key"
    private const val DEFAULT_THEME_KEY = "teal"
    private const val KEY_BBCODE_ENGINE = "bbcode_engine"
    private const val KEY_ACTIVE_COOKIE = "active_cookie_header"
    private const val KEY_ACTIVE_UID = "active_uid"
    private const val KEY_SHOW_IP_LOC = "show_ip_loc"
    private const val KEY_AUTO_CHECK_IN_UIDS = "auto_check_in_uids"
    private const val KEY_AUTO_MISSION_UIDS = "auto_mission_uids"
    private const val KEY_AUTO_CHECK_IN_LAST_REPORT = "auto_check_in_last_report"
    private const val KEY_SHOW_SIGNATURE = "show_signature"
    private const val KEY_NOTICE_NOTIFY_ENABLED = "notice_notify_enabled"
    private const val KEY_NOTICE_CLEAR_MODE = "notice_clear_mode"
    private const val KEY_SHOW_PAGER_DIALOG = "show_pager_dialog"
        private const val KEY_AVATAR_SHAPE = "avatar_shape"
    private const val DEFAULT_AVATAR_SHAPE = "circle"
    private const val KEY_CHECK_RELEASE_ON_STARTUP = "check_release_on_startup"
    private const val KEY_LAST_RELEASE_CHECK_AT = "last_release_check_at"
    private const val KEY_TOPIC_CLICK_MODE = "topic_click_page_mode"
    private const val KEY_TOPIC_LONG_PRESS_MODE = "topic_long_press_mode"
    private const val KEY_FOLLOW_SYSTEM_DARK = "follow_system_dark_theme"
    private const val KEY_HIDDEN_EMOJI_GROUP_KEYS = "hidden_emoji_group_keys"
    private const val KEY_SMART_POST_OPTIMIZE = "smart_post_optimize"
    private const val KEY_SMART_POST_PREFILL_OPTIMIZE = "smart_post_prefill_optimize"
    private const val KEY_SMART_POST_SUBMIT_OPTIMIZE = "smart_post_submit_optimize"
    private const val KEY_EMOJI_PRELOAD_WIFI = "emoji_preload_wifi"
    private const val KEY_REPLY_HISTORY_AUTO_SCAN = "reply_history_auto_scan"
    private const val KEY_MARKDOWN_COMPAT = "markdown_compat"
    private const val KEY_WEB_DOMAIN = "web_domain"
    const val DEFAULT_WEB_DOMAIN = "bbs.nga.cn"
    private const val KEY_IP_TRACE_ENABLED = "ip_trace_enabled"
}

/**
 * 点按主题页数模式归一化：只认 [SettingsStore.TOPIC_CLICK_LAST_READ]，其余（含 null / 空白 /
 * 未知值）一律回落 [SettingsStore.TOPIC_CLICK_FIRST]。纯函数，便于 JVM 单测覆盖。
 */
internal fun topicClickPageModeOf(key: String?): String =
    if (key?.trim() == SettingsStore.TOPIC_CLICK_LAST_READ) SettingsStore.TOPIC_CLICK_LAST_READ
    else SettingsStore.TOPIC_CLICK_FIRST

/**
 * 长按主题页数模式归一化：只认 [SettingsStore.TOPIC_LONG_PRESS_CHOOSE]，其余（含 null / 空白 /
 * 未知值）一律回落 [SettingsStore.TOPIC_LONG_PRESS_LAST]。纯函数，便于 JVM 单测覆盖。
 */
internal fun topicLongPressModeOf(key: String?): String =
    if (key?.trim() == SettingsStore.TOPIC_LONG_PRESS_CHOOSE) SettingsStore.TOPIC_LONG_PRESS_CHOOSE
    else SettingsStore.TOPIC_LONG_PRESS_LAST

/** 清空提醒方式归一化：只认 [SettingsStore.NOTICE_CLEAR_REMOTE]，其余回落 [SettingsStore.NOTICE_CLEAR_LOCAL]。 */
internal fun noticeClearModeOf(key: String?): String =
    if (key?.trim() == SettingsStore.NOTICE_CLEAR_REMOTE) SettingsStore.NOTICE_CLEAR_REMOTE
    else SettingsStore.NOTICE_CLEAR_LOCAL

/**
 * 把落盘的逗号分隔表情分组键归一化成集合：去空白、去重、丢空项；null / 空串返回空集（全部启用）。
 * 纯函数，便于 JVM 单测覆盖。
 */
internal fun hiddenEmojiGroupKeysOf(raw: String?): Set<String> =
    raw?.split(',')
        ?.mapNotNull { it.trim().takeIf { key -> key.isNotEmpty() } }
        ?.toSet()
        .orEmpty()
