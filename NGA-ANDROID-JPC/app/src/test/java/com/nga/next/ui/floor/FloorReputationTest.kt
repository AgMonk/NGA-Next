/*
 * 楼层「本版声望」文案单测（7.1）：
 * - 版面配了自定义等级 →「等级名 数值」；
 * - 没配等级 →「声望：数值」（中文冒号，且绝不能出现版面声望种类名/人名）；
 * - 值为 null（游客、无表）→ 不显示；
 * - 0 与负数照常显示（0 是合法值，兜底表会给没记录的作者补 0）。
 */

package com.nga.next.ui.floor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FloorReputationTest {

    @Test
    fun `level configured shows level name and value`() {
        assertEquals("圈内人 1500", floorReputationText(1500, "圈内人"))
        assertEquals("镜花水月 0", floorReputationText(0, "镜花水月"))
        assertEquals("泡沫 -21000", floorReputationText(-21000, "泡沫"))
    }

    @Test
    fun `no level configured shows 声望 colon value`() {
        assertEquals("声望：0", floorReputationText(0, null))
        assertEquals("声望：45", floorReputationText(45, null))
        assertEquals("声望：-310", floorReputationText(-310, null))
    }

    @Test
    fun `blank level name is treated as no level`() {
        assertEquals("声望：7", floorReputationText(7, ""))
        assertEquals("声望：7", floorReputationText(7, "   "))
    }

    @Test
    fun `missing value renders nothing`() {
        assertNull(floorReputationText(null, "圈内人"))
        assertNull(floorReputationText(null, null))
    }

    @Test
    fun `text never leaks forum reputation kind name`() {
        // 版面下发的种类名形如「用户the_great_sea(7)的声望」，绝不能出现在文案里
        val text = floorReputationText(45, null)!!
        assertFalse(text.contains("用户"))
        assertFalse(text.contains("的声望"))
        assertEquals("声望：45", text)
    }

    @Test
    fun `custom level makes the reputation occupy its own line`() {
        // 楼层头：自定义等级名长短不定，和「威望/发帖/属地」挤一行会把后面的字段顶掉 → 独占一行
        assertTrue(floorReputationIsCustom("圈内人"))
        assertTrue(floorReputationIsCustom("四海八荒·观海者"))
        // 「声望：数值」是固定短词，留在信息行里
        assertFalse(floorReputationIsCustom(null))
        assertFalse(floorReputationIsCustom(""))
        assertFalse(floorReputationIsCustom("   "))
    }
}