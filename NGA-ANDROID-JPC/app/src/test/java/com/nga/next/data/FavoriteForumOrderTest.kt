package com.nga.next.data

import com.nga.webapi.model.FavorForum
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 14 收藏版面本地排序纯函数单测：本地顺序应用、新项追加末尾、已删旧项忽略、
 * 上移 / 下移交换与边界 no-op、空本地顺序回退服务端原序。
 */
class FavoriteForumOrderTest {

    private data class Item(val key: String, val label: String)

    private fun item(key: String) = Item(key, "版面$key")

    private fun favor(fid: Long, name: String, id: Long = fid) =
        FavorForum(id = id, fid = fid, name = name)

    // ==================== 本地顺序应用 ====================

    @Test
    fun `本地顺序排在前面 未记录的新项按服务端顺序补末尾`() {
        val server = listOf(item("a"), item("b"), item("c"), item("d"))
        val local = listOf("c", "a")

        val result = applyLocalOrder(server, local) { it.key }

        assertEquals(listOf("c", "a", "b", "d"), result.map { it.key })
    }

    @Test
    fun `本地顺序里残留的已删除项被忽略 不补空`() {
        val server = listOf(item("a"), item("b"))
        val local = listOf("gone", "b", "a")

        val result = applyLocalOrder(server, local) { it.key }

        assertEquals(listOf("b", "a"), result.map { it.key })
    }

    @Test
    fun `空本地顺序保持服务端原序`() {
        val server = listOf(item("b"), item("a"), item("c"))

        val result = applyLocalOrder(server, emptyList()) { it.key }

        assertEquals(server, result)
    }

    @Test
    fun `重复本地 key 不会产生重复条目`() {
        val server = listOf(item("a"), item("b"))
        val local = listOf("a", "a", "b")

        val result = applyLocalOrder(server, local) { it.key }

        assertEquals(listOf("a", "b"), result.map { it.key })
        assertEquals(2, result.size)
    }

    // ==================== key ====================

    @Test
    fun `key 由 fid 与 id 组成 合集 id 不同时不撞键`() {
        assertEquals("7:7", favor(7, "普通版面").let(::favorForumKey))
        // 合集：fid 与 id 不同，key 两者都带上
        assertEquals("-9:-414", favor(fid = -9, name = "合集", id = -414).let(::favorForumKey))
        assertFalse(favor(7, "普通").let(::favorForumKey) == favor(7, "同名", id = 414).let(::favorForumKey))
    }

    // ==================== 上移 / 下移 ====================

    @Test
    fun `上移 与前一项交换`() {
        val list = listOf("a", "b", "c")

        assertEquals(listOf("a", "c", "b"), moveItemUp(list, 2))
        assertEquals(listOf("b", "a", "c"), moveItemUp(list, 1))
    }

    @Test
    fun `上移 已是第一项 no-op`() {
        val list = listOf("a", "b", "c")

        assertEquals(list, moveItemUp(list, 0))
    }

    @Test
    fun `上移 越界 index no-op`() {
        val list = listOf("a", "b")

        assertEquals(list, moveItemUp(list, -1))
        assertEquals(list, moveItemUp(list, 9))
        assertEquals(emptyList<String>(), moveItemUp(emptyList(), 0))
    }

    @Test
    fun `下移 与后一项交换`() {
        val list = listOf("a", "b", "c")

        assertEquals(listOf("a", "c", "b"), moveItemDown(list, 1))
    }

    @Test
    fun `下移 已是末项 no-op`() {
        val list = listOf("a", "b", "c")

        assertEquals(list, moveItemDown(list, 2))
    }

    @Test
    fun `下移 越界 index no-op`() {
        val list = listOf("a", "b")

        assertEquals(list, moveItemDown(list, -1))
        assertEquals(list, moveItemDown(list, 9))
        assertEquals(emptyList<String>(), moveItemDown(emptyList(), 0))
    }

    // ==================== 拖拽 moveItem ====================

    @Test
    fun `moveItem 向右移动到末槽位 追加到末尾`() {
        val list = listOf("a", "b", "c", "d")

        assertEquals(listOf("b", "c", "d", "a"), moveItem(list, from = 0, to = 3))
    }

    @Test
    fun `moveItem 向左移动到首槽位`() {
        val list = listOf("a", "b", "c", "d")

        assertEquals(listOf("d", "a", "b", "c"), moveItem(list, from = 3, to = 0))
    }

    @Test
    fun `moveItem 相邻后移`() {
        val list = listOf("a", "b", "c")

        assertEquals(listOf("a", "c", "b"), moveItem(list, from = 1, to = 2))
    }

    @Test
    fun `moveItem 相邻前移`() {
        val list = listOf("a", "b", "c")

        assertEquals(listOf("a", "c", "b"), moveItem(list, from = 2, to = 1))
    }

    @Test
    fun `moveItem 原位 no-op`() {
        val list = listOf("a", "b", "c")

        assertEquals(list, moveItem(list, from = 1, to = 1))
    }

    @Test
    fun `moveItem 越界 no-op`() {
        val list = listOf("a", "b")

        assertEquals(list, moveItem(list, from = -1, to = 1))
        assertEquals(list, moveItem(list, from = 9, to = 1))
        assertEquals(list, moveItem(list, from = 0, to = -1))
        assertEquals(list, moveItem(list, from = 0, to = 9))
    }

    @Test
    fun `moveItem 空表与单项 no-op`() {
        assertEquals(emptyList<String>(), moveItem(emptyList<String>(), from = 0, to = 0))
        assertEquals(listOf("a"), moveItem(listOf("a"), from = 0, to = 0))
    }

    @Test
    fun `moveItem 不丢项不产生重复`() {
        val list = listOf("a", "b", "c", "d", "e")

        val result = moveItem(list, from = 0, to = 4)

        assertEquals(list.size, result.size)
        assertEquals(list.toSet(), result.toSet())
    }

    // ==================== 拖拽落点槽位 ====================

    @Test
    fun `dropSlotByOffset 下移一行`() {
        assertEquals(2, dropSlotByOffset(startIndex = 1, offsetPx = 100f, rowHeightPx = 100f, itemCount = 4))
    }

    @Test
    fun `dropSlotByOffset 上移一行`() {
        assertEquals(0, dropSlotByOffset(startIndex = 1, offsetPx = -100f, rowHeightPx = 100f, itemCount = 4))
    }

    @Test
    fun `dropSlotByOffset 顶部与底部夹回边界`() {
        assertEquals(0, dropSlotByOffset(startIndex = 0, offsetPx = -300f, rowHeightPx = 100f, itemCount = 3))
        assertEquals(2, dropSlotByOffset(startIndex = 2, offsetPx = 300f, rowHeightPx = 100f, itemCount = 3))
    }

    @Test
    fun `dropSlotByOffset 空列表返回 0`() {
        assertEquals(0, dropSlotByOffset(startIndex = 0, offsetPx = 100f, rowHeightPx = 100f, itemCount = 0))
    }

    @Test
    fun `dropSlotByOffset 行高非正 保持原槽位`() {
        assertEquals(1, dropSlotByOffset(startIndex = 1, offsetPx = 500f, rowHeightPx = 0f, itemCount = 3))
    }

    // ==================== 锚点前后判断 ====================

    @Test
    fun `dropAfterHorizontally 越过中线算之后`() {
        assertTrue(dropAfterHorizontally(pointerX = 60f, left = 0f, right = 100f))
        assertFalse(dropAfterHorizontally(pointerX = 40f, left = 0f, right = 100f))
    }

    @Test
    fun `dropAfterHorizontally 坐标非正序默认之后`() {
        assertTrue(dropAfterHorizontally(pointerX = 10f, left = 100f, right = 0f))
    }

    // ==================== 收藏条目跳转目标 ====================

    @Test
    fun `收藏合集新形态 fid 缺失时走 stid 通道`() {
        val collection = FavorForum(id = 35925536L, fid = 0L, name = "游戏合集", stid = 35925536L)

        val target = favorForumTarget(collection)

        assertEquals(0L, target.fid)
        assertEquals(35925536L, target.stid)
    }

    @Test
    fun `收藏合集旧形态 id 不等于 fid 时也用 id 当 stid`() {
        val collection = FavorForum(id = 35925536L, fid = 0L, name = "旧合集")

        val target = favorForumTarget(collection)

        assertEquals(35925536L, target.stid)
    }

    @Test
    fun `普通版面收藏与个人版面仍走 fid`() {
        val normal = FavorForum(id = 650L, fid = 650L, name = "原神")
        val personal = FavorForum(id = -10000004L, fid = -10000004L, name = "个人版面")

        assertEquals(FavorForumTarget(fid = 650L, stid = null), favorForumTarget(normal))
        assertEquals(FavorForumTarget(fid = -10000004L, stid = null), favorForumTarget(personal))
    }
}
