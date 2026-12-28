package com.nga.next.routes

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 7.19 BBCode 源码弹窗的文本还原：`read.php` 的 `content` 是 BBCode 原文，
 * 换行却是 HTML 空标签 `<br/>`（`TopicReadApi.md` §5），展示源码时必须换回 `\n`，
 * 否则整楼会挤成一行。
 */
class BbCodeSourceTest {

    @Test
    fun `br 标签还原为换行 其余原样`() {
        assertEquals(
            "第一行\n第二行[s:a2:干杯][b]粗体[/b]",
            bbCodeSourceOf("第一行<br/>第二行[s:a2:干杯][b]粗体[/b]"),
        )
    }

    @Test
    fun `大小写与带空格的自闭合标签都吃到`() {
        assertEquals("a\nb\nc", bbCodeSourceOf("a<BR >b<br />c"))
    }

    @Test
    fun `nbsp 还原为普通空格`() {
        assertEquals("空 格", bbCodeSourceOf("空&nbsp;格"))
    }

    @Test
    fun `空正文保持不变`() {
        assertEquals("", bbCodeSourceOf(""))
    }
}
