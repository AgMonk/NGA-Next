package com.nga.webapi.model

/** 私信黑名单条目（`MessageApi.md` §7 实测：uid/username/avatar 三字段）。 */
data class MessageBlockedUser(
    val uid: Long,
    val username: String,
    val avatar: String?,
)
