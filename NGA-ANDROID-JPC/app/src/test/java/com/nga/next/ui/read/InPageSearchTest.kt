package com.nga.next.ui.read

import com.nga.webapi.model.TopicPost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 正文页页内搜索（B4.3）纯匹配逻辑测试。
 *
 * 覆盖口径：空 / 纯空白关键词、英文大小写不敏感、BBCode 标签不参与匹配、
 * `<br/>` 与 HTML 实体还原、多命中按下标升序、摘要裁剪与省略号、中文包含匹配，
 * 以及「同楼多次出现只记一条」。
 */
class InPageSearchTest {

    private fun post(content: String, pid: Long = 0L): TopicPost =
        TopicPost(pid = pid, content = content)

    @Test
    fun `空关键词返回空结果，不全部命中`() {
        val posts = listOf(post("随便一段正文"), post("另一段正文"))
        assertTrue("空关键词应无命中", searchInPage(posts, "").isEmpty())
    }

    @Test
    fun `纯空白关键词返回空结果`() {
        val posts = listOf(post("随便一段正文"))
        assertTrue("空格 / 制表 / 换行组成的关键词应无命中", searchInPage(posts, "  \t\n ").isEmpty())
    }

    @Test
    fun `英文大小写不敏感`() {
        val posts = listOf(post("Hello WORLD 与 NGA"))

        assertEquals(1, searchInPage(posts, "hello").size)
        assertEquals(1, searchInPage(posts, "WORLD").size)
        assertEquals(1, searchInPage(posts, "nga").size)
        assertTrue("不应命中不存在的词", searchInPage(posts, "there").isEmpty())
    }

    @Test
    fun `BBCode 标签本身不参与匹配`() {
        val content = "[b]加粗正文[/b] 引用块：[quote]被引用的楼[/quote] [pid=12345] " +
            "[url=https://nga.178.com]链接文字[/url]"
        val posts = listOf(post(content))

        // 标签名 / 标签参数都不是正文：搜标签关键字不应命中
        assertTrue("搜 quote 不应命中标签", searchInPage(posts, "quote").isEmpty())
        assertTrue("搜 pid 不应命中标签", searchInPage(posts, "pid").isEmpty())
        assertTrue("搜 url 不应命中标签", searchInPage(posts, "url").isEmpty())
        assertTrue("图片链接参数不应参与匹配", searchInPage(posts, "12345").isEmpty())

        // 标签夹着的正文仍可命中，且摘要里不残留标签
        val bold = searchInPage(posts, "加粗")
        assertEquals(1, bold.size)
        assertFalse("摘要不应残留 [b] 标签", "[b]" in bold.first().snippet)
        assertFalse("摘要不应残留 [/b] 标签", "[/b]" in bold.first().snippet)

        val quoted = searchInPage(posts, "被引用")
        assertEquals(1, quoted.size)
        assertFalse("摘要不应残留 [quote] 标签", "[quote]" in quoted.first().snippet)
    }

    @Test
    fun `br 标签与 HTML 实体先还原再匹配`() {
        // &amp; 解成 &；&#10; 解成换行；<br/> 解成换行；摘要里不得残留实体或标签字面量
        val content = "标题&amp;副标题<br/>第一行&#10;第二行结束"
        val posts = listOf(post(content))

        val amp = searchInPage(posts, "&副")
        assertEquals(1, amp.size)
        assertFalse("摘要不应残留 &amp;", "&amp;" in amp.first().snippet)

        val line = searchInPage(posts, "第一行")
        assertEquals(1, line.size)
        assertFalse("摘要不应残留 <br/>", "<br/>" in line.first().snippet)
        assertFalse("摘要不应残留 &#10;", "&#10;" in line.first().snippet)

        val second = searchInPage(posts, "第二行")
        assertEquals(1, second.size)
    }

    @Test
    fun `多命中结果按楼层下标升序`() {
        val posts = listOf(
            // 注意：夹具里不能出现「命中」二字（原来写成「无命中内容」，本身就命中，导致期望 2 实际 3）
            post("无关内容"),
            post("第一个命中：苹果"),
            post("也没有"),
            post("第二个命中：香蕉"),
            post("还是没有"),
        )

        val hits = searchInPage(posts, "命中")
        assertEquals(2, hits.size)
        assertEquals(listOf(1, 3), hits.map { it.postIndex })
    }

    @Test
    fun `摘要围绕命中位置裁剪并标注省略号`() {
        val body = "前".repeat(30) + "关键词" + "后".repeat(30)
        val posts = listOf(post(body))

        val hits = searchInPage(posts, "关键词")
        assertEquals(1, hits.size)
        val snippet = hits.first().snippet

        assertTrue("左侧被截断应带前省略号", snippet.startsWith("…"))
        assertTrue("右侧被截断应带后省略号", snippet.endsWith("…"))
        assertTrue("摘要应包含命中词", snippet.contains("关键词"))
        // 前后各 20 字 + 命中词 3 字 + 两端省略号 2 个，上限 45 字
        assertTrue("摘要长度应受上下文窗口约束", snippet.length <= 45)
    }

    @Test
    fun `中文按原样包含匹配`() {
        val posts = listOf(post("这是一段中文正文，讨论游戏平衡性问题"))

        assertEquals(1, searchInPage(posts, "中文").size)
        assertEquals(1, searchInPage(posts, "中文正文").size)
        assertEquals(1, searchInPage(posts, "平衡性").size)
        assertTrue("不存在的中文词不应命中", searchInPage(posts, "法文").isEmpty())
    }

    @Test
    fun `同一楼层多次出现只记一条命中`() {
        val posts = listOf(post("重复词出现两次，重复词再来一次"))

        val hits = searchInPage(posts, "重复词")
        assertEquals("同楼多次命中只出一条", 1, hits.size)
        assertEquals(0, hits.first().postIndex)
    }

    @Test
    fun `空楼层列表加关键词返回空结果`() {
        assertTrue(searchInPage(emptyList(), "任意关键词").isEmpty())
    }
}
