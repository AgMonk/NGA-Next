package com.nga.next.data.remote

/**
 * 远端静态资源地址与 TTL（15.3 / 15.7 / 15.8）。
 *
 * 口径（收紧后）：本文件只登记**在仓库里核到确切出处**的只读 GET 资源：
 *  ① gitee 第三方表情清单（`AgMonk/nga-common-asset`）；
 *  ② 官方 `js_bbscode_core.js` / `js_commonui.js` 两个 WebView 壳脚本；
 *  ③ 官方 `js_combine_data.js` 合并数据脚本（15.8）。
 *
 * 凡是没在仓库核到出处的自研壳页目录、`/static/` 推测路径一律**不写进代码**；
 * 待核实项统一在模块根 `RemoteAssetsContract.md` 登记，不允许靠猜拼 URL 上线。
 */
object RemoteAssetConfig {

    /**
     * 第三方表情索引 JSON（gitee public 仓库 raw 直连，免签名即 200）。
     *
     * 出处：`NGA-WEB-VITE/src/api/thirdPartyEmote.ts:35`、`NGA-WEB-API/documents/00-conventions.md` §9.47
     * 第 4 点：`raw.giteeusercontent.com/<owner>/<repo>/raw/<branch>/<path>`，路径与 gitee.com raw 同形。
     */
    const val EMOTE_INDEX_URL =
        "https://raw.giteeusercontent.com/AgMonk/nga-common-asset/raw/master/emotes/url.json"

    /**
     * 15.3 BBCode 核心脚本（官方 `js_bbscode_core.js`：`ubbcode.fonts/fontSize/fontColor/smiles`）。
     *
     * 出处：`NGA-OFFICIAL-JS/scripts.json:6`、`NGA-WEB-API/documents/ResourceApi.md` §2。
     */
    const val BBSCODE_CORE_URL = "https://img4.nga.cn/common_res/js_bbscode_core.js"

    /**
     * 15.3 UI 资源脚本（官方 `js_commonui.js`：含 `__AVATAR_LIST` 等）。
     *
     * 出处：`NGA-OFFICIAL-JS/scripts.json:3`、`NGA-WEB-API/documents/ResourceApi.md` §3。
     */
    const val COMMON_UI_URL = "https://img4.nga.cn/common_res/js_commonui.js"

    /**
     * 15.8 合并数据脚本（官方 `js_combine_data.js`：`__UICON_BASE` / `__UFIMG_BASE` 等路径常量）。
     *
     * 出处：`NGA-OFFICIAL-JS/scripts.json:13`、`NGA-WEB-API/documents/ResourceApi.md` §6。
     */
    const val COMBINE_DATA_URL = "https://img4.nga.cn/proxy/cache_attach/js_combine_data.js"

    /**
     * 表情清单 TTL：gitee 侧自带 `Cache-Control: max-age=60`，本地放大到 12h 减少回源；
     * 过期条目仍作为「回退快照」在远端失败时兜底（见 [RemoteJsonCache.readExpired]）。
     */
    const val EMOTE_INDEX_TTL_MILLIS = 12L * 60 * 60 * 1000

    /** 官方壳脚本 TTL：脚本带版本号 query，本地放 6h；同表情清单的过期兜底口径。 */
    const val WEB_ASSET_TTL_MILLIS = 6L * 60 * 60 * 1000

    /**
     * 合并脚本 TTL：README 观察到 5 分钟缓存戳（`ResourceApi.md` §6，待确认）；本地放大到 6h，
     * 过期条目仍作为回退快照在远端失败时兜底（同壳脚本 TTL 口径）。
     */
    const val COMBINE_DATA_TTL_MILLIS = 6L * 60 * 60 * 1000
}
