package com.nga.next.ui.bbcode

import com.nga.bbscode.BbsNode
import com.nga.bbscode.TagNode

/**
 * BBCode 双引擎的引擎选择（开发计划 §6.4）。
 *
 * 自动规则（§6.4 的既定口径）：AST 里出现引擎 A 做不了的排版 → 引擎 B（WebView）：
 * - `fixsize` / `style` / `parentfitwidth` / `aligntobottom`：绝对定位版头，A 只做定高框简化；
 * - `iframe`：内嵌页面只有 WebView 能跑；
 * - 表格带 `colspan` / `rowspan`：A 的表格是按行铺开的，合并单元格会丢结构。
 * `album` 已从名单里摘掉（D7：A 能出封面 + 张数 + 站内查看器，B 只有封面和计数）。
 * 其余一律原生（快、不吃 WebView 内存、随主题即时变色）。
 */
enum class BbCodeEngineSetting(val key: String, val label: String) {
    AUTO("auto", "自动"),
    NATIVE("native", "原生"),
    WEBVIEW("webview", "WebView"),
    ;

    companion object {
        fun of(key: String): BbCodeEngineSetting =
            entries.firstOrNull { it.key == key } ?: AUTO
    }
}

enum class BbCodeRenderEngine { NATIVE, WEBVIEW }

object BbCodeEngine {

    /** 引擎 A 渲染不了 / 只能降级的标签。 */
    private val WEBVIEW_ONLY_TAGS = setOf(
        "fixsize", "style", "parentfitwidth", "aligntobottom", "iframe",
    )

    fun choose(nodes: List<BbsNode>, setting: BbCodeEngineSetting): BbCodeRenderEngine =
        when (setting) {
            BbCodeEngineSetting.NATIVE -> BbCodeRenderEngine.NATIVE
            BbCodeEngineSetting.WEBVIEW -> BbCodeRenderEngine.WEBVIEW
            BbCodeEngineSetting.AUTO ->
                if (needsWebView(nodes)) BbCodeRenderEngine.WEBVIEW else BbCodeRenderEngine.NATIVE
        }

    private fun needsWebView(nodes: List<BbsNode>): Boolean {
        for (node in nodes) {
            when (node) {
                is TagNode -> {
                    if (node.name in WEBVIEW_ONLY_TAGS) return true
                    if (node.name == "table" && hasMergedCell(node)) return true
                    if (needsWebView(node.children)) return true
                }
                else -> Unit
            }
        }
        return false
    }

    private fun hasMergedCell(table: TagNode): Boolean =
        table.children.any { row ->
            row is TagNode && row.name == "tr" && row.children.any { cell ->
                cell is TagNode && cell.name == "td" &&
                    (cell.params.containsKey("colspan") || cell.params.containsKey("rowspan"))
            }
        }
}
