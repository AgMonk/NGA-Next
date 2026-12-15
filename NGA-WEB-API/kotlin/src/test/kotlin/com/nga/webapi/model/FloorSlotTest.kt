package com.nga.webapi.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 不可见楼层槽位补齐测试（5.20）。
 *
 * 依据：[实测] 2026-12-15，tid=48045991 第 3 页——本页 19 行、lou 40..59 缺 55、
 * `__R__ROWS_PAGE=20`，即**楼层号是固定槽位**，看不见的楼层整行不返回但槽位仍在。
 */
class FloorSlotTest {

    private fun post(lou: Int, pid: Long = lou.toLong()) = TopicPost(pid = pid, lou = lou)

    @Test
    fun `槽位区间按页号推算`() {
        assertEquals(0..19, floorSlotRange(page = 1, rowsPage = 20, totalRows = 1706))
        assertEquals(20..39, floorSlotRange(page = 2, rowsPage = 20, totalRows = 1706))
        assertEquals(40..59, floorSlotRange(page = 3, rowsPage = 20, totalRows = 1706))
    }

    @Test
    fun `末页槽位不超过总行数`() {
        assertEquals(0..9, floorSlotRange(page = 1, rowsPage = 20, totalRows = 10))
        assertEquals(0..19, floorSlotRange(page = 1, rowsPage = 20, totalRows = 20))
        assertEquals(0..0, floorSlotRange(page = 1, rowsPage = 20, totalRows = 1))
        // 总行数 21 → 槽位 0..20，第二页只剩第 20 格
        assertEquals(20..20, floorSlotRange(page = 2, rowsPage = 20, totalRows = 21))
    }

    @Test
    fun `缺行补空槽位 楼层号不跳号`() {
        val posts = (40..54).map { post(it) } + (56..59).map { post(it) }
        val slots = floorSlots(posts, 40..59)

        assertEquals(20, slots.size)
        assertEquals((40..59).toList(), slots.map { it.lou })
        val hidden = slots.filter { it.post == null }
        assertEquals(1, hidden.size)
        assertEquals(55, hidden[0].lou)
        assertNotNull(slots.first { it.lou == 54 }.post)
        assertNotNull(slots.first { it.lou == 56 }.post)
    }

    @Test
    fun `主楼占第零槽`() {
        val slots = floorSlots(listOf(post(0, pid = 0L), post(1)), 0..2)
        assertEquals(3, slots.size)
        assertEquals(0, slots[0].lou)
        assertEquals(0L, slots[0].post!!.pid)
        assertNotNull(slots[1].post)
        assertNull(slots[2].post)
    }

    @Test
    fun `越界行原样追加不丢数据`() {
        // 0 与 99 都不在 40..59 槽位区间内
        val slots = floorSlots(listOf(post(0, pid = 0L), post(99)), 40..59)
        // 20 个槽位 + 2 个越界行
        assertEquals(22, slots.size)
        assertEquals(40, slots.first().lou)
        assertNull(slots.first().post)
        // 越界的主楼与 99 楼被追加到末尾
        assertEquals(0, slots[20].lou)
        assertEquals(0L, slots[20].post!!.pid)
        assertEquals(99, slots[21].lou)
        assertNotNull(slots[21].post)
    }

    @Test
    fun `槽位区间为空时按原样返回`() {
        val posts = listOf(post(0, pid = 0L), post(1))
        val slots = floorSlots(posts, IntRange.EMPTY)
        assertEquals(2, slots.size)
        assertTrue(slots.all { it.post != null })
    }
}
