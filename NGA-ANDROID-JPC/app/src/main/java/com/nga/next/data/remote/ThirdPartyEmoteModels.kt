package com.nga.next.data.remote

import kotlinx.serialization.Serializable

/**
 * 第三方表情条目（15.7）。
 *
 * 结构对齐 web-vite `api/thirdPartyEmote.ts` 的 `ThirdPartyEmote`：
 * [img] 是 NGA 附件相对路径（`./mon_xxx`，基于 `img.nga.cn/attachments/`），
 * 展示时交 `NgaImageUrl.direct` 归一直连地址；[name] 可缺省。
 */
@Serializable
data class ThirdPartyEmoteItem(
    val img: String = "",
    val name: String? = null,
)

/** 第三方表情分组：作者 + 组名 + 条目列表。 */
@Serializable
data class ThirdPartyEmoteGroup(
    val author: String = "",
    val name: String = "",
    val data: List<ThirdPartyEmoteItem> = emptyList(),
)

/** 第三方表情分类：分类名 + 分组列表（url.json 数组里的一项）。 */
@Serializable
data class ThirdPartyEmoteCategory(
    val name: String = "",
    val groups: List<ThirdPartyEmoteGroup> = emptyList(),
)
