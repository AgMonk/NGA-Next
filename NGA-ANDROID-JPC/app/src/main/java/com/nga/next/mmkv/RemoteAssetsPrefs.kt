package com.nga.next.mmkv

import com.tencent.mmkv.MMKV

/**
 * 远端静态资源开关（15.3 / 15.7）。
 *
 * 独立文件登记，**不往 [SettingsStore] 塞条目**；默认全开。
 * 关掉总开关后，表情仓库直接返回空表、壳资源解析不发远端请求，纯走内置 / 空态。
 */
object RemoteAssetsPrefs {

    private val kv: MMKV by lazy { MMKV.defaultMMKV() }

    /** 是否启用远端拉取（表情清单 + 官方壳脚本）；关 → 纯内置。 */
    var remoteAssetsEnabled: Boolean
        get() = kv.decodeBool(KEY_REMOTE_ENABLED, true)
        set(value) {
            kv.encode(KEY_REMOTE_ENABLED, value)
        }

    /** 第三方表情分组是否进发帖面板（15.7）；关 → 面板只显示官方组。 */
    var thirdPartyEmoteEnabled: Boolean
        get() = kv.decodeBool(KEY_EMOTE_ENABLED, true)
        set(value) {
            kv.encode(KEY_EMOTE_ENABLED, value)
        }

    private const val KEY_REMOTE_ENABLED = "remote_assets_enabled"
    private const val KEY_EMOTE_ENABLED = "remote_assets_third_party_emote"
}
