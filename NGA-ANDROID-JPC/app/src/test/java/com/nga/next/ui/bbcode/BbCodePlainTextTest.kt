package com.nga.next.ui.bbcode

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 编辑历史纯文本化（5.12）：[toPlainText] 剥掉常见 BBCode 标签与编辑留痕块、保留内文；
 * 普通方括号文本（非标签名）不能被误吃。
 */
class BbCodePlainTextTest {

    @Test
    fun `quote 标签剥离保留内文`() {
        assertEquals("被引用楼", toPlainText("[quote]被引用楼[/quote]"))
    }

    @Test
    fun `b 标签剥离保留内文`() {
        assertEquals("加粗", toPlainText("[b]加粗[/b]"))
    }

    @Test
    fun `url 参数标签剥离保留链接正文`() {
        assertEquals("链接", toPlainText("[url=https://example.com]链接[/url]"))
    }

    @Test
    fun `attach 标签剥离保留附件码`() {
        assertEquals("附件码", toPlainText("[attach]附件码[/attach]"))
    }

    @Test
    fun `img 标签剥离保留路径`() {
        assertEquals("./mon_x.jpg", toPlainText("[img]./mon_x.jpg[/img]"))
    }

    @Test
    fun `普通方括号文本不被误吃`() {
        assertEquals("这是[普通文本]内容", toPlainText("这是[普通文本]内容"))
        assertEquals("[12345] 数字括号保留", toPlainText("[12345] 数字括号保留"))
    }

    @Test
    fun `beforeeditby 留痕块整段摘掉`() {
        assertEquals("正文内容", toPlainText("[beforeeditby]25020670[/beforeeditby]正文内容"))
    }

    @Test
    fun `纯文本里实体一并还原`() {
        assertEquals("标题&副标题", toPlainText("标题&amp;副标题"))
        assertEquals("don't", toPlainText("don&#39;t"))
    }

    @Test
    fun `br 标签转换行`() {
        assertEquals("第一行\n第二行", toPlainText("第一行<br/>第二行"))
    }

    @Test
    fun `unescapeHtml 不做命名实体二次反转义`() {
        // &amp;lt; 只解一层，保留 &lt;，不能继续变成 <
        assertEquals("&lt;", BbCodeLite.unescapeHtml("&amp;lt;"))
        assertEquals("标题&副标题", BbCodeLite.unescapeHtml("标题&amp;副标题"))
        assertEquals("don't", BbCodeLite.unescapeHtml("don&#39;t"))
    }

    @Test
    fun `嵌套标签只剥标签保留文字`() {
        val out = toPlainText("[quote][b]被引用的加粗[/b][/quote]")
        assertEquals("被引用的加粗", out)
    }
}
