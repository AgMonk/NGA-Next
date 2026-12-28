package com.nga.next.ui.floor

import com.nga.webapi.model.anonymousNameOf

/**
 * 楼层头部作者展示名。
 *
 * 匿名楼层（`authorid < 0`）在 `read.php` 的 `__U` 负 uid 桶里给的是 `#anony_<hex>`，
 * 按官方口径换算成中文匿名名（天干地支 + 姓氏表 6 字）；换算失败才退回「匿名」。
 * 普通楼层沿用 `__U.username`，缺失时给 `UID:<id>`。
 */
internal fun floorAuthorName(authorid: Long, username: String?): String {
    val raw = username?.trim().orEmpty()
    if (authorid < 0L) {
        val name = anonymousNameOf(raw)
        return name?.takeIf { it.isNotBlank() && it != raw } ?: "匿名"
    }
    return raw.takeIf { it.isNotBlank() } ?: "UID:$authorid"
}

/**
 * 匿名楼层（`authorid < 0`）是否展示用户组与声望。
 *
 * 匿名楼走 `__U` 的负 uid 桶，桶里的用户组/声望不是可公示的作者资料，展示出来会误导；
 * 普通楼层（含主楼 `authorid > 0`）照常展示。
 */
internal fun floorShowsGroupAndReputation(authorid: Long): Boolean = authorid >= 0L