package com.nga.next.ui.profile

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.nga.next.data.ProfileExport
import com.nga.next.data.ProfileReportData

/**
 * 画像报告 PNG 位图绘制（A22）。
 *
 * 实现约束（开发计划 §20.3 / D39）：不引第三方图表 / 位图库、不依赖 Compose 截图；
 * 仅用 [Bitmap] + [Canvas] + [Paint] 纯位图绘制。布局规划与文案口径见 [ProfilePngRenderer]，
 * 与 web-vite `buildReportSvg` 一一对应：头部信息 + 三组条形图（前 12 个版面，其余合并「其他」）
 * + 主题明细摘要。
 *
 * 线程与回收：
 * - [render] 有测量与绘制耗时，**必须在后台线程调用**，不要在主线程直接触发；
 * - 返回的 [Bitmap] 由调用方持有，使用完毕后调用 [Bitmap.recycle] 释放；
 *   本函数不在返回前回收（调用方可能还要预览 / 分享）。
 */
object ProfilePngBitmap {

    /** 基准宽度（px），实际画布宽 / 基准宽 = 坐标与字号的缩放系数（口径见 [ProfilePngRenderer.BASE_WIDTH]）。 */
    private const val BASE_WIDTH = ProfilePngRenderer.BASE_WIDTH

    /** 条形圆角半径（px，基准宽度）。 */
    private const val BAR_RADIUS = 8f

    /**
     * 把报告渲染成一张 PNG 位图。
     *
     * @param widthPx 画布宽度（默认 1080；高度按内容动态测算，下限见 [ProfilePngRenderer.MIN_HEIGHT]）
     */
    fun render(
        data: ProfileReportData,
        forumNames: Map<Long, String> = emptyMap(),
        forumStids: Map<Long, Long> = emptyMap(),
        widthPx: Int = 1080,
    ): Bitmap {
        val plan = ProfilePngRenderer.buildPngLayout(data, forumNames, forumStids, widthPx)
        val sx = widthPx.toDouble() / BASE_WIDTH

        val bitmap = Bitmap.createBitmap(widthPx, plan.heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // 白色底
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        canvas.drawRect(0f, 0f, widthPx.toFloat(), plan.heightPx.toFloat(), bgPaint)

        val titlePaint = paint("#1d2430", 26f, sx, bold = true)
        val userNamePaint = paint("#4b5563", 15f, sx)
        val metaPaint = paint("#4b5563", 13f, sx)
        val sectionTitlePaint = paint("#1d2430", 17f, sx, bold = true)
        val labelPaint = paint("#374151", 13f, sx)
        val valuePaint = paint("#4b5563", 12f, sx)
        val notePaint = paint("#9aa4b2", 11f, sx)
        val emptyPaint = paint("#9aa4b2", 13f, sx)
        val detailPaint = paint("#4b5563", 12f, sx)
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#e5e9f0") }
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#eef1f5") }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#4080ff") }

        fun x(base: Int): Float = (base * sx).toFloat()
        fun y(base: Int): Float = (base * sx).toFloat()

        var cy = ProfilePngRenderer.PAD
        // —— 头部 ——
        canvas.drawText(plan.title, x(ProfilePngRenderer.PAD), y(cy + 26), titlePaint)
        canvas.drawText(plan.userName, x(ProfilePngRenderer.PAD), y(cy + 52), userNamePaint)
        cy += 74
        for (line in plan.metaLines) {
            canvas.drawText(line, x(ProfilePngRenderer.PAD), y(cy), metaPaint)
            cy += 22
        }
        cy += 8

        // —— 三组条形图 ——
        for (section in plan.sections) {
            canvas.drawText(section.title, x(ProfilePngRenderer.PAD), y(cy), sectionTitlePaint)
            cy += 10
            canvas.drawRect(
                x(ProfilePngRenderer.PAD), y(cy),
                x(BASE_WIDTH - ProfilePngRenderer.PAD), (y(cy) + (1 * sx).toFloat()),
                dividerPaint,
            )
            cy += 22

            if (section.empty) {
                canvas.drawText("（无记录）", x(ProfilePngRenderer.PAD + 4), y(cy), emptyPaint)
                cy += ProfilePngRenderer.ROW_H + 10
            } else {
                val max = section.items.maxOf { it.value }.coerceAtLeast(1)
                val barX = ProfilePngRenderer.PAD + ProfilePngRenderer.LABEL_W
                // 基准宽坐标系内算条形宽度，右侧给数值文案预留 VALUE_LABEL_W
                val barW = BASE_WIDTH - ProfilePngRenderer.PAD * 2 - ProfilePngRenderer.LABEL_W - VALUE_LABEL_W
                for (item in section.items) {
                    canvas.drawText(item.clippedName, x(ProfilePngRenderer.PAD), y(cy + 12), labelPaint)
                    // 轨道
                    canvas.drawRoundRect(
                        RectF(x(barX), y(cy + 2), x(barX + barW), y(cy + 2 + ProfilePngRenderer.BAR_H)),
                        (BAR_RADIUS * sx).toFloat(), (BAR_RADIUS * sx).toFloat(), trackPaint,
                    )
                    // 填充（最短 2px，避免值为 0 时看不见）
                    val fillW = (item.value.toDouble() / max * barW)
                        .coerceAtLeast(2.0)
                        .coerceAtMost(barW.toDouble())
                    canvas.drawRoundRect(
                        RectF(x(barX), y(cy + 2), x(barX + fillW.toInt()), y(cy + 2 + ProfilePngRenderer.BAR_H)),
                        (BAR_RADIUS * sx).toFloat(), (BAR_RADIUS * sx).toFloat(), fillPaint,
                    )
                    canvas.drawText(
                        "${item.value} (${ProfileExport.formatPct(item.ratio)})",
                        x(barX + barW + 10), y(cy + 14), valuePaint,
                    )
                    cy += ProfilePngRenderer.ROW_H
                }
                cy += 16
            }
            canvas.drawText(
                "明细见 HTML / BBCode 导出的完整表格（此处按前 ${ProfileExport.CHART_TOP_N} 个版面绘制）",
                x(ProfilePngRenderer.PAD), y(cy), notePaint,
            )
            cy += 28
        }

        // —— 主题明细摘要（按版面列出，图片仅取每组前 3 条示例） ——
        canvas.drawText("主题明细（按版面）", x(ProfilePngRenderer.PAD), y(cy), sectionTitlePaint)
        cy += 10
        canvas.drawRect(
            x(ProfilePngRenderer.PAD), y(cy),
            x(BASE_WIDTH - ProfilePngRenderer.PAD), (y(cy) + (1 * sx).toFloat()),
            dividerPaint,
        )
        cy += 24

        if (plan.details.isEmpty()) {
            canvas.drawText("（无主题记录）", x(ProfilePngRenderer.PAD), y(cy), emptyPaint)
            cy += ProfilePngRenderer.ROW_H
        } else {
            val detailMaxWidth = x(BASE_WIDTH - ProfilePngRenderer.PAD * 2)
            for (group in plan.details) {
                drawEllipsized(
                    canvas,
                    ProfilePngRenderer.detailLineText(group),
                    x(ProfilePngRenderer.PAD),
                    y(cy),
                    detailPaint,
                    detailMaxWidth,
                )
                cy += 22
            }
            plan.detailOverflowNote?.let {
                drawEllipsized(canvas, it, x(ProfilePngRenderer.PAD), y(cy), emptyPaint, detailMaxWidth)
                cy += 22
            }
        }

        return bitmap
    }

    /** 数值文案预留宽度（基准宽 px）。 */
    private const val VALUE_LABEL_W = 120

    /** 按像素宽度截断并追加 …（避免长文本超出画布右边界被裁切）。 */
    private fun drawEllipsized(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        paint: Paint,
        maxWidth: Float,
    ) {
        if (paint.measureText(text) <= maxWidth) {
            canvas.drawText(text, x, y, paint)
            return
        }
        val ellipsisWidth = paint.measureText("…")
        val count = paint.breakText(text, true, (maxWidth - ellipsisWidth).coerceAtLeast(0f), null)
        canvas.drawText(text.take(count) + "…", x, y, paint)
    }

    /** 构造一个基础文本画笔：指定颜色 / 字号（基准宽度口径，按 sx 缩放）/ 是否加粗。 */
    private fun paint(hexColor: String, baseSize: Float, sx: Double, bold: Boolean = false): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor(hexColor)
            textSize = (baseSize * sx).toFloat()
            isFakeBoldText = bold
        }
}
