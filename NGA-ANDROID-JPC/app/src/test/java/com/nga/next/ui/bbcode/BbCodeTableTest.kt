/*
 * 表格口径单测（§6.4 / R8）：归一化网格、colspan/rowspan 合并、列宽自适应、宽表判定、降级分支。
 *
 * 纯函数来自 `ui/bbcode/BbCodeTable.kt`，不依赖 Compose / Android；AST 由 BBSCODE 解析库产出。
 * 既有断言（BbCodeEngineTest / BbsCodeHtmlTest）未删未放宽，这里只新增。
 */

package com.nga.next.ui.bbcode

import com.nga.bbscode.TagNode
import com.nga.bbscode.parse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BbCodeTableTest {

    private fun tableOf(src: String): TagNode =
        parse(src).children.filterIsInstance<TagNode>().first { it.name == "table" }

    @Test
    fun `simple 2x2 grid keeps row and column order`() {
        val grid = normalizeTable(
            tableOf("[table][tr][td]A[/td][td]B[/td][/tr][tr][td]C[/td][td]D[/td][/tr][/table]"),
        )
        assertFalse(grid.isEmpty)
        assertEquals(2, grid.columnCount)
        assertEquals(2, grid.rows.size)

        val row0 = grid.rows[0]
        assertEquals(0, row0[0].col)
        assertEquals(1, row0[1].col)
        assertTrue(row0.all { it.colspan == 1 && it.rowspan == 1 })

        val row1 = grid.rows[1]
        assertEquals(0, row1[0].col)
        assertEquals(1, row1[1].col)
    }

    @Test
    fun `colspan expands columns and merges slots`() {
        val grid = normalizeTable(
            tableOf("[table][tr][td colspan=2]宽[/td][/tr][tr][td]A[/td][td]B[/td][/tr][/table]"),
        )
        assertEquals(2, grid.columnCount)

        val head = grid.rows[0].single()
        assertEquals(0, head.col)
        assertEquals(2, head.colspan)
        assertEquals(1, head.rowspan)

        val row1 = grid.rows[1]
        assertEquals(0, row1[0].col)
        assertEquals(1, row1[1].col)
    }

    @Test
    fun `rowspan occupies lower slots`() {
        val grid = normalizeTable(
            tableOf("[table][tr][td rowspan=2]高[/td][td]B[/td][/tr][tr][td]D[/td][/tr][/table]"),
        )
        assertEquals(2, grid.columnCount)

        val head = grid.rows[0]
        assertEquals(0, head[0].col)
        assertEquals(2, head[0].rowspan)
        assertEquals(1, head[1].col)

        // 第二行第 0 列被上方 rowspan 占住，起始列必须落到 1
        val row1 = grid.rows[1]
        assertEquals(1, row1.single().col)
        assertEquals(1, row1.single().colspan)
    }

    @Test
    fun `mixed colspan and rowspan normalize grid`() {
        val grid = normalizeTable(
            tableOf("[table][tr][td colspan=2 rowspan=2]X[/td][td]Y[/td][/tr][tr][td]Z[/td][/tr][/table]"),
        )
        assertEquals(3, grid.columnCount)

        val head = grid.rows[0]
        assertEquals(0, head[0].col)
        assertEquals(2, head[0].colspan)
        assertEquals(2, head[0].rowspan)
        assertEquals(2, head[1].col)

        val row1 = grid.rows[1]
        assertEquals(2, row1.single().col)
    }

    @Test
    fun `short row does not crash and leaves blank slots`() {
        val grid = normalizeTable(
            tableOf("[table][tr][td]A[/td][/tr][tr][td]B[/td][td]C[/td][td]D[/td][/tr][/table]"),
        )
        assertEquals(3, grid.columnCount)
        assertEquals(1, grid.rows[0].size)
        assertEquals(0, grid.rows[0].single().col)
        assertEquals(3, grid.rows[1].size)
    }

    @Test
    fun `invalid span coerces to one`() {
        val grid = normalizeTable(
            tableOf("[table][tr][td colspan=0 rowspan=x]A[/td][/tr][/table]"),
        )
        val cell = grid.rows[0].single()
        assertEquals(1, cell.colspan)
        assertEquals(1, cell.rowspan)
    }

    @Test
    fun `percent width parsed auto and blank become null`() {
        val grid = normalizeTable(
            tableOf("[table][tr][td width=30]A[/td][td width=auto]B[/td][td]C[/td][/tr][/table]"),
        )
        val row = grid.rows[0]
        assertEquals(30f, row[0].widthPercent!!, 0.01f)
        assertEquals(null, row[1].widthPercent)
        assertEquals(null, row[2].widthPercent)
    }

    @Test
    fun `percent over 100 clamps and non numeric becomes null`() {
        assertEquals(100f, percentWidth("150")!!, 0.01f)
        assertEquals(null, percentWidth("auto"))
        assertEquals(null, percentWidth(""))
        assertEquals(null, percentWidth("abc"))
        assertEquals(null, percentWidth("-5"))
    }

    @Test
    fun `intrinsic width counts text and images`() {
        val grid = normalizeTable(
            tableOf("[table][tr][td]甲乙丙[img]https://img.nga.cn/a.jpg[/img][/td][/tr][/table]"),
        )
        val cell = grid.rows[0].single()
        val w = intrinsicCellWidthDp(cell, TableSpec.DEFAULT_CHAR_WIDTH_DP)
        val textOnly = longestLineWidth(cell.children, TableSpec.DEFAULT_CHAR_WIDTH_DP)
        assertTrue(w >= textOnly + TableSpec.IMAGE_MIN_WIDTH_DP)
        assertEquals(1, countImages(cell.children))
    }

    @Test
    fun `layout fills available width when table is not wide`() {
        val grid = normalizeTable(
            tableOf("[table][tr][td]A[/td][td]B[/td][/tr][/table]"),
        )
        val widths = layoutColumns(grid, availableWidthDp = 360f)
        assertFalse(widths.wide)
        assertEquals(2, widths.columnDp.size)
        // 表铺满屏宽；每列不低于最小宽
        assertEquals(360f, widths.totalDp, 0.01f)
        assertTrue(widths.columnDp.all { it >= TableSpec.MIN_COLUMN_WIDTH_DP - 0.01f })
    }

    @Test
    fun `explicit percent column gets wider share`() {
        val grid = normalizeTable(
            tableOf("[table][tr][td width=60]A[/td][td width=20]B[/td][/tr][/table]"),
        )
        val widths = layoutColumns(grid, availableWidthDp = 360f)
        assertTrue(widths.wide)
        assertEquals(TableSpec.LEGACY_TABLE_MIN_WIDTH_DP, widths.totalDp, 0.01f)
        assertTrue(widths.columnDp[0] > widths.columnDp[1])
        val ratio = widths.columnDp[0] / widths.columnDp[1]
        assertTrue("ratio=$ratio 应在 1.5~3.5 之间", ratio in 1.5f..3.5f)
    }

    @Test
    fun `header width10 80 10 follows percentage on legacy 60em table width`() {
        val grid = normalizeTable(
            tableOf(
                "[table][tr]" +
                    "[td width10]左列内容[/td]" +
                    "[td width80][randomblock][img]https://img.nga.cn/banner.png[/img][/randomblock][/td]" +
                    "[td width10]右列内容[/td]" +
                    "[/tr][/table]",
            ),
        )
        val widths = layoutColumns(grid, availableWidthDp = 411f)
        assertTrue(widths.wide)
        assertEquals(TableSpec.LEGACY_TABLE_MIN_WIDTH_DP, widths.totalDp, 0.05f)
        assertEquals(96f, widths.columnDp[0], 0.05f)
        assertEquals(768f, widths.columnDp[1], 0.05f)
        assertEquals(96f, widths.columnDp[2], 0.05f)
    }

    @Test
    fun `seven width1 columns use content weight on legacy table width instead of 1 percent`() {
        val cells = listOf("甲", "乙乙", "丙丙丙", "丁丁丁丁", "戊戊戊戊戊", "己己己己己己", "庚庚庚庚庚庚庚")
            .joinToString("") { "[td width1]$it[/td]" }
        val grid = normalizeTable(tableOf("[table][tr]$cells[/tr][/table]"))
        val widths = layoutColumns(grid, availableWidthDp = 411f)
        assertTrue(widths.wide)
        assertEquals(TableSpec.LEGACY_TABLE_MIN_WIDTH_DP, widths.totalDp, 0.05f)
        assertTrue("列宽不能退化成 1% 窄条: ${widths.columnDp}", widths.columnDp.all { it > 56f })
        // 内容越长列越宽（按内在宽补齐余量）
        assertTrue(widths.columnDp.zipWithNext().all { (a, b) -> a <= b + 0.01f })
    }

    @Test
    fun `randomblock image path is not counted as table text width`() {
        val cell = normalizeTable(
            tableOf("[table][tr][td][randomblock][img]./mon_202411/10/-ov04zQkds-2innZ16T3cSyq-46.png[/img][/randomblock][/td][/tr][/table]"),
        ).rows[0].single()
        val textW = longestLineWidth(cell.children, TableSpec.DEFAULT_CHAR_WIDTH_DP)
        assertEquals(0f, textW, 0.01f)
        assertEquals(1, countImages(cell.children))
    }

    @Test
    fun `wide table keeps min widths and flags scroll`() {
        val long = "甲乙丙丁戊己庚辛壬癸甲乙丙丁戊己庚辛壬癸"
        val grid = normalizeTable(
            tableOf("[table][tr][td]$long[/td][td]$long[/td][td]$long[/td][td]$long[/td][/tr][/table]"),
        )
        val widths = layoutColumns(grid, availableWidthDp = 200f)
        assertTrue(widths.wide)
        // 宽表：总宽超过可用宽，列宽不压到最小宽以下
        assertTrue(widths.totalDp > 200f)
        assertTrue(widths.columnDp.all { it >= TableSpec.MIN_COLUMN_WIDTH_DP - 0.01f })
        assertEquals(4, widths.columnDp.size)
    }

    @Test
    fun `degenerate table reports empty and falls back to plain div`() {
        val grid = normalizeTable(tableOf("[table]纯文本，没有表格结构[/table]"))
        assertTrue(grid.isEmpty)
        val widths = layoutColumns(grid, availableWidthDp = 360f)
        assertTrue(widths.columnDp.isEmpty())
        assertFalse(widths.wide)
        assertEquals(0f, widths.totalDp, 0.01f)
    }

    @Test
    fun `header row flagged`() {
        val grid = normalizeTable(
            tableOf("[table][tr th][td]头[/td][/tr][/table]"),
        )
        assertTrue(grid.rows[0].single().isHeader)
    }

    @Test
    fun `empty available width yields empty widths without crash`() {
        val grid = normalizeTable(
            tableOf("[table][tr][td]A[/td][td]B[/td][/tr][/table]"),
        )
        val widths = layoutColumns(grid, availableWidthDp = 0f)
        assertTrue(widths.columnDp.isEmpty())
        assertFalse(widths.wide)
        assertNotNull(grid)
    }
}
