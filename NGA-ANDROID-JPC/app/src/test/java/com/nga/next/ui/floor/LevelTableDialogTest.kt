/*
 * 声望等级表弹窗纯函数单测（5.19）：
 * - 最高档「rank 及以上」，其余档「rank ~ 上一档 rank-1」；
 * - 空列表 → 表格行为空，空态文案带 / 不带版面名各一条；
 * - rank 相同相邻项、负数 rank 都不抛异常，文案按原公式退化。
 *
 * 只测纯函数，不碰 Compose runtime / Robolectric。
 */

package com.nga.next.ui.floor

import com.nga.webapi.model.CustomLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LevelTableDialogTest {

    private fun levelsOf(vararg items: Pair<Int, String>): List<CustomLevel> =
        items.map { (rank, name) -> CustomLevel(rank = rank, name = name) }

    @Test
    fun `two level rows carry correct name rank and range`() {
        val rows = levelRowsOf(levelsOf(5000 to "大V", 0 to "路人"))

        assertEquals(2, rows.size)
        assertEquals(LevelRow("大V", 5000, "5000 及以上"), rows[0])
        assertEquals(LevelRow("路人", 0, "0 ~ 4999"), rows[1])
    }

    @Test
    fun `three levels middle row is rank to previous rank minus one`() {
        val rows = levelRowsOf(levelsOf(10000 to "大佬", 5000 to "中坚", -21000 to "泡沫"))

        assertEquals(3, rows.size)
        assertEquals("10000 及以上", rows[0].range)
        assertEquals("5000 ~ 9999", rows[1].range)
        // 最低档为负数 rank：照常参与减法，区间上界取上一档减一
        assertEquals("-21000 ~ 4999", rows[2].range)
    }

    @Test
    fun `single level only shows 及以上`() {
        val rows = levelRowsOf(levelsOf(21000 to "镜花水月"))

        assertEquals(1, rows.size)
        assertEquals(LevelRow("镜花水月", 21000, "21000 及以上"), rows[0])
    }

    @Test
    fun `empty levels produce empty rows`() {
        assertTrue(levelRowsOf(emptyList()).isEmpty())
    }

    @Test
    fun `empty text names the forum when present`() {
        assertEquals("「水区」没有自定义声望等级", levelTableEmptyText("水区"))
    }

    @Test
    fun `empty text falls back when forum name null or blank`() {
        assertEquals("当前版面无自定义声望等级", levelTableEmptyText(null))
        assertEquals("当前版面无自定义声望等级", levelTableEmptyText("   "))
    }

    @Test
    fun `adjacent equal ranks do not throw`() {
        val rows = levelRowsOf(levelsOf(5000 to "甲", 5000 to "乙", 0 to "丙"))

        assertEquals(3, rows.size)
        assertEquals("5000 及以上", rows[0].range)
        // 同 rank 相邻：区间退化为「rank ~ rank-1」，属于配表异常，文案不炸
        assertEquals("5000 ~ 4999", rows[1].range)
        assertEquals("0 ~ 4999", rows[2].range)
    }
}
