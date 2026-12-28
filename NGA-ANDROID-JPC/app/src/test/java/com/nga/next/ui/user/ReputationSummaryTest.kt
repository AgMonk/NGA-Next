/*
 * 用户中心「声望」分区 / 「金钱」行纯函数单测（B′ / C′）：
 * - 声望行：有描述 → `名称：数值（描述）`（中文冒号 + 全角括号）；无描述 / 空白描述 → 不带备注；
 *   负数数值照常带负号展示；
 * - 声望标题：count > 0 → `声望（N）`；count <= 0 → null；
 * - 金钱：金币 / 银币 / 铜币全 0 隐藏；任一非 0（含负数）显示。
 */

package com.nga.next.ui.user

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReputationSummaryTest {

    @Test
    fun `line with description appends full-width parenthesis`() {
        assertEquals(
            "圈内人：1500（在某版表现优秀）",
            reputationLine("圈内人", 1500L, "在某版表现优秀"),
        )
    }

    @Test
    fun `line without description uses chinese colon`() {
        assertEquals(
            "圈内人：1500",
            reputationLine("圈内人", 1500L, null),
        )
    }

    @Test
    fun `blank description is treated as absent`() {
        assertEquals("圈内人：1500", reputationLine("圈内人", 1500L, ""))
        assertEquals("圈内人：1500", reputationLine("圈内人", 1500L, "   "))
    }

    @Test
    fun `negative value keeps minus sign`() {
        assertEquals("泡沫：-310", reputationLine("泡沫", -310L, null))
        assertEquals("泡沫：-310（声望被扣）", reputationLine("泡沫", -310L, "声望被扣"))
    }

    @Test
    fun `header returns null for zero or negative count`() {
        assertNull(reputationHeader(0))
        assertNull(reputationHeader(-1))
    }

    @Test
    fun `header shows count in full-width parens`() {
        assertEquals("声望（2）", reputationHeader(2))
        assertEquals("声望（1）", reputationHeader(1))
    }

    @Test
    fun `money all zero is hidden`() {
        assertFalse(shouldShowMoney(0L, 0L, 0L))
    }

    @Test
    fun `money with any non-zero is shown`() {
        assertTrue(shouldShowMoney(1L, 0L, 0L)) // 只有金币
        assertTrue(shouldShowMoney(0L, 12L, 0L)) // 只有银币
        assertTrue(shouldShowMoney(0L, 0L, 5L)) // 只有铜币
        assertTrue(shouldShowMoney(0L, 0L, -3L)) // 负数也算非 0
        assertTrue(shouldShowMoney(1L, 2L, 3L)) // 混合
    }
}
