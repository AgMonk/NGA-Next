package com.nga.next.ui.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownParserTest {

    @Test
    fun `解析开发版更新说明的标题列表行内代码并去掉 HTML 注释`() {
        val md = """
            ## 开发版构建（GitHub Actions）

            - 构建时间：2026-12-27 20:01:54（UTC+8）
            - 提交：`723d361` @ `main`
            - 构建类型：Debug（debug 签名，可覆盖安装并保留登录态）

            ### 自上次开发版（`6172bba`）以来的提交

            - android-jpc: 对齐匿名引用模板显示中文名且不可跳转 (723d361)

            <!-- dev-sha: 723d361e511b2a2b2bfb9a0b8462cdd407194114 -->
        """.trimIndent()

        val blocks = parseMarkdown(md)

        assertEquals(4, blocks.size)
        val h2 = blocks[0] as MdBlock.Heading
        assertEquals(2, h2.level)
        assertEquals("开发版构建（GitHub Actions）", h2.text)

        val list = blocks[1] as MdBlock.ListBlock
        assertEquals(3, list.items.size)
        assertTrue(list.items.all { !it.ordered && it.level == 0 })
        assertEquals("提交：`723d361` @ `main`", list.items[1].text)

        val h3 = blocks[2] as MdBlock.Heading
        assertEquals(3, h3.level)
        assertEquals("自上次开发版（`6172bba`）以来的提交", h3.text)

        val commits = blocks[3] as MdBlock.ListBlock
        assertEquals(1, commits.items.size)
        assertEquals("android-jpc: 对齐匿名引用模板显示中文名且不可跳转 (723d361)", commits.items[0].text)
    }

    @Test
    fun `解析粗体斜体删除线链接图片与行内代码`() {
        val inlines = parseMarkdownInline(
            "**粗体** *斜体* ~~删除~~ `code` [链接](https://example.com/a) ![图](https://example.com/a.png)",
        )

        assertTrue(inlines.any { it is MdInline.Strong })
        assertTrue(inlines.any { it is MdInline.Emphasis })
        assertTrue(inlines.any { it is MdInline.Strikethrough })
        assertEquals("code", inlines.filterIsInstance<MdInline.Code>().single().text)
        assertEquals("https://example.com/a", inlines.filterIsInstance<MdInline.Link>().single().url)
        assertEquals("图", inlines.filterIsInstance<MdInline.Image>().single().alt)
    }

    @Test
    fun `下划线花括号文本不被误判为强调`() {
        val inlines = parseMarkdownInline("修复画像分析缺失版面名称（索引缺失 fid 单查 __F.name） (6172bba)")

        assertTrue(inlines.none { it is MdInline.Strong })
        assertTrue(inlines.none { it is MdInline.Emphasis })
        assertEquals(
            "修复画像分析缺失版面名称（索引缺失 fid 单查 __F.name） (6172bba)",
            flattenPlain(inlines),
        )
    }

    @Test
    fun `解析自动链接与裸露链接`() {
        val inlines = parseMarkdownInline("见 <https://github.com/AgMonk/NGA-Next> 和 https://example.com/x。")

        val links = inlines.filterIsInstance<MdInline.Link>()
        assertEquals(2, links.size)
        assertEquals("https://github.com/AgMonk/NGA-Next", links[0].url)
        assertEquals("https://example.com/x", links[1].url)
    }

    @Test
    fun `解析围栏代码块并保留原始内容`() {
        val md = """
            说明：

            ```kotlin
            val a = 1
            // **不解析粗体**
            <!-- 保留在代码块内 -->
            ```

            结束
        """.trimIndent()

        val blocks = parseMarkdown(md)

        assertEquals(3, blocks.size)
        val code = blocks[1] as MdBlock.CodeBlock
        assertEquals("kotlin", code.language)
        assertEquals("val a = 1\n// **不解析粗体**\n<!-- 保留在代码块内 -->", code.code)
    }

    @Test
    fun `解析有序嵌套列表引用和分隔线`() {
        val md = """
            1. 第一项
               - 子项 A
               - 子项 B
            2. 第二项

            > 引用中的 **重点**
            >
            > 第二段

            ---
        """.trimIndent()

        val blocks = parseMarkdown(md)

        val list = blocks[0] as MdBlock.ListBlock
        assertEquals(4, list.items.size)
        assertTrue(list.items[0].ordered)
        assertFalse(list.items[1].ordered)
        assertEquals(1, list.items[1].level)
        assertEquals("子项 A", list.items[1].text)

        val quote = blocks[1] as MdBlock.Quote
        assertEquals(2, quote.blocks.size)
        assertEquals("引用中的 **重点**", (quote.blocks[0] as MdBlock.Paragraph).text)

        assertTrue(blocks[2] is MdBlock.Divider)
    }

    @Test
    fun `解析任务列表项和链接地址`() {
        val md = """
            - [x] 已完成
            - [ ] 未完成
        """.trimIndent()

        val items = (parseMarkdown(md).single() as MdBlock.ListBlock).items
        assertEquals(true to "已完成", splitTaskItem(items[0].text))
        assertEquals(false to "未完成", splitTaskItem(items[1].text))

        assertEquals("https://github.com/AgMonk/NGA-Next", resolveMarkdownUrl("/AgMonk/NGA-Next"))
        assertEquals("https://example.com", resolveMarkdownUrl("https://example.com"))
        assertNull(resolveMarkdownUrl("#anchor"))
        assertNull(resolveMarkdownUrl("javascript:alert(1)"))
    }

    private fun flattenPlain(inlines: List<MdInline>): String = buildString {
        for (inline in inlines) {
            when (inline) {
                is MdInline.Text -> append(inline.text)
                is MdInline.Code -> append(inline.text)
                is MdInline.Strong -> append(flattenPlain(inline.children))
                is MdInline.Emphasis -> append(flattenPlain(inline.children))
                is MdInline.Strikethrough -> append(flattenPlain(inline.children))
                is MdInline.Link -> append(flattenPlain(inline.children))
                is MdInline.Image -> append(inline.alt)
                MdInline.LineBreak -> append('\n')
            }
        }
    }
}