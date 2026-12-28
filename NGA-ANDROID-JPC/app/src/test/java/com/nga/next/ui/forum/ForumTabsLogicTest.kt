/*
 * 社区页一级 / 二级 tab 与 pager 联动纯逻辑单测（JUnit4，不依赖 Compose / VM）：
 * 索引夹取、复位纪元递增、分组切换 / 纪元变化触发二级复位。
 */

package com.nga.next.ui.forum

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForumTabsLogicTest {

    @Test
    fun `primary tab index clamps into valid range`() {
        assertEquals(2, clampPrimaryTab(2, 5))
        // 低于 0 夹到 0
        assertEquals(0, clampPrimaryTab(-1, 5))
        // 高于末位夹到末位
        assertEquals(4, clampPrimaryTab(9, 5))
        // 无 tab 时恒为 0
        assertEquals(0, clampPrimaryTab(3, 0))
    }

    @Test
    fun `secondary tab index clamps into sub group range`() {
        assertEquals(2, clampTabIndex(2, 6))
        assertEquals(0, clampTabIndex(-2, 6))
        assertEquals(5, clampTabIndex(9, 6))
        // 子组数 ≤ 1 时恒为 0
        assertEquals(0, clampTabIndex(3, 1))
        assertEquals(0, clampTabIndex(3, 0))
    }

    @Test
    fun `reset epoch increments by one`() {
        assertEquals(1, nextResetEpoch(0))
        assertEquals(2, nextResetEpoch(1))
        assertEquals(42, nextResetEpoch(41))
    }

    @Test
    fun `secondary resets when group id or epoch changes`() {
        // 分组与纪元都没变：保留当前二级页
        assertFalse(shouldResetSecondary("g1", 3, prevGroupId = "g1", prevEpoch = 3))
        // 换了一级分组：复位
        assertTrue(shouldResetSecondary("g2", 3, prevGroupId = "g1", prevEpoch = 3))
        // 纪元变了（切回收藏版面后再切回分组）：复位
        assertTrue(shouldResetSecondary("g1", 4, prevGroupId = "g1", prevEpoch = 3))
        // 两者都变：复位
        assertTrue(shouldResetSecondary("g2", 4, prevGroupId = "g1", prevEpoch = 3))
    }
}
