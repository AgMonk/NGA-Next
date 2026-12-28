package com.nga.webapi.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 版面权限页解析契约测试（需求 4）：
 *
 * - 纯文本 / 无链接：退化成单个文本片段，[PrivilegeSection.body] 保持旧的去标签纯文本；
 * - 用户链接 `<a href='/nuke.php?func=ucp&uid=<UID>'>名</a>` 解成 [PrivilegePart.UserLink]，
 *   链接展示名保留；单 / 多链接、`&amp;` 转义、HTML 实体与空白都要归一；
 * - 非 `func=ucp` 链接不当作用户中心链接，回落成纯文本。
 */
class PrivilegeParseTest {

    @Test
    fun `纯文本 退化成单个文本片段`() {
        val page = privilegePageOf(listOf("<h4 class=\"til\">版面层级</h4><b>公开版面</b>，任何访客可浏览。"))

        val section = page.sections.single()
        assertEquals("版面层级", section.title)
        assertEquals("公开版面，任何访客可浏览。", section.body)
        assertEquals(listOf(PrivilegePart.Text("公开版面，任何访客可浏览。")), section.parts)
    }

    @Test
    fun `无 h4 时整段作为一节`() {
        val page = privilegePageOf(listOf("一段没有标题的权限说明"))

        val section = page.sections.single()
        assertEquals("版面权限", section.title)
        assertEquals("一段没有标题的权限说明", section.body)
    }

    @Test
    fun `单个用户链接 解出 uid 与展示名`() {
        val html = "<h4 class=\"til\">管理员</h4>版主：<a href='/nuke.php?func=ucp&uid=553117'>月弧</a> 负责本版。"
        val page = privilegePageOf(listOf(html))

        val section = page.sections.single()
        assertEquals(
            listOf(
                PrivilegePart.Text("版主："),
                PrivilegePart.UserLink(553117, "月弧"),
                PrivilegePart.Text("负责本版。"),
            ),
            section.parts,
        )
        // 纯文本字段兼容旧调用：链接名拼回正文
        assertEquals("版主：月弧负责本版。", section.body)
    }

    @Test
    fun `多个用户链接 依次解出`() {
        val html = """
            <h4>版主团队</h4>
            <a href="/nuke.php?func=ucp&uid=111">甲</a>
            <a href='/nuke.php?func=ucp&uid=222&foo=bar'>乙</a>
        """.trimIndent()
        val page = privilegePageOf(listOf(html))

        val parts = page.sections.single().parts
        assertEquals(
            listOf(
                PrivilegePart.UserLink(111, "甲"),
                PrivilegePart.UserLink(222, "乙"),
            ),
            parts.filterIsInstance<PrivilegePart.UserLink>(),
        )
    }

    @Test
    fun `href 带 amp 转义 仍能解析 uid`() {
        val html = "<a href='/nuke.php?func=ucp&amp;uid=987654'>名字</a>"
        val parts = privilegePartsOf(html)

        assertEquals(listOf(PrivilegePart.UserLink(987654, "名字")), parts)
    }

    @Test
    fun `非 ucp 链接 回落纯文本 不产出 UserLink`() {
        val html = "<a href='/thread.php?tid=123456'>一个主题</a> 与 <a href='/nuke.php?__lib=ucp&__act=get'>API 形态</a>"
        val parts = privilegePartsOf(html)

        assertTrue(parts.filterIsInstance<PrivilegePart.UserLink>().isEmpty())
        assertEquals("一个主题与API 形态", parts.joinToString("") { (it as PrivilegePart.Text).text })
    }

    @Test
    fun `HTML 实体与空白 两遍解码并压缩`() {
        val html = "<h4>条件</h4>威望 &amp;gt; 0&nbsp;&nbsp;注册满 30 天<br/>第二行"
        val page = privilegePageOf(listOf(html))

        val body = page.sections.single().body
        assertTrue(body.contains("威望 > 0"))
        assertTrue(body.contains("注册满 30 天"))
        assertTrue(body.contains("\n第二行"))
        assertFalse(body.contains("&amp;"))
    }

    @Test
    fun `uid 非数字或缺失 不产出 UserLink`() {
        val parts = privilegePartsOf("<a href='/nuke.php?func=ucp&uid=abc'>无名氏</a>")
        assertTrue(parts.filterIsInstance<PrivilegePart.UserLink>().isEmpty())
        assertEquals("无名氏", parts.joinToString("") { (it as PrivilegePart.Text).text })
    }

    @Test
    fun `空片段返回空页`() {
        assertTrue(privilegePageOf(emptyList()).isEmpty)
        assertTrue(privilegePageOf(listOf("   ")).isEmpty)
    }
}
