/*
 * 回复/引用模板头的识别与字段提取（纯 Kotlin，真实解析库出 AST）。
 *
 * 钉住：引用模板识别为 QUOTE、回复模板识别为 REPLY、[pid] 楼层链接保留、uid 可跳用户中心、
 * 时间按 yyyy-MM-dd HH:mm 提取（前后括号可有可无）、正文节点完整保留且去掉开头换行。
 */

package com.nga.next.ui.bbcode

import com.nga.bbscode.BbsNode
import com.nga.bbscode.TagNode
import com.nga.bbscode.TextNode
import com.nga.bbscode.parse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuoteTemplateHeaderTest {

    private fun firstQuoteTag(raw: String): TagNode {
        val normalized = ReplyTemplate.normalize(raw)
        val quote = parse(normalized).children.filterIsInstance<TagNode>().first { it.name == "quote" }
        return quote
    }

    private fun headerOf(raw: String): QuoteTemplateHeader? =
        extractQuoteTemplateHeader(firstQuoteTag(raw).children)

    private fun List<BbsNode>.plainText(): String = joinToString("") { node ->
        when (node) {
            is TextNode -> node.content
            is TagNode -> node.children.plainText()
            else -> ""
        }
    }

    @Test
    fun `引用模板 识别 pid 用户 时间 并保留正文`() {
        val raw = "[quote][pid=878796110,47389174,1]Reply[/pid] " +
            "[b]Post by [uid=1679055]苍白的小猪[/uid] (2026-08-18 11:07):[/b]" +
            "<br/><br/>引用正文内容[/quote]"
        val header = headerOf(raw)!!

        assertEquals(QuoteTemplateKind.QUOTE, header.kind)
        assertEquals(BbCodeLink.Floor(tid = 47389174, pid = 878796110), header.action)
        assertEquals(878796110L, header.floor?.pid)
        assertEquals(1679055L, header.uid)
        assertEquals("苍白的小猪", header.userName)
        assertEquals("2026-08-18 11:07", header.time)
        assertTrue(header.body.isNotEmpty())
        assertEquals("引用正文内容", header.body.plainText())
        assertFalse(header.body.plainText().contains("Post by"))
    }

    @Test
    fun `时间前后括号可以不存在 全角括号也能匹配`() {
        val noParens = headerOf(
            "[quote][pid=10,20,1]Reply[/pid] [b]Post by [uid=30]张三[/uid] 2026-12-17 09:05:[/b]正文[/quote]",
        )!!
        assertEquals("张三", noParens.userName)
        assertEquals("2026-12-17 09:05", noParens.time)

        val fullWidth = headerOf(
            "[quote][pid=10,20,1]Reply[/pid] [b]Post by [uid=30]张三[/uid]（2026-12-17 09:05）:[/b]正文[/quote]",
        )!!
        assertEquals("2026-12-17 09:05", fullWidth.time)
    }

    @Test
    fun `回复模板归一后识别为 REPLY 且没有引用正文`() {
        val raw = "[b]Reply to [pid=889982152,48045991,1]Reply[/pid] Post by " +
            "[uid=38362600]嬉笑风雷[/uid] (2026-12-05 18:04)[/b]<br/><br/>太好了"
        val header = headerOf(raw)!!

        assertEquals(QuoteTemplateKind.REPLY, header.kind)
        assertEquals(BbCodeLink.Floor(tid = 48045991, pid = 889982152), header.action)
        assertEquals(38362600L, header.uid)
        assertEquals("嬉笑风雷", header.userName)
        assertEquals("2026-12-05 18:04", header.time)
        // 回复模板的 quote 只包住模板头，正文在 quote 外面
        assertTrue(header.body.isEmpty())
    }

    @Test
    fun `没有 pid 时仍能提取用户名与时间 但不能生成加号按钮的 floor`() {
        val header = headerOf(
            "[quote][b]Post by [uid=7]李四[/uid] (2026-01-02 03:04):[/b]<br/>正文[/quote]",
        )!!
        assertEquals(QuoteTemplateKind.QUOTE, header.kind)
        assertNull(header.action)
        assertNull(header.floor)
        assertEquals(7L, header.uid)
        assertEquals("李四", header.userName)
        assertEquals("2026-01-02 03:04", header.time)
        assertEquals("正文", header.body.plainText())
    }

    @Test
    fun `用户链接识别只到 uid 标签为止 不把后面正文里的 uid 当被回复人`() {
        val header = headerOf(
            "[quote][pid=10,20,1]Reply[/pid] " +
                "[b]Post by 张三 (2026-12-17 09:05): 正文提到 [uid=999]李四[/uid][/b][/quote]",
        )!!
        assertEquals("张三", header.userName)
        assertNull(header.uid)

        // uid 标签内即便多包了时间，名字也只取到时间前
        val wrapped = headerOf(
            "[quote][pid=10,20,1]Reply[/pid] " +
                "[b]Post by [uid=30]张三 2026-12-17 09:05[/uid]:[/b]正文[/quote]",
        )!!
        assertEquals(30L, wrapped.uid)
        assertEquals("张三", wrapped.userName)

        // [uid] 用户名截止到 [/uid] 前：标签后的附带文字不并入用户名
        val afterClose = headerOf(
            "[quote][pid=10,20,1]Reply[/pid] " +
                "[b]Post by [uid=30]张三[/uid] 备注文字 (2026-12-17 09:05):[/b]正文[/quote]",
        )!!
        assertEquals(30L, afterClose.uid)
        assertEquals("张三", afterClose.userName)
        assertEquals("2026-12-17 09:05", afterClose.time)
    }

    @Test
    fun `匿名回复模板用户名只取到 uid 标签结束 不含标签后的楼层附注`() {
        // tid=47523310 5 楼真实样本：匿名 uid 标签后有 [color=gray](3楼)[/color]
        val raw = "[b]Reply to [pid=890632744,47523310,1]Reply[/pid] Post by " +
            "[uid]#anony_58753c3a3f8373a17de4e88ba35046b6[/uid]" +
            "[color=gray](3楼)[/color] (2026-12-11 21:24)[/b]<br/><br/>你看不到吗"
        val header = headerOf(raw)!!

        assertEquals(QuoteTemplateKind.REPLY, header.kind)
        assertEquals(890632744L, header.floor?.pid)
        assertEquals(47523310L, header.floor?.tid)
        assertNull(header.uid)
        assertEquals("己柳龙丁蓝佘", header.userName)
        assertEquals("2026-12-11 21:24", header.time)
    }

    @Test
    fun `匿名引用模板负 uid 显示中文匿名名且不可跳转`() {
        // pid=892131363 的真实引用：匿名楼被引用时是 [uid=-1]子师蒙癸祝戚[/uid]
        val raw = "[quote][pid=892130472,37938704,11346]Reply[/pid] [b]Post by " +
            "[uid=-1]子师蒙癸祝戚[/uid][color=gray](226906楼)[/color] (2026-12-27 19:11):[/b]" +
            "<br/>引用正文[/quote]"
        val header = headerOf(raw)!!

        assertEquals(QuoteTemplateKind.QUOTE, header.kind)
        assertEquals(892130472L, header.floor?.pid)
        assertNull(header.uid)
        assertEquals("子师蒙癸祝戚", header.userName)
        assertEquals("2026-12-27 19:11", header.time)
    }

    @Test
    fun `普通引用与普通加粗文本不会被误判成模板`() {
        assertNull(headerOf("[quote=某人]正文[/quote]"))
        assertNull(
            headerOf("[quote][b]Post by 这不是模板[/b]正文[/quote]"),
        )
        // 没有 Post by 字样、也没有时间的普通可点击回复内容
        assertNull(
            headerOf("[quote][pid=1,2]Reply[/pid] [b]普通加粗[/b]正文[/quote]"),
        )
    }
}