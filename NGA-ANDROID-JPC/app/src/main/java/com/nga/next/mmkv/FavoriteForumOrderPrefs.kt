package com.nga.next.mmkv

import com.nga.next.data.FavoriteForumOrderStore
import com.tencent.mmkv.MMKV

/**
 * 收藏版面本地排序持久化（14）。
 *
 * 独立 MMKV 文件（[FILE_ID]），与 [SettingsStore] 的默认实例互不干扰；这里自管 mmapID 与
 * 键名，不改共享设置文件。只存一组版面 key 顺序，纯客户端，不写服务端。
 */
object FavoriteForumOrderPrefs : FavoriteForumOrderStore {

    private val kv: MMKV by lazy { MMKV.mmkvWithID(FILE_ID) }

    override fun orderedKeys(): List<String> =
        kv.decodeString(KEY_ORDER, "").orEmpty()
            .split(SEP)
            .filter { it.isNotBlank() }

    override fun replaceAll(keys: List<String>) {
        if (keys.isEmpty()) {
            kv.removeValueForKey(KEY_ORDER)
        } else {
            kv.encode(KEY_ORDER, keys.joinToString(SEP))
        }
    }

    private const val FILE_ID = "favorite_forum_order"
    private const val KEY_ORDER = "forum_order"
    private const val SEP = "\n"
}
