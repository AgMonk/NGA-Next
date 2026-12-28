package com.nga.next.data

import com.nga.webapi.api.ForumIndexApi
import com.nga.webapi.model.ForumGroup

/**
 * 首页版面索引仓库（D21：走 `nuke.php?__lib=nga_index&__act=get_all_forums`）。
 *
 * 索引一天内基本不变，缓存放在通用 `cache_entry` 表里（D19 第一类「相对时长」），
 * 12 小时后自然失效；首页仍提供手动刷新（D20，`force = true` 直接跳缓存）。
 */
class ForumIndexRepository(
    private val api: ForumIndexApi,
    private val cache: CacheRepository,
) {

    suspend fun load(force: Boolean = false): List<ForumGroup> {
        if (!force) {
            val hit = cache.get(KEY, SCOPE)?.let(api::decode).orEmpty()
            if (hit.isNotEmpty()) return hit
        }
        val groups = api.index()
        if (groups.isNotEmpty()) {
            cache.put(KEY, SCOPE, api.encode(groups), TTL_MILLIS)
        }
        return groups
    }

    companion object {
        const val KEY = "forum_index"
        const val SCOPE = "forum"

        /** 12 小时：版面增删远低于这个频率，过期也只是多一次请求。 */
        const val TTL_MILLIS = 12L * 60 * 60 * 1000
    }
}
