/*
 * 回复模板归一（对齐 web-vite `BbsCodeRender.vue:49-96`）的纯字符串预处理单测。
 *
 * 覆盖：开头 Reply to 模板剥离、`[b]Reply to…[/b]` 套 quote、匿名 uid 模板替换、
 * 裸 `#anony_<hex>` 兜底，以及大小写 / 空格容错。解析层不在这层，这里只钉字符串口径。
 */

package com.nga.next.ui.bbcode

import com.nga.webapi.model.anonymousNameOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplyTemplateTest {

    private val HEX = "#anony_d336230eb421f412160655e58c448a62"
    private val ANON_NAME = anonymousNameOf(HEX)!!

    @Test
    fun `stripReplyTo 剥离开头 Reply to 模板 保留正文`() {
        val raw =
            "[b]Reply to [tid=48072949]Topic[/tid] Post by [uid=666120]Vincero[/uid] " +
                "(2026-12-09 21:32)[/b]<br/><br/>正文内容"
        assertEquals("正文内容", ReplyTemplate.normalize(raw, stripReplyTo = true))
    }

    @Test
    fun `stripReplyTo 不影响普通正文`() {
        val raw = "这就是一段普通正文，没有模板"
        assertEquals(raw, ReplyTemplate.normalize(raw, stripReplyTo = true))
        assertEquals(raw, ReplyTemplate.normalize(raw))
    }

    @Test
    fun `非 strip 模式 Reply to 整段套 quote`() {
        val raw = "[b]Reply to [tid=48072949]Topic[/tid] Post by [uid=666120]Vincero[/uid] " +
            "(2026-12-09 21:32)[/b]正文"
        val out = ReplyTemplate.normalize(raw)
        assertTrue(out.startsWith("[quote][b]Reply to"))
        assertTrue(out.endsWith("[/b][/quote]正文"))
    }

    @Test
    fun `匿名 uid 模板替换成中文匿名名 并保留 uid 标签边界`() {
        val out = ReplyTemplate.normalize("[uid]$HEX[/uid] 说点什么")
        assertEquals("[uid]$ANON_NAME[/uid] 说点什么", out)
        assertFalse(out.contains("#anony_"))
    }

    @Test
    fun `裸 anony 残留兜底替换成中文匿名名`() {
        val out = ReplyTemplate.normalize("看到 $HEX 的发言")
        assertEquals("看到 $ANON_NAME 的发言", out)
        assertFalse(out.contains("#anony_"))
    }

    @Test
    fun `标签大小写与前后空格容错`() {
        val out = ReplyTemplate.normalize("[UID]  $HEX  [/UID]")
        assertEquals("[uid]$ANON_NAME[/uid]", out)
    }

    @Test
    fun `匿名替换不影响普通 uid 链接文本`() {
        val raw = "[uid=666120]Vincero[/uid] 的发言"
        assertEquals(raw, ReplyTemplate.normalize(raw))
    }

    @Test
    fun `Reply 形态模板也能剥离`() {
        val raw =
            "[b]Reply to [pid=878796110]Reply[/pid] Post by [uid=1679055]苍白的小猪[/uid] " +
                "(2026-08-18 11:07)[/b]<br/><br/>引用正文"
        assertEquals("引用正文", ReplyTemplate.normalize(raw, stripReplyTo = true))
    }
}
