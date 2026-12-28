package com.nga.next.mmkv

import com.nga.next.data.ExtraBlockConfig
import com.nga.next.data.ExtraBlockStore
import com.nga.next.data.decodeMoyuConfig
import com.nga.next.data.encodeMoyuConfig
import com.tencent.mmkv.MMKV

/**
 * 额外屏蔽配置本地持久化（A04，MMKV）。
 *
 * 独立于 [SettingsStore]：与全局开关不同域，自管 MMKV 实例与键名。
 * 存储形态对齐旧 App 摸鱼脚本导出（JSON 文本；空配置清键），纯客户端，不调服务端写接口。
 */
object ExtraBlockPrefs : ExtraBlockStore {

    private val kv: MMKV by lazy { MMKV.defaultMMKV() }

    override fun config(): ExtraBlockConfig =
        decodeMoyuConfig(kv.decodeString(KEY_CONFIG, "")).config

    override fun replaceAll(config: ExtraBlockConfig) {
        if (config.users.isEmpty() && config.keywords.isEmpty()) {
            kv.removeValueForKey(KEY_CONFIG)
        } else {
            kv.encode(KEY_CONFIG, encodeMoyuConfig(config))
        }
    }

    private const val KEY_CONFIG = "extra_block_config"
}
