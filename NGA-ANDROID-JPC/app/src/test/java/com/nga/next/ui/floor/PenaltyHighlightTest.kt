package com.nga.next.ui.floor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 处罚楼层高亮判定测试（7.13）。
 *
 * 判定口径来自 `00-conventions.md` §9.35：`L` 段（处罚）→ 2、`A` 段为负 → 1、
 * 其余 0；**已被 `U` 段撤销的记录不参与**（撤销后取消高亮）。
 */
class PenaltyHighlightTest {

    @Test
    fun `徽标文案区分处罚与扣分`() {
        assertEquals("本楼被处罚", penaltyLabel(PENALTY_PUNISHED))
        assertEquals("本楼被扣分", penaltyLabel(PENALTY_DEDUCTED))
        assertEquals("", penaltyLabel(0))
    }

    @Test
    fun `高亮主色仅在高亮时存在`() {
        assertNotNull(penaltyAccent(PENALTY_PUNISHED))
        assertNotNull(penaltyAccent(PENALTY_DEDUCTED))
        assertNull(penaltyAccent(0))
    }

    @Test
    fun `处罚楼层等级为二 扣分楼层为一级`() {
        assertEquals(2, penaltyLevelOf("[L6 0 0 300 20 不合适的内容]"))
        assertEquals(1, penaltyLevelOf("[A-300 0 0 45684785 要点脸吧]"))
        assertEquals(0, penaltyLevelOf("[A300 0 0 45684785 表扬]"))
        assertEquals(0, penaltyLevelOf(null))
        assertEquals(0, penaltyLevelOf(""))
    }

    @Test
    fun `撤销后不再高亮`() {
        assertEquals(0, penaltyLevelOf("[L2 0 0 0 0 不友善内容]\t[U0 0 0 UB105]"))
        assertEquals(0, penaltyLevelOf("[A-300 0 0 1 甲]\t[U0 0 0 UB105]"))
    }

    @Test
    fun `多次处罚多次撤销按配对结果算净效果`() {
        // 两条处罚只撤销一条（LIFO 撤掉最近那条）→ 还剩一条处罚 → 仍是 2
        assertEquals(2, penaltyLevelOf("[L1 0 0 0 0 甲]\t[L2 0 0 0 0 乙]\t[U0 0 0 U1]"))
        // 两条处罚两条撤销 → 都撤掉 → 不再高亮；第三条 U 无可撤销项，不改变结果
        assertEquals(
            0,
            penaltyLevelOf("[L1 0 0 0 0 甲]\t[L2 0 0 0 0 乙]\t[U0 0 0 U1]\t[U0 0 0 U2]\t[U0 0 0 U3]"),
        )
    }
}
