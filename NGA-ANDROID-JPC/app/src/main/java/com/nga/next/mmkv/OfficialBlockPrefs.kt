package com.nga.next.mmkv

import com.nga.next.data.OfficialBlockCache
import com.nga.webapi.model.BlockConfig
import com.nga.webapi.model.BlockConfigCodec
import com.tencent.mmkv.MMKV

/**
 * 官方屏蔽名单的本地缓存 + 过滤总开关（MMKV）。
 *
 * 单独成对象、自管键名，不混入 [SettingsStore]：
 * - `official_block_cache_<uid>`：最近一次成功拉到的 `get_block_word` 原始配置串（按账号隔离，
 *   离线或接口失败时仍能按上次名单过滤）；
 * - `official_block_enabled`：本地过滤开关（默认开，不影响服务端名单本身）。
 */
object OfficialBlockPrefs : OfficialBlockCache {

    private val kv: MMKV by lazy { MMKV.defaultMMKV() }

    override fun load(uid: Long): BlockConfig? {
        val raw = kv.decodeString(KEY_CACHE_PREFIX + uid, null) ?: return null
        return BlockConfigCodec.parse(raw)
    }

    override fun save(uid: Long, config: BlockConfig) {
        kv.encode(KEY_CACHE_PREFIX + uid, config.toPayload())
    }

    override fun enabled(): Boolean = kv.decodeBool(KEY_ENABLED, true)

    override fun setEnabled(enabled: Boolean) {
        kv.encode(KEY_ENABLED, enabled)
    }

    private const val KEY_CACHE_PREFIX = "official_block_cache_"
    private const val KEY_ENABLED = "official_block_enabled"
}