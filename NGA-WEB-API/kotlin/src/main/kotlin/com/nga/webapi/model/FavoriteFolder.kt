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

/**
 * 收藏夹分组（B3.6）。分组维度只取自服务端 `type` 位（`1`=公开、`2`=默认，可组合，
 * 见 FavorApi 9.2 实测表：0=私密非默认 / 1=公开非默认 / 2=私密默认 / 3=公开默认），
 * 不引入接口未返回的字段。
 *
 * 互斥归并：同时公开+默认的夹归 [DEFAULT]，不重复计数；[ALL] 是「不筛选」档，不参与归并。
 */
enum class FavoriteFolderGroup(val label: String) {
    ALL("全部"),
    DEFAULT("默认"),
    PUBLIC("公开"),
    PRIVATE("私密"),
}

/** 夹归属分组：默认位优先，其次公开，其余私密。 */
fun FavoriteFolder.folderGroup(): FavoriteFolderGroup = when {
    isDefault -> FavoriteFolderGroup.DEFAULT
    isPublic -> FavoriteFolderGroup.PUBLIC
    else -> FavoriteFolderGroup.PRIVATE
}

/** 按分组筛选；[FavoriteFolderGroup.ALL] 原样返回（保持原顺序）。 */
fun List<FavoriteFolder>.filterByGroup(group: FavoriteFolderGroup): List<FavoriteFolder> =
    if (group == FavoriteFolderGroup.ALL) this else filter { it.folderGroup() == group }

/**
 * 分组归并（保持原顺序）；空组不出现在结果里。[FavoriteFolderGroup.ALL] 不作为键。
 */
fun List<FavoriteFolder>.groupFolders(): Map<FavoriteFolderGroup, List<FavoriteFolder>> =
    FavoriteFolderGroup.entries
        .filter { it != FavoriteFolderGroup.ALL }
        .associateWith { group -> filter { it.folderGroup() == group } }
        .filterValues { it.isNotEmpty() }

/**
 * 可展示的分组 tab：[FavoriteFolderGroup.ALL] 恒在，其余仅当该组确有夹时出现（避免死 tab）。
 */
fun List<FavoriteFolder>.folderGroups(): List<FavoriteFolderGroup> = buildList {
    add(FavoriteFolderGroup.ALL)
    FavoriteFolderGroup.entries
        .filter { it != FavoriteFolderGroup.ALL }
        .forEach { group ->
            if (this@folderGroups.any { folder -> folder.folderGroup() == group }) add(group)
        }
}

/** 收藏夹列表页。`hasMore` 来自 `data[1]`（还有更多夹）。 */
data class FavoriteFolderPage(
    val folders: List<FavoriteFolder>,
    val hasMore: Boolean = false,
)
