package com.nga.next.ui.floor

import com.nga.webapi.model.TopicPost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 正文页楼层槽位测试（5.20）。
 *
 * 依据（[实测] 2026-12-15，tid=48045991 第 3 页）：本页 19 行、lou 40..59 中间缺 55、
 * 每页 20 行——看不见的楼层整行不返回，但 `lou` 槽位保留。
 */
class FloorSlotsTest {

    private fun post(lou: Int, pid: Long = lou.toLong()) = TopicPost(pid = pid, lou = lou)

    @Test
    fun `全部楼层视角补齐缺行`() {
        val posts = (40..54).map { post(it) } + (56..59).map { post(it) }
        val slots = uiFloorSlots(posts, page = 3, rowsPage = 20, totalRows = 1706, isFiltered = false)

        assertEquals(20, slots.size)
        assertEquals((40..59).toList(), slots.map { it.lou })
        assertEquals(1, slots.count { it.post == null })
        assertNull(slots.first { it.lou == 55 }.post)
    }

    @Test
    fun `筛选视角不补占位`() {
        val posts = (40..54).map { post(it) } + (56..59).map { post(it) }
        val slots = uiFloorSlots(posts, page = 3, rowsPage = 20, totalRows = 1706, isFiltered = true)

        assertEquals(19, slots.size)
        assertEquals(0, slots.count { it.post == null })
        assertEquals((40..54).toList() + (56..59).toList(), slots.map { it.lou })
    }

    @Test
    fun `每页行数异常时按原样返回`() {
        val posts = listOf(post(0, pid = 0L), post(1))
        val slots = uiFloorSlots(posts, page = 1, rowsPage = 0, totalRows = 10, isFiltered = false)

        assertEquals(2, slots.size)
        assertEquals(0, slots[0].lou)
        assertEquals(1, slots[1].lou)
    }
}
