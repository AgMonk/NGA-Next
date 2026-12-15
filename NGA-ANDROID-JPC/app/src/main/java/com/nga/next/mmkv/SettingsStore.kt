package com.nga.next.mmkv

import com.tencent.mmkv.MMKV

/**
 * 全局设置（MMKV，开发计划 §3：MMKV 2.4.3 管设置/主题/字号/图片策略）。
 *
 * 当前条目很少，按 key 直读直写；条目多起来再按域拆对象。
 */
object SettingsStore {

    private val kv: MMKV by lazy { MMKV.defaultMMKV() }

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
     * 界面配色：NGA 官方四套色板 key（`teal` / `default` / `purple` / `dark`），默认 `teal`（绿色）。
     * 空串 / 空白回落 `teal`；key 与 web-vite `THEMES` 逐字同字面。
     */
    var themeKey: String
        get() = kv.decodeString(KEY_THEME_KEY, DEFAULT_THEME_KEY).orEmpty().ifBlank { DEFAULT_THEME_KEY }
        set(value) {
            kv.encode(KEY_THEME_KEY, value.ifBlank { DEFAULT_THEME_KEY })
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
}
