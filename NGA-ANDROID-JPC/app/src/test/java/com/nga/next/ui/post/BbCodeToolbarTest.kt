package com.nga.next.ui.post

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * BBCode 工具条插入逻辑（纯函数 [applyBbCodeWrap]）。
 *
 * 口径：有选区 → 标签包住选区、光标落在 close 之后；无选区 → 插入带占位词的标签并选中占位词；
 * 越界一律夹取不抛异常。
 */
class BbCodeToolbarTest {

    @Test
    fun `无选区时插入占位词并选中它`() {
        val edit = applyBbCodeWrap("hello", 5, 5, BbCodeWrap.Bold)
        assertEquals("hello[b]粗体[/b]", edit.text)
        // 选中的是「粗体」两个字符，用户直接打字即替换
        assertEquals(8, edit.selectionStart)
        assertEquals(10, edit.selectionEnd)
        assertEquals("粗体", edit.text.substring(edit.selectionStart, edit.selectionEnd))
    }

    @Test
    fun `有选区时包住选区并把光标放到闭合标签之后`() {
        val edit = applyBbCodeWrap("abcdef", 1, 4, BbCodeWrap.Italic)
        assertEquals("a[i]bcd[/i]ef", edit.text)
        // 光标在 [/i] 之后：'a'(1) + '[i]'(3) + 'bcd'(3) + '[/i]'(4) = 11
        assertEquals(11, edit.selectionStart)
        assertEquals(edit.selectionStart, edit.selectionEnd)
        assertEquals("ef", edit.text.substring(edit.selectionStart))
    }

    @Test
    fun `在文本中间插入不影响前后片段`() {
        val edit = applyBbCodeWrap("开始结束", 2, 2, BbCodeWrap.Underline)
        assertEquals("开始[u]下划线[/u]结束", edit.text)
        assertEquals("开始[u]", edit.text.substring(0, 5))
    }

    @Test
    fun `空文本也能插入`() {
        val edit = applyBbCodeWrap("", 0, 0, BbCodeWrap.Link)
        assertEquals("[url]链接地址[/url]", edit.text)
        assertEquals("[url]".length, edit.selectionStart)
    }

    @Test
    fun `选区越界按文本长度夹取`() {
        val edit = applyBbCodeWrap("abc", 99, 99, BbCodeWrap.Bold)
        assertEquals("abc[b]粗体[/b]", edit.text)
        val reversed = applyBbCodeWrap("abc", 2, 0, BbCodeWrap.Bold)
        // end < start 时按单点光标处理：在位置 2 插入
        assertEquals("ab[b]粗体[/b]c", reversed.text)
    }

    @Test
    fun `块级标签没有占位词时只落光标`() {
        val edit = applyBbCodeWrap("", 0, 0, BbCodeWrap.Quote)
        assertEquals("[quote][/quote]", edit.text)
        assertEquals("[quote]".length, edit.selectionStart)
        assertEquals(edit.selectionStart, edit.selectionEnd)
    }

    @Test
    fun `已含标签的选区可以再套一层`() {
        // "a[b]b[/b]c" 里 [b]..[/b] 占 1..9（含两端），整段套斜体
        val edit = applyBbCodeWrap("a[b]b[/b]c", 1, 9, BbCodeWrap.Italic)
        assertEquals("a[i][b]b[/b][/i]c", edit.text)
    }

    @Test
    fun `所有动作的标签名都是成对的 NGA 标签`() {
        BbCodeWrap.entries.forEach { wrap ->
            assertEquals("[", wrap.open.take(1))
            assertEquals("[/", wrap.close.take(2))
            assertEquals(wrap.open.drop(1), wrap.close.drop(2))
        }
    }
}