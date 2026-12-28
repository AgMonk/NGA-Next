package com.nga.next.mmkv

import com.nga.next.data.BlockEntry
import com.nga.next.data.BlockMode
import com.nga.next.data.BlockStore
import com.nga.next.data.decodeBlockEntries
import com.nga.next.data.encodeBlockEntries
import com.tencent.mmkv.MMKV

/**
 * 屏蔽规则本地持久化（B2.7，MMKV）。
 *
 * 独立于 [SettingsStore]：屏蔽规则是一组可增删的条目，与全局开关不同域；
 * 这里自管 MMKV 实例与键名，不改共享设置文件。纯客户端，不调服务端写接口。
 */
object BlockPrefs : BlockStore {

    private val kv: MMKV by lazy { MMKV.defaultMMKV() }

    override fun rules(): List<BlockEntry> =
        decodeBlockEntries(kv.decodeString(KEY_RULES, ""))

    override fun replaceAll(entries: List<BlockEntry>) {
        val dedup = entries.distinctBy { it.key }
        if (dedup.isEmpty()) {
            kv.removeValueForKey(KEY_RULES)
        } else {
            kv.encode(KEY_RULES, encodeBlockEntries(dedup))
        }
    }

    override fun defaultMode(): BlockMode =
        BlockMode.fromKey(kv.decodeString(KEY_DEFAULT_MODE, BlockMode.HIDE.name))

    override fun setDefaultMode(mode: BlockMode) {
        kv.encode(KEY_DEFAULT_MODE, mode.name)
    }

    private const val KEY_RULES = "block_rules"
    private const val KEY_DEFAULT_MODE = "block_default_mode"
}
