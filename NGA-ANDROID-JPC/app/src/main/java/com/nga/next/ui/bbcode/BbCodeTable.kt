package com.nga.next.ui.bbcode

import com.nga.bbscode.BbsNode
import com.nga.bbscode.NewlineNode
import com.nga.bbscode.TagNode
import com.nga.bbscode.TextNode

/**
 * 表格归一化与列宽计算（开发计划 §6.4 / 遗留 R8）。
 *
 * 正文与版头共用同一套口径：引擎 A（Compose）用这里的网格模型 + 横滑容器渲染；
 * 引擎 B（WebView）仍输出真 HTML 表格（`BbsCodeHtml.renderTable`）。本文件不依赖
 * Compose / Android，判定规则可直接 JVM 单测。
 *
 * 口径要点：
 * - **列宽自适应**：按每列内容（最长行文本 + 行内图片）估宽，不再把所有列等分成窄条；
 * - **合并归一化**：`colspan` / `rowspan` 落到固定网格槽位，被占槽不重复画；
 * - **宽表横滑**：内在最小宽之和超过可用屏宽时，列宽不压到最小宽以下，外层横向滚动；
 * - **降级分支**：表格里没有 `tr` / `td` 时归一化为空网格，渲染层退回普通 div 铺开。
 */

/** 表格阈值常量（纯数据；渲染层换算成 dp 使用）。 */
object TableSpec {
    /** 单列最小宽（dp）：低于此值文字会被挤成竖条，宽表判定用它兜底。 */
    const val MIN_COLUMN_WIDTH_DP = 56f

    /** 单列最大宽（dp）：超长内容不独占整屏，改为换行处理。 */
    const val MAX_COLUMN_WIDTH_DP = 320f

    /** 单元格左右内边距合计（dp）。 */
    const val CELL_PADDING_HORIZONTAL_DP = 16f

    /** 单元格网格间距（dp）：0 = 连续表格线，行与行不脱离。 */
    const val CELL_GAP_DP = 0f

    /** 纯文本单字估算宽（dp，14sp 基准；CJK 按 1 字宽，ASCII 按 0.55）。 */
    const val DEFAULT_CHAR_WIDTH_DP = 8.5f

    /** 行内图片 / 表情按最小图宽计入列宽（dp）。 */
    const val IMAGE_MIN_WIDTH_DP = 40f

    /** 合并跨度上限（防 `colspan=999` 把网格撑爆）。 */
    const val MAX_SPAN = 99

    /**
     * 旧版网页表格最小布局宽（dp）：官方 `css_default.css` 对 `.ubbcode .tablecontainer .tablespacer`
     * 固定 `width: 60em`（约 960 CSS px），所有旧帖版头表格都按这条宽表容器横滑。
     * 表格含 `td width` 百分比或内在宽超过屏宽时，按此宽度做列宽基准，再交给外层横滑。
     */
    const val LEGACY_TABLE_MIN_WIDTH_DP = 960f
}

/** 归一化后的单元格。 */
data class TableCell(
    /** 起始列（归一化网格坐标，0 起）。 */
    val col: Int,
    /** 起始行（0 起）。 */
    val row: Int,
    val colspan: Int,
    val rowspan: Int,
    /** `[tr th]` 表头行。 */
    val isHeader: Boolean,
    val children: List<BbsNode>,
    /** `[td width=30]` / `[td=30]`：百分比（0..100）；`auto` / 未写 → null。 */
    val widthPercent: Float?,
    val topAlign: Boolean,
)

/** 归一化后的表格网格。 */
data class TableGrid(
    val rows: List<List<TableCell>>,
    val columnCount: Int,
    val isEmpty: Boolean,
) {
    companion object {
        val Empty = TableGrid(emptyList(), 0, isEmpty = true)
    }
}

/** 列宽计算结果（绝对 dp，渲染层直接取）。 */
data class TableWidths(
    val columnDp: List<Float>,
    /** 表格总宽（dp）；宽表时 > 可用宽，外层横滑。 */
    val totalDp: Float,
    /** 是否宽表：内在最小宽之和 > 可用宽。 */
    val wide: Boolean,
)

/**
 * 归一化 table AST → 网格。
 *
 * 遍历每个 `tr` 的 `td`：跳过被上方 `rowspan` 占用的槽位，记录单元格起止跨度，
 * 并把跨度占住的槽位标记为已占用。畸形行（缺单元格 / 多余单元格）不抛错，
 * 缺的槽位留空、多的列扩进网格。
 */
fun normalizeTable(table: TagNode): TableGrid {
    val trs = table.children.filterIsInstance<TagNode>().filter { it.name == "tr" }
    if (trs.isEmpty()) return TableGrid.Empty

    val occupied = mutableMapOf<Int, MutableSet<Int>>()
    val rows = mutableListOf<List<TableCell>>()
    var columnCount = 0

    trs.forEachIndexed { r, tr ->
        val cells = mutableListOf<TableCell>()
        var col = 0
        val tds = tr.children.filterIsInstance<TagNode>().filter { it.name == "td" || it.name == "th" }
        for (td in tds) {
            while (occupied[col]?.contains(r) == true) col++
            val colspan = spanCount(td.params["colspan"])
            val rowspan = spanCount(td.params["rowspan"])
            val cell = TableCell(
                col = col,
                row = r,
                colspan = colspan,
                rowspan = rowspan,
                isHeader = tr.params["th"] == "true" || td.name == "th",
                children = td.children,
                widthPercent = percentWidth(td.params["width"]),
                topAlign = td.params["verticalAlign"] == "top",
            )
            cells += cell
            for (dr in 0 until rowspan) {
                for (dc in 0 until colspan) {
                    occupied.getOrPut(col + dc) { mutableSetOf() } += r + dr
                }
            }
            col += colspan
        }
        rows += cells
        columnCount = maxOf(columnCount, cells.maxOfOrNull { it.col + it.colspan } ?: 0)
    }

    if (columnCount == 0) return TableGrid.Empty
    return TableGrid(rows, columnCount, isEmpty = false)
}

/** 合并跨度：非法 / 非正 → 1；封顶 [TableSpec.MAX_SPAN] 防滥用。 */
internal fun spanCount(raw: String?): Int {
    val n = raw?.trim()?.toIntOrNull() ?: return 1
    return n.coerceIn(1, TableSpec.MAX_SPAN)
}

/** 宽度百分比：`auto` / 空 / 非数字 / ≤0 → null；>100 截到 100。 */
internal fun percentWidth(raw: String?): Float? {
    val v = raw?.trim() ?: return null
    if (v.equals("auto", ignoreCase = true)) return null
    val n = v.toFloatOrNull() ?: return null
    return n.takeIf { it > 0f }?.coerceAtMost(100f)
}

/** 单列内在宽（dp）：最长行文本 + 行内图片，含单元格内边距。 */
internal fun intrinsicCellWidthDp(cell: TableCell, charWidthDp: Float): Float {
    val textW = longestLineWidth(cell.children, charWidthDp)
    val images = countImages(cell.children)
    return textW + images * TableSpec.IMAGE_MIN_WIDTH_DP + TableSpec.CELL_PADDING_HORIZONTAL_DP
}

/** 最长一行的文本估宽（dp）：CJK 按 1 字宽，ASCII / 半角按 0.55。 */
internal fun longestLineWidth(nodes: List<BbsNode>, charWidthDp: Float): Float {
    var best = 0f
    var line = 0f
    fun flush() {
        best = maxOf(best, line)
        line = 0f
    }
    for (node in nodes) {
        when (node) {
            is TextNode -> {
                for (ch in node.content) {
                    if (ch == '\n') flush() else line += charWidthDp * if (isHalfWidth(ch)) 0.55f else 1f
                }
            }
            is NewlineNode -> flush()
            is TagNode -> when (node.name) {
                // 图片 / 表情 / 随机块里的地址是资源路径，不是正文文字；按最小图宽计入，不参与行文本估宽
                "img", "smile", "attach", "randomblock" -> Unit
                else -> line += longestLineWidth(node.children, charWidthDp)
            }
        }
    }
    flush()
    return best
}

/** 半角字符（CJK 统一表意文字起点之前）。 */
private fun isHalfWidth(ch: Char): Boolean = ch.code < 0x2E80

/** 递归统计行内图片 / 表情数量（每张图计入最小图宽）。 */
internal fun countImages(nodes: List<BbsNode>): Int {
    var n = 0
    for (node in nodes) {
        when (node) {
            is TagNode -> {
                when (node.name) {
                    "img", "smile", "attach", "randomblock" -> n++
                    else -> n += countImages(node.children)
                }
            }
            else -> Unit
        }
    }
    return n
}

/**
 * 列宽分配（纯函数，无 Compose / Android 依赖）。
 *
 * 对齐官方网页 `css_default.css` 的旧帖表格口径：
 * 1. 表格最小布局宽为 `60em`（[TableSpec.LEGACY_TABLE_MIN_WIDTH_DP] = 960dp）；含 `td width`
 *    百分比或内在宽超屏时表格至少这么宽，外层 `horizontalScroll` 横滑（官方 `.tablespacer`）；
 * 2. `td width=10/80/10`（百分比总和≈100）严格按百分比分列宽；总和不足 100 的
 *    `td width=1` 只当作百分比下限，剩余宽度按内容内在宽补齐（官方七列等宽横滑版头）；
 * 3. 无百分比时按内容内在宽比例铺满目标宽；任何列不低于 [TableSpec.MIN_COLUMN_WIDTH_DP]。
 *
 * @param availableWidthDp 当前可用屏宽（Compose 侧从 `BoxWithConstraints` 取）。
 * @param charWidthDp 纯文本单字估算宽（默认 [TableSpec.DEFAULT_CHAR_WIDTH_DP]，测试可注入）。
 */
fun layoutColumns(
    grid: TableGrid,
    availableWidthDp: Float,
    charWidthDp: Float = TableSpec.DEFAULT_CHAR_WIDTH_DP,
): TableWidths {
    val n = grid.columnCount
    if (n == 0 || availableWidthDp <= 0f) return TableWidths(emptyList(), 0f, wide = false)

    val intrinsic = FloatArray(n)
    val percent = FloatArray(n)
    for (row in grid.rows) {
        for (cell in row) {
            val w = intrinsicCellWidthDp(cell, charWidthDp)
            if (w > intrinsic[cell.col]) intrinsic[cell.col] = w
            cell.widthPercent?.let { if (it > percent[cell.col]) percent[cell.col] = it }
        }
    }

    val pref = FloatArray(n) {
        intrinsic[it].coerceIn(TableSpec.MIN_COLUMN_WIDTH_DP, TableSpec.MAX_COLUMN_WIDTH_DP)
    }
    val totalMin = pref.sum()
    val hasPercent = percent.any { it > 0f }
    val percentSum = percent.sum()
    val target = (if (hasPercent || totalMin > availableWidthDp) {
        maxOf(availableWidthDp, TableSpec.LEGACY_TABLE_MIN_WIDTH_DP)
    } else {
        availableWidthDp
    }).coerceAtLeast(n * TableSpec.MIN_COLUMN_WIDTH_DP)

    val widths = FloatArray(n)
    val autoCols = (0 until n).filter { percent[it] <= 0f }
    when {
        hasPercent && autoCols.isEmpty() && percentSum >= 99.5f -> {
            // 完整百分比列（如版头 td width10/80/10）：严格按百分比分配
            val sum = percent.sum().coerceAtLeast(0.01f)
            for (i in 0 until n) widths[i] = target * percent[i] / sum
        }
        hasPercent && autoCols.isEmpty() -> {
            // 百分比总和不足 100（如七个 td width1）：百分比只是下限，余量按内在宽补
            val floors = FloatArray(n) { target * percent[it] / 100f }
            val rest = maxOf(0f, target - floors.sum())
            val weightSum = pref.sum().coerceAtLeast(0.01f)
            for (i in 0 until n) widths[i] = floors[i] + rest * pref[i] / weightSum
        }
        hasPercent -> {
            // 百分比列 + 自动列：百分比列按份额，自动列按内在宽分剩余
            var used = 0f
            for (i in 0 until n) {
                if (percent[i] > 0f) {
                    widths[i] = target * percent[i] / 100f
                    used += widths[i]
                }
            }
            val rest = maxOf(0f, target - used)
            val weightSum = autoCols.sumOf { pref[it].toDouble() }.coerceAtLeast(0.01).toFloat()
            for (i in autoCols) widths[i] = rest * pref[i] / weightSum
        }
        else -> {
            val weightSum = pref.sum().coerceAtLeast(0.01f)
            for (i in 0 until n) widths[i] = target * pref[i] / weightSum
        }
    }

    enforceMinColumnWidth(widths, target, TableSpec.MIN_COLUMN_WIDTH_DP)
    return TableWidths(widths.toList(), widths.sum(), wide = widths.sum() > availableWidthDp + 0.5f)
}

/** 把低于最小列宽的列抬到 [minWidth]，超出部分按其余列可压缩余量等比扣回，保持总宽目标。 */
private fun enforceMinColumnWidth(widths: FloatArray, target: Float, minWidth: Float) {
    var changed = true
    while (changed) {
        changed = false
        val deficit = widths.indices.sumOf { i ->
            if (widths[i] < minWidth) (minWidth - widths[i]).toDouble() else 0.0
        }.toFloat()
        if (deficit <= 0.01f) break
        for (i in widths.indices) if (widths[i] < minWidth) widths[i] = minWidth
        val reducible = widths.indices.sumOf { i -> maxOf(0f, widths[i] - minWidth).toDouble() }.toFloat()
        if (reducible <= 0.01f) break
        val excess = maxOf(0f, widths.sum() - target)
        val take = minOf(deficit, excess, reducible)
        if (take <= 0.01f) break
        for (i in widths.indices) {
            val room = widths[i] - minWidth
            if (room > 0.01f) widths[i] -= take * (room / reducible)
        }
        changed = true
    }
}
