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
    fun `相邻图片之间的纯换行段落被剔除`() {
        val blocks = splitBlocks(
            parse("[img]https://img.nga.cn/a.jpg[/img]\n[img]https://img.nga.cn/b.jpg[/img]").children,
        )
        assertEquals(2, blocks.size)
        assertTrue(blocks.all { it is Block.Tag })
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
