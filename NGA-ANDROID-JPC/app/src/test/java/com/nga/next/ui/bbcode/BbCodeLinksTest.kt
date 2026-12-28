/*
 * 6.2 / 6.8 的可点目标判定（含链接标签子内容 / pid / 匿名 uid 口径）。
 *
 * 这些逻辑刻意做成纯 Kotlin（`BbCodeLinks.kt`），跳转语义才能在这里钉住，
 * 不用起模拟器去点。AST 用 BBSCODE 解析库真实解析出来，避免手搓节点跟解析层脱节。
 */

package com.nga.next.ui.bbcode

import com.nga.bbscode.TagNode
import com.nga.bbscode.parse
import com.nga.webapi.model.anonymousNameOf
import org.junit.Assert.assertEquals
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
    fun `匿名 uid 不挂用户链接 显示中文匿名名`() {
        val hex = "#anony_d336230eb421f412160655e58c448a62"
        val tag = firstTag("[uid=$hex]$hex[/uid]")
        // 匿名串没有用户中心可跳（web-vite 865-870）：不产生可点目标
        assertNull(BbCodeLinks.of(tag))
        assertEquals(anonymousNameOf(hex), BbCodeLinks.textOf(tag))
    }

    @Test
    fun `负 uid 匿名桶不挂用户链接且展示中文匿名名`() {
        val tag = firstTag("[uid=-1]子师蒙癸祝戚[/uid]")
        assertNull(BbCodeLinks.of(tag))
        assertEquals("子师蒙癸祝戚", BbCodeLinks.anonymousDisplayOf(tag))
        assertEquals("子师蒙癸祝戚", BbCodeLinks.textOf(tag))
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

    // ---------- 链接标签子内容 / 回退（对齐 web-vite） ----------

    @Test
    fun `pid 缺参数时回落标签间内容`() {
        assertEquals(BbCodeLink.Floor(tid = null, pid = 9001), link("[pid]9001[/pid]"))
        assertEquals(
            BbCodeLink.Floor(tid = 47389174, pid = 878796110),
            link("[pid]878796110,47389174,1[/pid]"),
        )
    }

    @Test
    fun `pid 无效或非正数不生成楼层链接`() {
        assertNull(link("[pid=0]无效[/pid]"))
        assertNull(link("[pid=-5]无效[/pid]"))
        assertNull(link("[pid=abc]无效[/pid]"))
        assertNull(link("[pid=123,0]无 tid[/pid]")?.let { (it as BbCodeLink.Floor).tid })
        assertEquals(BbCodeLink.Floor(tid = null, pid = 123), link("[pid=123,0]无 tid[/pid]"))
    }

    @Test
    fun `tid 缺参数时回落标签间内容`() {
        assertEquals(BbCodeLink.Topic(42), link("[tid]42[/tid]"))
        assertNull(link("[tid=0]无效[/tid]"))
    }

    @Test
    fun `bbslink 两种形态都产生外链且保留标签间内容显示`() {
        val withParam = firstTag("[bbslink=https://bbs.nga.cn/read.php?tid=1]看帖[/bbslink]")
        assertEquals(BbCodeLink.Url("https://bbs.nga.cn/read.php?tid=1"), BbCodeLinks.of(withParam))
        assertEquals("看帖", BbCodeLinks.textOf(withParam))
        val innerOnly = firstTag("[bbslink]https://bbs.nga.cn/read.php?tid=2[/bbslink]")
        assertEquals(BbCodeLink.Url("https://bbs.nga.cn/read.php?tid=2"), BbCodeLinks.of(innerOnly))
        assertEquals("https://bbs.nga.cn/read.php?tid=2", BbCodeLinks.textOf(innerOnly))
    }

    @Test
    fun `匿名 uid 展示名取自匿名映射而不是原始匿名串`() {
        val hex = "#anony_d336230eb421f412160655e58c448a62"
        val tag = firstTag("[uid=$hex]$hex[/uid]")
        assertEquals(anonymousNameOf(hex), BbCodeLinks.anonymousDisplayOf(tag))
        assertNull(BbCodeLinks.anonymousDisplayOf(firstTag("[uid=7]某人[/uid]")))
    }

    @Test
    fun `quote 保留全部子节点且 value 参数可作引用头`() {
        val quoteTag = firstTag(
            "[quote][pid=878796110,47389174,1]Reply[/pid] [b]Post by [uid=1679055]苍白的小猪[/uid] " +
                "(2026-08-18 11:07):[/b]<br/><br/>正文[/quote]",
        )
        // 解析层不再剥离引用头：所有子节点都在，由渲染层按普通 BBCode 渲染
        assertTrue(quoteTag.children.isNotEmpty())
        assertEquals(BbCodeLink.Floor(tid = 47389174, pid = 878796110), BbCodeLinks.of(quoteTag.children.filterIsInstance<TagNode>().first()))
        val withValue = parse("[quote=某人]正文[/quote]").children.filterIsInstance<TagNode>().first()
        assertEquals("某人", withValue.params["value"])
        assertTrue(withValue.children.isNotEmpty())
    }

    // ---------- 正文 `[@用户名]` 提及（用户中心入口，2026-12-21） ----------

    @Test
    fun `mention splits at names out of plain text`() {
        val segs = BbCodeMentions.split("你好 [@某人] 和 [@12345] 结束")
        assertEquals(
            listOf(
                BbCodeMentions.Segment.Text("你好 "),
                BbCodeMentions.Segment.Mention(raw = "[@某人]", name = "某人"),
                BbCodeMentions.Segment.Text(" 和 "),
                BbCodeMentions.Segment.Mention(raw = "[@12345]", name = "12345"),
                BbCodeMentions.Segment.Text(" 结束"),
            ),
            segs,
        )
    }

    @Test
    fun `mention regex requires two chars and does not span closing brackets`() {
        // 官方 bbscode.js:840 要求 2~20 字符，单字不匹配；多个提及不能像官方 `.` 那样并成一段
        assertTrue(BbCodeMentions.split("[@甲]").single() is BbCodeMentions.Segment.Text)
        val segs = BbCodeMentions.split("[@甲甲][@乙乙]")
        assertEquals(
            listOf(
                BbCodeMentions.Segment.Mention("[@甲甲]", "甲甲"),
                BbCodeMentions.Segment.Mention("[@乙乙]", "乙乙"),
            ),
            segs,
        )
        // 跨换行不匹配；名字内部首尾空白会 trim 掉
        assertTrue(BbCodeMentions.split("[@甲甲\n乙乙]").single() is BbCodeMentions.Segment.Text)
        assertEquals(
            BbCodeMentions.Segment.Mention("[@ 某人 ]", "某人"),
            BbCodeMentions.split("[@ 某人 ]").single(),
        )
    }
}
