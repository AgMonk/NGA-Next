package com.nga.next.data

import com.nga.webapi.api.FollowApi
import com.nga.webapi.model.FollowDynamicPage
import com.nga.webapi.model.FollowListPage

/** 关注（8.12/10.8）仓库：动态 + 关注列表 + 关注/取关。抽接口为了 VM 状态机可测。 */
interface FollowRepository {

    /** 关注动态（10.8）：35 条/页，总页数服务端给。 */
    suspend fun pushList(page: Int = 1): FollowDynamicPage

    /** 关注列表：服务端不回总页数，空页即到底。 */
    suspend fun followList(page: Int = 1): FollowListPage

    /** 关注 / 取关（幂等）。 */
    suspend fun toggleFollow(targetUid: Long, follow: Boolean): String
}

class DefaultFollowRepository(private val api: FollowApi) : FollowRepository {

    override suspend fun pushList(page: Int): FollowDynamicPage = api.pushList(page)

    override suspend fun followList(page: Int): FollowListPage = api.followList(page)

    override suspend fun toggleFollow(targetUid: Long, follow: Boolean): String =
        api.toggleFollow(targetUid, follow)
}
