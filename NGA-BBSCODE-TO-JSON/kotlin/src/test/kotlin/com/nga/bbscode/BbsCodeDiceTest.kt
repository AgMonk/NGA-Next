/*
 * BbsCodeDice 纯逻辑单测：LCG 确定性、表达式解析、范围约束、非法降级。
 *
 * 口径：初始种子 = authorId + topicId + postId；每掷一颗骰推进一次
 * `seed = (seed × 9301 + 49297) mod 233280`，结果 `floor(seed/233280 × M) + 1`。
 */

package com.nga.bbscode

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BbsCodeDiceTest {

    @Test
    fun `固定 seed 同一表达式结果可复现`() {
        val a = BbsCodeDice.evaluate("2d6+3", authorId = 1L, topicId = 2L, postId = 3L)
        val b = BbsCodeDice.evaluate("2d6+3", authorId = 1L, topicId = 2L, postId = 3L)
        assertTrue(a.valid)
        assertNotNull(a.total)
        assertEquals(a.total, b.total)
        assertEquals(a.breakdown, b.breakdown)
    }

    @Test
    fun `1d100 结果落在 1 到 100 且种子确定`() {
        val r = BbsCodeDice.evaluate("1d100", seed = 1L)
        assertTrue(r.valid)
        val total = assertNotNull(r.total)
        assertTrue(total in 1..100)
        // seed=1 首骰 LCG：(1×9301+49297) mod 233280 = 58598 → floor(58598/233280×100)+1 = 26
        assertEquals(26, total)
    }

    @Test
    fun `不同 seed 掷出不同结果`() {
        val a = BbsCodeDice.evaluate("1d100", seed = 1L)
        val b = BbsCodeDice.evaluate("1d100", seed = 2L)
        assertNotNull(a.total)
        assertNotNull(b.total)
        assertTrue(a.total != b.total)
        assertEquals(26, a.total)
        assertEquals(30, b.total)
    }

    @Test
    fun `2d6+3 明细含两颗 d6 与固定值且每颗骰在 1 到 6`() {
        val r = BbsCodeDice.evaluate("2d6+3", seed = 0L)
        assertTrue(r.valid)
        val d6Rolls = r.rolls.filter { it.faces == 6 }
        assertEquals(2, d6Rolls.sumOf { it.values.size })
        assertTrue(r.breakdown.contains("+3"))
        for (roll in r.rolls) {
            for (v in roll.values) assertTrue(v in 1..6, "骰子结果 $v 超出 1..6")
        }
        val total = assertNotNull(r.total)
        assertTrue(total in 5..15)
    }

    @Test
    fun `1d100 加 2d50 可求值且逐颗骰受面数约束`() {
        val r = BbsCodeDice.evaluate("1d100+2d50", seed = 7L)
        assertTrue(r.valid)
        val total = assertNotNull(r.total)
        assertTrue(total >= 3)
        val dice = r.rolls.filter { it.faces > 0 }
        assertEquals(2, dice.size)
        assertEquals(1, dice[0].values.size)
        assertEquals(2, dice[1].values.size)
        dice.forEach { roll ->
            roll.values.forEach { v -> assertTrue(v in 1..roll.faces, "骰子结果 $v 超出 1..${roll.faces}") }
        }
    }

    @Test
    fun `等号后的明细不带前导加号`() {
        for (expr in listOf("1d6", "2d6+3", "1d100+2d50", "5+2d6")) {
            val r = BbsCodeDice.evaluate(expr, seed = 0L)
            assertTrue(r.valid, expr)
            assertFalse(r.breakdown.startsWith("+"), "[$expr] 明细不应以前导 + 开头：${r.breakdown}")
            assertTrue(r.displayText.contains("=" + r.breakdown + "="), r.displayText)
        }
    }

    @Test
    fun `非法与空表达式优雅降级不抛异常`() {
        for (bad in listOf("", "   ", "abc", "d0", "1d100001", "2d", "1d0", "xyz+2d6")) {
            val r = BbsCodeDice.evaluate(bad, seed = 0L)
            assertFalse(r.valid, "表达式应判非法：[$bad]")
            assertNull(r.total)
        }
    }

    @Test
    fun `种子三者皆 0 也能求值且不崩`() {
        val r = BbsCodeDice.evaluate("1d100", authorId = 0L, topicId = 0L, postId = 0L)
        assertTrue(r.valid)
        val total = assertNotNull(r.total)
        assertTrue(total in 1..100)
    }
}
