package com.nga.next.data

import com.nga.webapi.api.SearchApi
import com.nga.webapi.model.ForumSearchItem
import com.nga.webapi.model.TopicListPage

/** 搜索仓库（11.x）：搜贴 / 搜版面 / 找人 的薄封装，v1 无缓存。抽接口是为了 VM 状态机可测。 */
interface SearchRepository {

    /**
     * 搜贴；无结果时抛 `NgaApiException.NoResult`（VM 按合法终态处理）。
     * [fids] 与 [stid] 互斥（11.2）：合集范围走 `stid` 且独占，多版面走 `fids`（最多 5 个）。
     */
    suspend fun topics(
        keyword: String,
        content: Int,
        fids: List<Long>,
        stid: Long?,
        page: Int,
    ): TopicListPage

    /** 搜版面（11.5）：`page` 契约未复测，空数组=无匹配（§9.59 合法空形态）。 */
    suspend fun forums(keyword: String, page: Int = 1): List<ForumSearchItem>

    /** 用户名 → uid（需登录态）。 */
    suspend fun resolveUidByUsername(username: String): Long

    /**
     * 正文 `[@xxx]` 提及 → uid：先按用户名查（纯数字也优先当用户名），
     * 查不到且为纯数字时回退按 uid；都失败返回 null（11.6 / 2026-12-21 用户要求）。
     */
    suspend fun resolveUserByNameOrUid(name: String): Long? {
        val n = name.trim()
        if (n.isEmpty()) return null
        runCatching { resolveUidByUsername(n) }.getOrNull()?.let { return it }
        return SearchApi.uidFallbackOf(n)
    }
}

/** 生产实现：直接转发 [SearchApi]。 */
class DefaultSearchRepository(private val api: SearchApi) : SearchRepository {

    override suspend fun topics(
        keyword: String,
        content: Int,
        fids: List<Long>,
        stid: Long?,
        page: Int,
    ): TopicListPage = api.topics(
        key = keyword,
        content = content,
        fids = fids.takeIf { it.isNotEmpty() },
        stid = stid,
        page = page,
    )

    override suspend fun forums(keyword: String, page: Int): List<ForumSearchItem> = api.forums(keyword, page)

    override suspend fun resolveUidByUsername(username: String): Long = api.resolveUidByUsername(username)

    override suspend fun resolveUserByNameOrUid(name: String): Long? = api.resolveUserByNameOrUid(name)
}