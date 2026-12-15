/*
 * 6.2 / 6.8 的可点目标判定与引用头解析。
 *
 * 这些逻辑刻意做成纯 Kotlin（`BbCodeLinks.kt`），跳转语义才能在这里钉住，
 * 不用起模拟器去点。AST 用 BBSCODE 解析库真实解析出来，避免手搓节点跟解析层脱节。
 */

package com.nga.next.ui.bbcode

import com.nga.bbscode.TagNode
import com.nga.bbscode.TextNode
import com.nga.bbscode.parse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BbCodeLinksTest {

    private fun firstTag(src: String): TagNode =
        parse(src).children.filterIsInstance<TagNode>().first()

    private fun link(src: String): BbCodeLink? = BbCodeLinks.of(firstTag(src))

    // ---------- 行内链接 ----------

    @Test
    fun `url 参数优先 内部文本作显示`() {
        val tag = firstTag("[url=https://bbs.nga.cn/read.php?tid=1]看这帖[/url]")
        assertEquals(BbCodeLink.Url("https://bbs.nga.cn/read.php?tid=1"), BbCodeLinks.of(tag))
        assertEquals("看这帖", BbCodeLinks.textOf(tag))
    }

    @Test
    fun `url 无参数时内部文本就是地址`() {
        val tag = firstTag("[url]https://example.com/a[/url]")
        assertEquals(BbCodeLink.Url("https://example.com/a"), BbCodeLinks.of(tag))
        assertEquals("https://example.com/a", BbCodeLinks.textOf(tag))
    }

    @Test
    fun `主题 用户 版面三种内部链接`() {
        assertEquals(BbCodeLink.Topic(42), link("[tid=42]主题[/tid]"))
        assertEquals(BbCodeLink.User(7), link("[uid=7]某人[/uid]"))
        assertEquals(BbCodeLink.Forum(650), link("[fid=650]版面[/fid]"))
    }

    @Test
    fun `pid 实测形态是 pid,tid,page`() {
        assertEquals(BbCodeLink.Floor(tid = null, pid = 9001), link("[pid=9001]Reply[/pid]"))
        // read-47389174 的真实写法：第一段 pid、第二段 tid、第三段页码
        assertEquals(BbCodeLink.Floor(tid = 47389174, pid = 878796110), link("[pid=878796110,47389174,1]Reply[/pid]"))
    }

    @Test
    fun `提及两种形态都能取到用户名`() {
        // 官方 JS 没有 `[@用户名]` 这个标签（服务端会转成 `[uid]`）。能进 AST 的只有带闭合
        // 标记的 `[at]名字[/at]`；参数形态 `[at=名字]` 靠 atUserName 兜住（不闭合时不进 AST）
        assertEquals(BbCodeLink.UserByName("某人"), link("[at]某人[/at]"))
        assertEquals("@某人", BbCodeLinks.textOf(firstTag("[at]某人[/at]")))
        val paramForm = TagNode(name = "atUser", params = mapOf("value" to "某人"))
        assertEquals(BbCodeLink.UserByName("某人"), BbCodeLinks.of(paramForm))
    }

    @Test
    fun `不可点的标签不给目标`() {
        // stid 没有站内路由；span 按官方口径是透明容器（不发明样式）
        assertNull(link("[stid=12]合集[/stid]"))
        assertNull(link("[span=color:red]文字[/span]"))
        assertNull(link("[code]let a = 1[/code]"))
    }

    @Test
    fun `显示文本缺省时退回 id`() {
        assertTrue(BbCodeLinks.textOf(firstTag("[tid=42][/tid]")).contains("42"))
        assertTrue(BbCodeLinks.textOf(firstTag("[pid=9001][/pid]")).contains("9001"))
    }

    // ---------- 引用头 ----------

    @Test
    fun `实测引用头 带 b 包裹 也能取到 tid pid 用户名 时间`() {
        // 原样取自 `NGA-WEB-API/kotlin/src/test/resources/nga/read-47389174-p1.json` 的 __R[0].content
        val children = parse(
            "[quote][pid=878796110,47389174,1]Reply[/pid] [b]Post by [uid=1679055]苍白的小猪[/uid] " +
                "(2026-08-18 11:07):[/b]<br/><br/>[s:ac:羞]现在都没啥人发了[/quote]<br/><br/>杠精太多",
        ).children.filterIsInstance<TagNode>().first().children
        val header = QuoteHeaders.parse(children)
        assertNotNull(header)
        header!!
        assertEquals(47389174L, header.tid)
        assertEquals(878796110L, header.pid)
        assertEquals(1679055L, header.authorUid)
        assertEquals("苍白的小猪", header.authorName)
        assertEquals("2026-08-18 11:07", header.time)
        // 头行整块（含那个 [b]）都被吃掉：正文里不应再出现 pid 标签或「Post by」字样
        val body = children.drop(header.bodyStart)
        assertTrue(body.none { it is TagNode && it.name == "pid" })
        assertTrue(body.none { it is TextNode && it.content.contains("Post by") })
    }

    @Test
    fun `旧式引用头 只有 uid 也能识别`() {
        val children = parse("[quote][uid=7]某人[/uid] (2024-01-02 03:04):\n正文[/quote]")
            .children.filterIsInstance<TagNode>().first().children
        val header = QuoteHeaders.parse(children)
        assertNotNull(header)
        assertEquals(7L, header!!.authorUid)
        assertNull(header.pid)
    }

    @Test
    fun `纯文字引用不当作引用头`() {
        val children = parse("[quote]这就是一段普通引用，没有头行[/quote]")
            .children.filterIsInstance<TagNode>().first().children
        assertNull(QuoteHeaders.parse(children))
    }

    @Test
    fun `引用正文里的 by 不被误判成头行`() {
        val children = parse("[quote]stand by me[/quote]")
            .children.filterIsInstance<TagNode>().first().children
        assertNull(QuoteHeaders.parse(children))
    }
}
