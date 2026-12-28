package com.nga.webapi.model

import kotlinx.serialization.Serializable

/** 关注列表条目（§9.41 ②：`get_follow` 的 `data[0]`，avatar 是 178 老域，解析层已换 `img.nga.cn`）。 */
@Serializable
data class FollowUser(
    val uid: Long = 0,
    val username: String = "",
    val avatar: String? = null,
)

/** 关注列表页：**服务端不回总页数**，超出末页 `data[0]` 为空对象 → `hasMore=false`。 */
data class FollowListPage(
    val items: List<FollowUser>,
    val page: Int,
    val hasMore: Boolean,
)

/**
 * 关注动态条目（§9.41 ①）：`type` 1=关注用户发布主题、2=发布回复（pid 非 0）、
 * 3=收藏主题/回复（此时 `uid` 是收藏者、`targetUid` 是被收藏主题的作者）。
 *
 * `username`/`subject` 来自 `data[1]` 用户表与 `data[4]` 主题表；查不到时为 null，
 * UI 走 `summary` 兜底（summary 自带 `[uid]`/`[tid]` BBCode 文案）。
 */
data class FollowDynamic(
    val dynamicId: Long,
    val type: Int,
    /** 动态主语 uid（type=3 时是收藏者）。 */
    val uid: Long,
    val tid: Long,
    val pid: Long,
    /** type=3 时是被收藏主题的作者。 */
    val targetUid: Long,
    val time: Long,
    /** 服务端拼好的 BBCode 摘要，查表失败的兜底。 */
    val summary: String,
    val username: String?,
    val subject: String?,
)

/** 关注动态页（35 条/页）。 */
data class FollowDynamicPage(
    val items: List<FollowDynamic>,
    val totalPages: Int,
    val page: Int,
    /** 用户表原样（key 为 uid 字符串），UI 头像兜底用。 */
    val users: Map<String, String> = emptyMap(),
)
