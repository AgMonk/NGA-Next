package com.nga.next.ui.post

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * AttachSnippet 纯函数单测（追踪表 12.13）：尺寸后缀归一、旧后缀剥除、BBCode 形态、
 * 选区 / 光标插入口径。
 *
 * 只测纯函数，不写 Compose instrumentation 测试；包裹选区的基础口径由
 * [PostEditorLogicTest] 与 [BbCodeToolbarTest] 钉住，这里只验证附件插入片段本身。
 */
class AttachSnippetTest {

    // ---------- attachRelativePath：五档后缀映射 ----------

    @Test
    fun `ORIGINAL 不补后缀并归一前缀`() {
        assertEquals("./mon_202301/27/a.jpg", attachRelativePath("./mon_202301/27/a.jpg", AttachSize.ORIGINAL))
        assertEquals("./mon_202301/27/a.jpg", attachRelativePath("mon_202301/27/a.jpg", AttachSize.ORIGINAL))
    }

    @Test
    fun `MEDIUM 拼中等后缀`() {
        assertEquals("./mon_x/a.jpg.medium.jpg", attachRelativePath("mon_x/a.jpg", AttachSize.MEDIUM))
    }

    @Test
    fun `THUMB 拼缩略后缀`() {
        assertEquals("./mon_x/a.jpg.thumb.jpg", attachRelativePath("mon_x/a.jpg", AttachSize.THUMB))
    }

    @Test
    fun `THUMB_S 拼小图后缀`() {
        assertEquals("./mon_x/a.jpg.thumb_s.jpg", attachRelativePath("mon_x/a.jpg", AttachSize.THUMB_S))
    }

    @Test
    fun `THUMB_SS 拼微图后缀`() {
        assertEquals("./mon_x/a.jpg.thumb_ss.jpg", attachRelativePath("mon_x/a.jpg", AttachSize.THUMB_SS))
    }

    // ---------- 旧后缀剥除 ----------

    @Test
    fun `剥掉旧小图后缀再换中等后缀`() {
        val out = attachRelativePath("./mon_x/a.jpg.thumb_s.jpg", AttachSize.MEDIUM)
        assertEquals("./mon_x/a.jpg.medium.jpg", out)
    }

    @Test
    fun `剥掉旧缩略后缀不残留半截后缀`() {
        val out = attachRelativePath("mon_x/a.jpg.thumb.jpg", AttachSize.THUMB_SS)
        assertEquals("./mon_x/a.jpg.thumb_ss.jpg", out)
    }

    // ---------- attachBbCode ----------

    @Test
    fun `图片走 img 标签带尺寸后缀`() {
        assertEquals(
            "[img]./mon_x/a.jpg.thumb.jpg[/img]",
            attachBbCode("mon_x/a.jpg", isImg = true, size = AttachSize.THUMB),
        )
    }

    @Test
    fun `非图片走 attach 标签且忽略尺寸档`() {
        assertEquals(
            "[attach]./mon_x/a.pdf[/attach]",
            attachBbCode("mon_x/a.pdf", isImg = false, size = AttachSize.THUMB_SS),
        )
        assertEquals(
            "[attach]./mon_x/a.pdf[/attach]",
            attachBbCode("./mon_x/a.pdf", isImg = false, size = AttachSize.MEDIUM),
        )
    }

    // ---------- insertSnippetAtSelection ----------

    @Test
    fun `光标在文本中间插入片段`() {
        val value = TextFieldValue("ab cd", TextRange(2))
        val next = insertSnippetAtSelection(value, "[img]./x.jpg[/img]")
        assertEquals("ab[img]./x.jpg[/img] cd", next.text)
        assertEquals(2 + "[img]./x.jpg[/img]".length, next.selection.start)
        assertEquals(next.selection.start, next.selection.end)
    }

    @Test
    fun `选区命中的片段被替换`() {
        val value = TextFieldValue("abcdef", TextRange(1, 4))
        val next = insertSnippetAtSelection(value, "[b]")
        assertEquals("a[b]ef", next.text)
        assertEquals(1 + "[b]".length, next.selection.start)
    }

    @Test
    fun `空文本从零插入`() {
        val next = insertSnippetAtSelection(TextFieldValue(""), "[attach]./a.pdf[/attach]")
        assertEquals("[attach]./a.pdf[/attach]", next.text)
        assertEquals(next.text.length, next.selection.start)
    }

    @Test
    fun `零选区在非空文本上仍按零插入不挪到文末`() {
        val next = insertSnippetAtSelection(TextFieldValue("abc", TextRange.Zero), "[s::1]")
        assertEquals("[s::1]abc", next.text)
        assertEquals("[s::1]".length, next.selection.start)
    }

    @Test
    fun `连续两次插入互不覆盖`() {
        val first = insertSnippetAtSelection(
            TextFieldValue(""),
            "[img]./a.jpg.thumb.jpg[/img]",
        )
        val second = insertSnippetAtSelection(first, "[attach]./b.pdf[/attach]")
        assertEquals(
            "[img]./a.jpg.thumb.jpg[/img][attach]./b.pdf[/attach]",
            second.text,
        )
        assertEquals(second.text.length, second.selection.start)
    }
}
