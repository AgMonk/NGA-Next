package com.nga.bbscode

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 实体反转义纯函数（[decodeHtmlEntities]）用例：
 * 命名实体 / 十进制 / 十六进制 / `&nbsp;` 全覆盖；命名实体只解一层，不二次反转义；
 * 未知实体与非法码位原样保留。
 */
class HtmlEntitiesTest {

    @Test
    fun `命名实体还原`() {
        assertEquals("<", decodeHtmlEntities("&lt;"))
        assertEquals(">", decodeHtmlEntities("&gt;"))
        assertEquals("\"", decodeHtmlEntities("&quot;"))
        assertEquals("'", decodeHtmlEntities("&apos;"))
        assertEquals("空格\u00A0后文", decodeHtmlEntities("空格&nbsp;后文"))
        assertEquals("\u2003\u2003标题", decodeHtmlEntities("&emsp;&emsp;标题"))
        assertEquals("A\u2002B\u2009C", decodeHtmlEntities("A&ensp;B&thinsp;C"))
    }

    @Test
    fun `十进制数字实体还原`() {
        assertEquals("'", decodeHtmlEntities("&#39;"))
        assertEquals("{", decodeHtmlEntities("&#123;"))
        assertEquals("空格\u00A0后文", decodeHtmlEntities("空格&#160;后文"))
    }

    @Test
    fun `十六进制数字实体还原`() {
        assertEquals("'", decodeHtmlEntities("&#x27;"))
        assertEquals("😀", decodeHtmlEntities("&#x1F600;"))
        assertEquals("😀", decodeHtmlEntities("&#X1F600;"))
    }

    @Test
    fun `不做命名实体二次反转义 amp-lt 只还原一层`() {
        // &amp;lt; 解一层后保留 &lt;，不能继续变成 <
        assertEquals("&lt;", decodeHtmlEntities("&amp;lt;"))
        assertEquals("&quot;", decodeHtmlEntities("&amp;quot;"))
        assertEquals("&gt;", decodeHtmlEntities("&amp;gt;"))
    }

    @Test
    fun `amp 套数字实体逐轮解到残留`() {
        assertEquals("A\nB", decodeHtmlEntities("A&amp;#10;B"))
        assertEquals("A\nB", decodeHtmlEntities("A&amp;amp;#10;B"))
        assertEquals("A\u00A0B", decodeHtmlEntities("A&amp;amp;amp;#160;B"))
    }

    @Test
    fun `未知实体原样保留`() {
        val out = decodeHtmlEntities("&unknown; 普通文本")
        assertEquals("&unknown; 普通文本", out)
        assertTrue("&#10;" !in out, "不应残留 &#10;：[$out]")
    }

    @Test
    fun `非法码位实体原样保留`() {
        assertEquals("&#0;", decodeHtmlEntities("&#0;"))
        assertEquals("&#x110000;", decodeHtmlEntities("&#x110000;"))
        assertEquals("&#xD800;", decodeHtmlEntities("&#xD800;"))
    }

    @Test
    fun `纯文本直通`() {
        val plain = "这是一段没有实体的普通文本"
        assertEquals(plain, decodeHtmlEntities(plain))
        assertTrue(decodeHtmlEntities("").isEmpty())
    }

    @Test
    fun `实体混排保留普通括号文本`() {
        val out = decodeHtmlEntities("标题&amp;副标题 [不是实体]")
        assertEquals("标题&副标题 [不是实体]", out)
    }
}
