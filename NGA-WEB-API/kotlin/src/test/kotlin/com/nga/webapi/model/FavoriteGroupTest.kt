package com.nga.webapi.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 收藏夹分组纯函数测试（B3.6）。
 *
 * 口径依据：FavorApi 9.2 实测位表——`type` 是 opt 位掩码落库值：
 * `0`=私密非默认、`1`=公开非默认、`2`=私密默认、`3`=公开默认；
 * 判据必须按位（`type and 1` / `type and 2` 或 `default == 1`），不能写 `type == 1`。
 */
class FavoriteGroupTest {

    private fun folder(id: Long, type: Int, default: Int = 0) = FavoriteFolder(
        id = id,
        type = type,
        name = "夹$id",
        length = id.toInt(),
        default = default,
    )

    @Test
    fun `type 位映射到互斥分组 默认优先`() {
        // 0：私密、非默认
        assertEquals(FavoriteFolderGroup.PRIVATE, folder(1, type = 0).folderGroup())
        // 1：公开、非默认
        assertEquals(FavoriteFolderGroup.PUBLIC, folder(2, type = 1).folderGroup())
        // 2：私密、默认
        assertEquals(FavoriteFolderGroup.DEFAULT, folder(3, type = 2, default = 1).folderGroup())
        // 3：公开 + 默认，归默认组，不重复计数
        val both = folder(4, type = 3, default = 1)
        assertEquals(FavoriteFolderGroup.DEFAULT, both.folderGroup())
        assertTrue(both.isPublic)
        assertTrue(both.isDefault)
        assertEquals(3, both.optValue)
    }

    @Test
    fun `default 标志与 type 位不一致时按位兜底`() {
        // type=0 但 default=1：默认位以 default 字段为准（模型 isDefault 已兼容）
        assertEquals(FavoriteFolderGroup.DEFAULT, folder(5, type = 0, default = 1).folderGroup())
        // type=1 且 default=0：纯公开
        assertEquals(FavoriteFolderGroup.PUBLIC, folder(6, type = 1, default = 0).folderGroup())
    }

    @Test
    fun `全部分组原样返回 其余分组只收对应夹`() {
        val folders = listOf(
            folder(1, type = 2, default = 1), // 默认
            folder(2, type = 1, default = 0), // 公开
            folder(3, type = 0, default = 0), // 私密
        )

        assertEquals(folders, folders.filterByGroup(FavoriteFolderGroup.ALL))
        assertEquals(listOf(1L), folders.filterByGroup(FavoriteFolderGroup.DEFAULT).map { it.id })
        assertEquals(listOf(2L), folders.filterByGroup(FavoriteFolderGroup.PUBLIC).map { it.id })
        assertEquals(listOf(3L), folders.filterByGroup(FavoriteFolderGroup.PRIVATE).map { it.id })
    }

    @Test
    fun `归并结果排除空组并保持原顺序`() {
        val folders = listOf(
            folder(2, type = 1, default = 0), // 公开
            folder(3, type = 0, default = 0), // 私密
        )

        val grouped = folders.groupFolders()
        // 没有默认夹 → DEFAULT 键不出现
        assertEquals(setOf(FavoriteFolderGroup.PUBLIC, FavoriteFolderGroup.PRIVATE), grouped.keys)
        assertEquals(listOf(2L), grouped.getValue(FavoriteFolderGroup.PUBLIC).map { it.id })
        assertEquals(listOf(3L), grouped.getValue(FavoriteFolderGroup.PRIVATE).map { it.id })
    }

    @Test
    fun `可见分组 tab 恒带全部 空组不出现`() {
        val all = listOf(
            folder(1, type = 2, default = 1),
            folder(2, type = 1, default = 0),
            folder(3, type = 0, default = 0),
        )
        assertEquals(
            listOf(
                FavoriteFolderGroup.ALL,
                FavoriteFolderGroup.DEFAULT,
                FavoriteFolderGroup.PUBLIC,
                FavoriteFolderGroup.PRIVATE,
            ),
            all.folderGroups(),
        )

        // 只剩公开夹：tab 为 全部 + 公开，默认/私密不出现
        val onlyPublic = listOf(folder(2, type = 1, default = 0))
        assertEquals(
            listOf(FavoriteFolderGroup.ALL, FavoriteFolderGroup.PUBLIC),
            onlyPublic.folderGroups(),
        )

        // 空列表：只有全部档（不挂死空组 tab）
        assertTrue(emptyList<FavoriteFolder>().folderGroups() == listOf(FavoriteFolderGroup.ALL))
        assertFalse(emptyList<FavoriteFolder>().groupFolders().isNotEmpty())
    }
}
