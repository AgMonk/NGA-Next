package com.nga.webapi.model

import kotlinx.serialization.Serializable

/**
 * 首页版面索引（`ForumIndexApi.md`，`nuke.php?__lib=nga_index&__act=get_all_forums&__output=1`）。
 *
 * 响应结构是三层：分类分组 → 子组 → 版面项。实测要点：
 * - 顶层 `data["0"].all` 可能是**对象**（键是分组 id）也可能是**数组**，解析时都要吃；
 * - 版面项字段可来自具名键，也可能来自数字键（`0`=fid、`1`=name）；
 * - 合集条目**带 `stid`**，其中一部分**没有 `fid`**（也不带 `bit`）。所以「是不是合集」
 *   只能看 [stid] 是否存在，不能看 `fid` 有没有、也不能用 `bit & 16`。
 */
@Serializable
data class ForumEntry(
    val fid: Long? = null,
    val stid: Long? = null,
    val name: String = "",
    val nameS: String? = null,
    val info: String? = null,
    val bit: Int? = null,
) {
    /** 合集条目：跳转时必须带 `stid`（可能同时有 `fid`，但只有 `stid` 才是合集语义）。 */
    val isCollection: Boolean get() = stid != null
}

@Serializable
data class ForumSubGroup(
    val name: String = "",
    val forums: List<ForumEntry> = emptyList(),
)

@Serializable
data class ForumGroup(
    val id: String = "",
    val name: String = "",
    val subGroups: List<ForumSubGroup> = emptyList(),
) {
    val forumCount: Int get() = subGroups.sumOf { it.forums.size }
}
