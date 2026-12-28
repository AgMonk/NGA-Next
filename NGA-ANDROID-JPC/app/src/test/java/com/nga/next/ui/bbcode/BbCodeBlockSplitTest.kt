/*
 * BbCodeContent 块划分单测：相邻块级图片之间夹的纯换行 / 空白段落不单独成块，
 * 避免连续图片被空行撑开间隔（Bug：tid=48117946 主楼连续图片间隔过大）。
 */

package com.nga.next.ui.bbcode

import com.nga.bbscode.NewlineNode
import com.nga.bbscode.parse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BbCodeBlockSplitTest {

    @Test
    fun `相邻图片之间的纯换行段落被剔除并按行拆分流式行`() {
        val blocks = splitBlocks(
            parse("[img]https://img.nga.cn/a.jpg[/img]<br/>[img]https://img.nga.cn/b.jpg[/img]").children,
        )
        val inline = blocks.filterIsInstance<Block.Inline>().single()
        val rows = buildFlowRows(inline.nodes)
        assertEquals(2, rows.size)
        assertTrue(rows.all { row -> row.singleOrNull() is FlowItem.Image })
    }

    @Test
    fun `行内链接包裹的图片保留在行内流并保留链接包裹语义`() {
        val blocks = splitBlocks(
            parse("[url=https://bbs.nga.cn/read.php?tid=1][img]https://img.nga.cn/a.jpg[/img] 发帖排版指南[/url]").children,
        )
        val inline = blocks.filterIsInstance<Block.Inline>().single()
        val items = buildFlowRows(inline.nodes).single()
        val image = items.filterIsInstance<FlowItem.Image>().single()
        assertEquals("https://bbs.nga.cn/read.php?tid=1", image.link?.params?.get("value"))
        val text = items.filterIsInstance<FlowItem.Text>().single()
        val urlWrapper = text.nodes.single() as com.nga.bbscode.TagNode
        assertEquals("url", urlWrapper.name)
    }

    @Test
    fun `连续图片被链接分别包裹时同行并排且各保留自己的链接`() {
        val blocks = splitBlocks(
            parse(
                "[url=https://a.com][img]https://img.nga.cn/a.jpg[/img][/url]" +
                    "[url=https://b.com][img]https://img.nga.cn/b.jpg[/img][/url]",
            ).children,
        )
        val inline = blocks.filterIsInstance<Block.Inline>().single()
        val items = buildFlowRows(inline.nodes).single().filterIsInstance<FlowItem.Image>()
        assertEquals(2, items.size)
        assertEquals(listOf("https://a.com", "https://b.com"), items.map { it.link?.params?.get("value") })
    }

    @Test
    fun `版头徽标同行且右侧 gif 作为右浮动块留在同一行`() {
        val raw = "[url=https://gf-cn.sunborngame.com/][img]./mon_201801/11/logo.jpg[/img][/url]" +
            "[url=/read.php?tid=9268613][img]./mon_201809/16/guide.png[/img][color=silver]发帖排版指南[/color][/url]" +
            "[r][url=/read.php?tid=16567977][img]./mon_201801/13/a.gif[/img][/url]" +
            "[url=/read.php?tid=16566528][img]./mon_201801/11/b.gif[/img][/url][/r]" +
            "<br/>======<br/>"
        val blocks = splitBlocks(parse(raw).children)
        val inline = blocks.filterIsInstance<Block.Inline>().single()
        val rows = buildFlowRows(inline.nodes)
        assertEquals(2, rows.size)
        val header = rows[0]
        assertEquals(2, header.count { it is FlowItem.Image })
        assertEquals(1, header.count { it is FlowItem.Text })
        val right = header.filterIsInstance<FlowItem.Aligned>().single()
        assertEquals("right", right.direction)
        assertEquals(2, right.rows.single().count { it is FlowItem.Image })
        assertEquals("======", rows[1].filterIsInstance<FlowItem.Text>().single().nodes.filterIsInstance<com.nga.bbscode.TextNode>().joinToString("") { it.content })
        assertTrue(flowHasFlowContent(inline.nodes))
    }

    @Test
    fun `含文字与行内标签的段落保留`() {
        val blocks = splitBlocks(parse("文字[b]粗[/b]").children)
        assertEquals(1, blocks.size)
        assertTrue(blocks.first() is Block.Inline)
    }

    @Test
    fun `行内段首尾的换行被剔除`() {
        val blocks = splitBlocks(parse("<br/>文字<br/>").children)
        assertEquals(1, blocks.size)
        val inline = blocks.first() as Block.Inline
        assertTrue(inline.nodes.none { it is NewlineNode })
    }

    @Test
    fun `行内段连续换行压缩为一个`() {
        val blocks = splitBlocks(parse("文字<br/><br/>[b]粗[/b]").children)
        assertEquals(1, blocks.size)
        val inline = blocks.first() as Block.Inline
        val newlines = inline.nodes.count { it is NewlineNode }
        assertEquals(1, newlines)
    }

    @Test
    fun `多处段落连续换行均压成一个且不产生大段空白`() {
        val blocks = splitBlocks(parse("段一<br/><br/>段二<br/><br/><br/><br/>段三").children)
        assertEquals(1, blocks.size)
        val inline = blocks.first() as Block.Inline
        assertEquals(2, inline.nodes.count { it is NewlineNode })
    }

    @Test
    fun `目标贴主楼多段落正文压缩为五个单换行`() {
        val raw = "小黄龙正确的识破学习路径<br/><br/>黑猴上线已经两年了，对于这位黄师傅的机制还有诸多误解，这次咱们一次讲明白<br/><br/>" +
            "黄师傅的[弹刀]机制：在空闲和大部分出招过程中，黄师傅会读取玩家的劈棍切手技指令并触发反制动作<br/><br/>" +
            "空闲时的反制动作必定打断切手技，反制成功会给黄师傅叠能量加速他的大招释放<br/><br/>" +
            "如果是出招过程中触发的反制动作，当你的切手时机足够晚时可以识破成功并打断他的动作，但这种操作对新手难度太高，不是正确的方向<br/><br/>" +
            "所以实际上我们需要找到的是那些[不会触发反制动作的招式]，我们能看到的绝大多数无伤视频中的绝大多数识破都是这些招式"
        val blocks = splitBlocks(parse(raw).children)
        assertEquals(1, blocks.size)
        val inline = blocks.first() as Block.Inline
        assertEquals(5, inline.nodes.count { it is NewlineNode })
    }

    @Test
    fun `列表首尾与条目间的换行不产生空列表项`() {
        val listTag = parse("[list]<br/>[*] 甲<br/>[*] 乙<br/>[/list]").children
            .filterIsInstance<com.nga.bbscode.TagNode>()
            .first { it.name == "list" }
        val items = splitListItems(listTag.children)
        assertEquals(2, items.size)
    }

    @Test
    fun `纯换行与空白的列表条目被剔除`() {
        val listTag = parse("[list][*]甲<br/>[*]<br/>[*]乙[/list]").children
            .filterIsInstance<com.nga.bbscode.TagNode>()
            .first { it.name == "list" }
        val items = splitListItems(listTag.children)
        assertEquals(2, items.size)
    }
}
