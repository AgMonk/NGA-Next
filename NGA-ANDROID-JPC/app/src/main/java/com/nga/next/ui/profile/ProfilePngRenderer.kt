package com.nga.next.ui.profile

import com.nga.next.data.DistributionRow
import com.nga.next.data.ProfileExport
import com.nga.next.data.ProfileReportData
import com.nga.next.data.ProfileStats

/**
 * 画像报告 PNG 的布局规划（A22，纯 Kotlin/JVM，无 Android import）。
 *
 * 与 web-vite `buildReportSvg` 的布局口径一一对应：头部信息 + 三组条形图 + 主题明细摘要；
 * 图表按前 [ProfileExport.CHART_TOP_N] 个版面绘制，其余合并「其他」。
 * 本文件只做数据规划与高度测算，位图绘制在 [ProfilePngBitmap]，便于在 JVM 单测里
 * 断言列数 / 合并结果 / 文案，不初始化 Android 框架。
 */
object ProfilePngRenderer {

    /** 左右留白（px，基准宽度 1000）。 */
    internal const val PAD = 32

    /** 布局基准宽度（px）：坐标 / 字号 / 行高都按这个宽度算，绘制时按实际宽等比缩放。 */
    internal const val BASE_WIDTH = 1000

    /** 普通柱行高（px）。 */
    internal const val ROW_H = 26

    /** 条形高度（px）。 */
    internal const val BAR_H = 16

    /** 左侧标签宽（px）。 */
    internal const val LABEL_W = 250

    /** 明细摘要最多展示多少个版面。 */
    internal const val DETAIL_GROUP_LIMIT = 20

    /** 每个版面摘要最多取多少条示例主题。 */
    internal const val DETAIL_SAMPLE_LIMIT = 3

    /** 画布最小高度（px）。 */
    internal const val MIN_HEIGHT = 320

    /** PNG 单条分布柱（前 N 个版面，其余合并「其他」）。 */
    data class PngBarItem(
        val name: String,
        val value: Int,
        val ratio: Double,
        /** 按版面名长度截断后的展示名（>18 字截 17 + …）。 */
        val clippedName: String,
    )

    /** PNG 一个分布分区（主题 / 回复 / 合计）。 */
    data class PngSection(
        val title: String,
        val items: List<PngBarItem>,
        val empty: Boolean,
    )

    /** PNG 主题明细的一个版面摘要（图片仅取每组前 3 条示例）。 */
    data class PngDetailGroup(
        val name: String,
        val count: Int,
        val samples: List<String>,
        /** 该组主题条数超过示例条数，组尾标注省略。 */
        val omitted: Boolean,
    )

    /** PNG 布局规划结果（Android 绘制层据此测量高度与坐标）。 */
    data class ProfilePngLayoutPlan(
        val title: String,
        val userName: String,
        val metaLines: List<String>,
        val sections: List<PngSection>,
        val details: List<PngDetailGroup>,
        /** 版面数超出图片摘要上限时的兜底注记（无超限时为 null）。 */
        val detailOverflowNote: String?,
        val widthPx: Int,
        val heightPx: Int,
    )

    /** 版面名截断：超过 18 字取前 17 字 + …（口径同 web-vite SVG 文本裁剪）。 */
    internal fun clipName(name: String): String =
        if (name.length > 18) name.take(17) + "…" else name

    /**
     * 明细摘要行文案：`版面名（N 条）：示例1、示例2…`；超 80 字截断。
     * 无示例主题时占位「—」；示例条数超过 [DETAIL_SAMPLE_LIMIT] 时组尾加「 …」。
     */
    internal fun detailLineText(group: PngDetailGroup): String {
        val samples = group.samples.joinToString("、").ifBlank { "—" }
        val line = "${group.name}（${group.count}）：$samples" +
            if (group.omitted) " …" else ""
        return if (line.length > 80) line.take(79) + "…" else line
    }

    private fun section(title: String, rows: List<DistributionRow>): PngSection {
        val items = ProfileStats.topWithOther(rows, ProfileExport.CHART_TOP_N).map { r ->
            PngBarItem(
                name = r.name,
                value = r.value,
                ratio = r.ratio,
                clippedName = clipName(r.name),
            )
        }
        return PngSection(title = title, items = items, empty = items.isEmpty())
    }

    /**
     * 由报告数据规划整张 PNG 的布局。
     *
     * @param widthPx 画布宽度（默认 1080；高度按内容动态测算，下限 [MIN_HEIGHT]）
     */
    fun buildPngLayout(
        data: ProfileReportData,
        forumNames: Map<Long, String> = emptyMap(),
        forumStids: Map<Long, Long> = emptyMap(),
        widthPx: Int = 1080,
    ): ProfilePngLayoutPlan {
        val content = ProfileExport.resolveReport(data, forumNames, forumStids)

        val sections = listOf(
            section("主题的版面分布", content.topicRows),
            section("回复的版面分布", content.replyRows),
            section("主题 + 回复的版面分布", content.allRows),
        )

        val detailGroups = content.groups.take(DETAIL_GROUP_LIMIT).map { g ->
            val samples = g.topics.take(DETAIL_SAMPLE_LIMIT).map {
                ProfileExport.stripSubjectTags(it.subject).ifBlank { "（无标题）" }
            }
            PngDetailGroup(
                name = g.name,
                count = g.count,
                samples = samples,
                omitted = g.topics.size > DETAIL_SAMPLE_LIMIT,
            )
        }
        val overflowNote = if (content.groups.size > DETAIL_GROUP_LIMIT) {
            "（其余 ${content.groups.size - DETAIL_GROUP_LIMIT} 个版面见 HTML / BBCode 导出）"
        } else {
            null
        }

        val userName = data.uname?.takeIf { it.isNotBlank() }?.let { "$it（uid ${data.uid}）" } ?: "uid ${data.uid}"

        // —— 高度测算（与 web-vite SVG 的 y 推进一致） ——
        var y = PAD
        y += 74 // 标题 + 用户名
        ProfileExport.buildMetaLines(data).forEach { y += 22 }
        y += 8
        for (s in sections) {
            y += 10 // 分区标题
            y += 22 // 分隔线后
            if (s.empty) {
                y += ROW_H + 10
            } else {
                y += s.items.size * ROW_H
                y += 16
            }
            y += 28 // 明细提示
        }
        // 明细摘要
        y += 10
        y += 24
        if (detailGroups.isEmpty()) {
            y += ROW_H
        } else {
            y += detailGroups.size * 22
            if (overflowNote != null) y += 22
        }
        y += PAD
        // 高度必须和坐标同口径缩放：上面的 y 是**基准宽 1000** 下的累计值，
        // 而绘制层所有坐标都乘了 sx = widthPx / BASE_WIDTH。之前直接把基准值当像素高，
        // 宽度 1080 时底部就会被裁掉约 8%（2026-12-18 修复「PNG 导出内容不全」）。
        val sx = widthPx.toDouble() / BASE_WIDTH
        val heightPx = maxOf(
            (MIN_HEIGHT * sx).toInt(),
            kotlin.math.ceil(y * sx).toInt(),
        )

        return ProfilePngLayoutPlan(
            title = "用户画像分析",
            userName = userName,
            metaLines = ProfileExport.buildMetaLines(data),
            sections = sections,
            details = detailGroups,
            detailOverflowNote = overflowNote,
            widthPx = widthPx,
            heightPx = heightPx,
        )
    }
}
