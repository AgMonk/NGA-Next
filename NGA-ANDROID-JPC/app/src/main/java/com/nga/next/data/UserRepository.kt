package com.nga.next.data

import com.nga.webapi.api.UserApi
import com.nga.webapi.model.BlockConfig
import com.nga.webapi.model.OldName
import com.nga.webapi.model.TopicListPage
import com.nga.webapi.model.TopicSummary
import com.nga.webapi.model.UserDetail

/** 用户中心仓库（8.x 只读概要 + 主题/回复列表 + 8.16 屏蔽写入口）。抽接口是为了 VM 状态机可测。 */
interface UserRepository {

    /** 用户概要（8.1–8.8 的数据源）。 */
    suspend fun info(uid: Long): UserDetail

    /** 曾用名（8.5）。仅在 `UserDetail.usernameChanged != 0` 时调用（省 ucp 限流窗口）。 */
    suspend fun oldNames(uid: Long): List<OldName>

    /** 用户主题（8.9）。 */
    suspend fun topics(uid: Long, page: Int = 1): TopicListPage

    /** 用户回复过的主题（8.17）。 */
    suspend fun replies(uid: Long, page: Int = 1): TopicListPage

    /** 最近主题（8.11）：`load_topic_by_uid`，整份返回、不分页（服务端 `page` 无效）。 */
    suspend fun recentTopics(uid: Long): List<TopicSummary>

    /**
     * 屏蔽 / 取消屏蔽该用户（8.16）：先整份重读再写回（三行制契约由
     * [AccountApi.toggleBlockUser] 内部处理，关键词行不被覆盖）。
     */
    suspend fun toggleBlock(selfUid: Long, targetUid: Long, block: Boolean): BlockConfig

    /** 关注 / 取关该用户（8.12，幂等；判态用 `UserDetail.isFollowed`）。 */
    suspend fun toggleFollow(targetUid: Long, follow: Boolean): String
}

/** 生产实现：转发 [UserApi]；屏蔽走 [AccountApi]、关注走 [FollowApi]（可选装配，未装配时报错转提示）。 */
class DefaultUserRepository(
    private val api: UserApi,
    private val accountApi: com.nga.webapi.api.AccountApi? = null,
    private val followApi: com.nga.webapi.api.FollowApi? = null,
) : UserRepository {

    override suspend fun info(uid: Long): UserDetail = api.info(uid)

    override suspend fun oldNames(uid: Long): List<OldName> = api.oldNames(uid)

    override suspend fun topics(uid: Long, page: Int): TopicListPage = api.userTopics(uid, page)

    override suspend fun replies(uid: Long, page: Int): TopicListPage = api.userReplies(uid, page)

    override suspend fun recentTopics(uid: Long): List<TopicSummary> = api.recentTopics(uid)

    override suspend fun toggleBlock(selfUid: Long, targetUid: Long, block: Boolean): BlockConfig {
        val accountApi = accountApi ?: error("屏蔽功能不可用")
        return accountApi.toggleBlockUser(uid = selfUid, targetUid = targetUid, block = block)
    }

    override suspend fun toggleFollow(targetUid: Long, follow: Boolean): String {
        val followApi = followApi ?: error("关注功能不可用")
        return followApi.toggleFollow(targetUid, follow)
    }
}