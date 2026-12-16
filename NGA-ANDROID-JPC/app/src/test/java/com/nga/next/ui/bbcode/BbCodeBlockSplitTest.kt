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
}
