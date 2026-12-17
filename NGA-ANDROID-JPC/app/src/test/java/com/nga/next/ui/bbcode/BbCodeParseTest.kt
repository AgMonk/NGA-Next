/*
 * BbCodeParse 单测：6.14 Markdown 兼容解析封装（纯函数，不触 Android / MMKV）。
 *
 * 只测显式 `markdownCompat` 参数的 [parseBbCode]：
 * - 关闭时 Markdown 标记按原文文本节点保留；
 * - 开启时按官方 `bbscodeMd.js` 规则把 Markdown 转 BBCode 再解析；
 * - 既有 BBCode 两种模式下都正常解析；
 * - 库侧 `ParseOptions()` 默认值与封装口径一致。
 */

package com.nga.next.ui.bbcode

import com.nga.bbscode.ParseOptions
import com.nga.bbscode.TagNode
import com.nga.bbscode.TextNode
import com.nga.bbscode.tagInnerText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BbCodeParseTest {

    private fun tags(source: String, markdownCompat: Boolean): List<TagNode> =
        parseBbCode(source, markdownCompat).children.filterIsInstance<TagNode>()

    @Test
    fun `markdownCompat off keeps bold markers as plain text`() {
        val result = parseBbCode("**粗体**", markdownCompat = false)
        assertTrue(result.children.filterIsInstance<TagNode>().isEmpty())
        val textNodes = result.children.filterIsInstance<TextNode>()
        assertEquals(1, textNodes.size)
        assertEquals("**粗体**", textNodes.first().content)
    }

    @Test
    fun `markdownCompat off keeps italic and strikethrough markers as plain text`() {
        val result = parseBbCode("*斜体*~~删除~~", markdownCompat = false)
        assertTrue(result.children.filterIsInstance<TagNode>().isEmpty())
        assertEquals("*斜体*~~删除~~", result.children.filterIsInstance<TextNode>().joinToString("") { it.content })
    }

    @Test
    fun `markdownCompat on converts bold to bold tag`() {
        val tag = tags("**粗体**", markdownCompat = true).first()
        assertEquals("bold", tag.name)
        assertEquals("粗体", tagInnerText(tag))
    }

    @Test
    fun `markdownCompat on converts italic to italic tag`() {
        val tag = tags("*斜体*", markdownCompat = true).first()
        assertEquals("italic", tag.name)
        assertEquals("斜体", tagInnerText(tag))
    }

    @Test
    fun `markdownCompat on converts strikethrough to del tag`() {
        val tag = tags("~~删除~~", markdownCompat = true).first()
        // 库侧归一：[del] → canonical `strikethrough`
        assertEquals("strikethrough", tag.name)
        assertEquals("删除", tagInnerText(tag))
    }

    @Test
    fun `markdownCompat on converts markdown link to url tag`() {
        val tag = tags("[文字](https://example.com)", markdownCompat = true).first()
        assertEquals("url", tag.name)
        assertEquals("文字", tagInnerText(tag))
    }

    @Test
    fun `markdownCompat on converts markdown image to img tag`() {
        val tag = tags("![alt](https://example.com/a.png)", markdownCompat = true).first()
        assertEquals("img", tag.name)
    }

    @Test
    fun `existing bbcode parses under both modes`() {
        for (markdownCompat in listOf(false, true)) {
            val tag = tags("[b]x[/b]", markdownCompat = markdownCompat).first()
            assertEquals("bold", tag.name)
            assertEquals("x", tagInnerText(tag))
        }
    }

    @Test
    fun `raw newlines are normalized and blank lines after quote template are dropped`() {
        val raw = "[b]Reply to [tid=47523310]Topic[/tid] Post by [uid=39841854]左牵黄右擒苍[/uid] " +
            "(2026-09-09 08:22)[/b]\n\naaa把尺寸是的"
        val blocks = splitBlocks(parseBbCode(ReplyTemplate.normalize(raw), markdownCompat = false).children)
        val inline = blocks.filterIsInstance<Block.Inline>().single()
        assertEquals("aaa把尺寸是的", inline.nodes.filterIsInstance<TextNode>().joinToString("") { it.content })
        assertTrue(inline.nodes.none { it is com.nga.bbscode.NewlineNode })
    }

    @Test
    fun `default ParseOptions has markdownCompat disabled and matches wrapper`() {
        assertFalse(ParseOptions().markdownCompat)
        // 封装显式 false 与库默认选项同口径：**x** 不转标签
        val off = parseBbCode("**x**", markdownCompat = false)
        assertTrue(off.children.filterIsInstance<TagNode>().isEmpty())
        // 显式 true 才转 bold
        val on = parseBbCode("**x**", markdownCompat = true)
        assertEquals("bold", on.children.filterIsInstance<TagNode>().first().name)
    }
}
