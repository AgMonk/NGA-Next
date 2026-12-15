/*
 * 正文 HTML 实体解码：实测楼内存在多层转义（`&amp;#160;`、`&amp;amp;#10;`），
 * 2026-12-15 真机在 12.2 讨论楼里直接印出了 `&#10;`。这里把「解到不动点」钉住。
 */

package com.nga.next.ui.bbcode

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BbCodeEntityTest {

    private fun render(raw: String): String = BbCodeLite.render(raw).text

    @Test
    fun `单层数字实体解成对应字符`() {
        // &#160; 是 NBSP，不是普通空格
        assertEquals("空格\u00A0后文", render("空格&#160;后文"))
    }

    @Test
    fun `双层转义也能解`() {
        val out = render("A&amp;#10;B")
        assertFalse("不应残留 &#10;：[$out]", "&#10;" in out)
        assertTrue("应当换成换行：[$out]", out.contains('\n'))
    }

    @Test
    fun `三层转义解到不动点`() {
        val nl = render("A&amp;amp;#10;B")
        assertFalse("不应残留 &#10;：[$nl]", "&#10;" in nl)
        assertTrue("应当换成换行：[$nl]", nl.contains('\n'))

        val nbsp = render("A&amp;amp;amp;#160;B")
        assertFalse("不应残留 &#160;：[$nbsp]", "&#160;" in nbsp)
        assertTrue("应当换成 NBSP：[$nbsp]", nbsp.contains('\u00A0'))
    }

    @Test
    fun `普通文本与不认识的实体原样保留`() {
        assertEquals("普通文字加粗", render("普通文字[b]加粗[/b]"))
        assertTrue("未知实体应原样保留：[${render("&unknown; 原样")}]", render("&unknown; 原样").contains("&unknown;"))
    }

    @Test
    fun `真机采样不再漏成字面量`() {
        val out = render("就这水平&amp;#10;我申请加入装备设计")
        assertFalse("不应残留 &#10;：[$out]", "&#10;" in out)
        assertTrue("应当真的换行：[$out]", out.contains('\n'))
    }
}