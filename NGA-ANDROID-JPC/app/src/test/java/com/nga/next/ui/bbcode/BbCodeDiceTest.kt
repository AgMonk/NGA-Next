/*
 * 原生引擎骰子口径契约。
 *
 * 纯逻辑在共享模块 `com.nga.bbscode.BbsCodeDice`（双引擎共用，模块内已有完整单测）；
 * 这里钉住原生侧展示文案：合法 `ROLL : 表达式=明细=总和`，非法降级 `[骰子: 表达式]`。
 */

package com.nga.next.ui.bbcode

import com.nga.bbscode.BbsCodeDice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BbCodeDiceTest {

    @Test
    fun `合法骰子展示 ROLL 表达式明细与总和`() {
        val r = BbsCodeDice.evaluate("2d6+3", authorId = 1L, topicId = 2L, postId = 3L)
        assertTrue(r.valid)
        assertNotNull(r.total)
        assertTrue(r.displayText.startsWith("ROLL : 2d6+3="))
        assertTrue(r.displayText, r.displayText.contains("=d6("))
        assertFalse(r.displayText, r.displayText.contains("=+"))
    }

    @Test
    fun `非法骰子降级为占位文案不崩`() {
        val r = BbsCodeDice.evaluate("abc", authorId = 0L, topicId = 0L, postId = 0L)
        assertFalse(r.valid)
        assertEquals("[骰子: abc]", r.displayText)
    }

    @Test
    fun `同一种子结果可复现`() {
        val a = BbsCodeDice.evaluate("1d100", seed = 1L)
        val b = BbsCodeDice.evaluate("1d100", seed = 1L)
        assertEquals(a.total, b.total)
        assertEquals(a.breakdown, b.breakdown)
    }

    @Test
    fun `不同种子结果不同`() {
        val a = BbsCodeDice.evaluate("1d100", seed = 1L)
        val b = BbsCodeDice.evaluate("1d100", seed = 2L)
        assertNotNull(a.total)
        assertNotNull(b.total)
        assertTrue(a.total != b.total)
    }
}
