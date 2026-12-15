package com.nga.webapi.model

import kotlinx.serialization.Serializable

/** 收藏夹条目（`FavorApi.md` #6 实测字段）。`type`：1=公开、2=默认。 */
@Serializable
data class FavoriteFolder(
    val id: Long = 0,
    val type: Int = 0,
    val name: String = "",
    val bytes: Int = 0,
    /** 夹内收藏条数（服务端字段就叫 length）。 */
    val length: Int = 0,
    val default: Int = 0,
) {
    val isDefault: Boolean get() = default == 1 || type and 2 != 0

    /**
     * 是否公开。`type` 是 `opt` 位掩码的落库值，**可以同时置两位**（实测：公开 + 默认 = `3`），
     * 所以不能写 `type == 1`——那样「公开的默认夹」会被当成私密夹（真机踩过）。
     */
    val isPublic: Boolean get() = type and 1 != 0

    /**
     * 当前 opt 位掩码（`1`=公开、`2`=默认，可组合），改夹时用它保留没动的那一位。
     *
     * `type` 就是 opt 的落库结果（`FavorApi.md` #7 实测），所以这里按 type 反推，不要只看 `default`。
     */
    val optValue: Int
        get() = (if (isPublic) 1 else 0) or (if (isDefault) 2 else 0)
}

/** 收藏夹列表页。`hasMore` 来自 `data[1]`（还有更多夹）。 */
data class FavoriteFolderPage(
    val folders: List<FavoriteFolder>,
    val hasMore: Boolean = false,
)
