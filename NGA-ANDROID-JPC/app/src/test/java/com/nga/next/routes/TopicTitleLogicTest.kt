package com.nga.next.routes

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 需求 3：标题占位选择与列表行标题纯文本归一（[resolveTopicTitle] / [listRowTitlePlain]）。
 *
 * 纯函数用例，不碰 Compose / API。
 */
class TopicTitleLogicTest {

    // ---- resolveTopicTitle：API 标题优先 ----

    @Test
    fun `API 标题非空时优先于外部占位`() {
        assertEquals(
            "API 回包标题",
            resolveTopicTitle(apiTitle = "API 回包标题", placeholder = "列表占位", tid = 42L),
        )
    }

    @Test
    fun `API 标题空白时用外部占位`() {
        assertEquals(
            "列表占位标题",
            resolveTopicTitle(apiTitle = "", placeholder = "列表占位标题", tid = 42L),
        )
    }

    @Test
    fun `API 标题与占位都空白时回退主题 tid`() {
        assertEquals("主题 42", resolveTopicTitle(apiTitle = "", placeholder = null, tid = 42L))
        assertEquals("主题 7", resolveTopicTitle(apiTitle = "   ", placeholder = "  ", tid = 7L))
    }

    @Test
    fun `占位为空白字符串时视同未传`() {
        assertEquals("主题 9", resolveTopicTitle(apiTitle = "", placeholder = "   ", tid = 9L))
    }

    @Test
    fun `顶栏 API 标题解码 HTML 实体`() {
        assertEquals(
            "标题&副标题",
            resolveTopicTitle(apiTitle = "标题&amp;副标题", placeholder = "占位", tid = 42L),
        )
        assertEquals(
            "don't",
            resolveTopicTitle(apiTitle = "don&#39;t", placeholder = null, tid = 42L),
        )
    }

    @Test
    fun `顶栏占位标题解码 HTML 实体`() {
        assertEquals(
            "列表占位&标题",
            resolveTopicTitle(apiTitle = "", placeholder = "列表占位&amp;标题", tid = 42L),
        )
    }

    @Test
    fun `顶栏标题摘除残留 BBCode 标签`() {
        assertEquals(
            "加粗标题",
            resolveTopicTitle(apiTitle = "[b]加粗[/b]标题", placeholder = null, tid = 42L),
        )
    }

    // ---- listRowTitlePlain：实体解码 + BBCode 标签剥离 ----

    @Test
    fun `解码 HTML 实体`() {
        assertEquals("标题&副标题", listRowTitlePlain("标题&amp;副标题"))
        assertEquals("don't", listRowTitlePlain("don&#39;t"))
    }

    @Test
    fun `剥离残留 BBCode 标签 不显露 b 等标记`() {
        assertEquals("加粗标题", listRowTitlePlain("[b]加粗[/b]标题"))
        assertEquals("红色标题", listRowTitlePlain("[color=red]红色标题[/color]"))
    }

    @Test
    fun `输入 null 或空白返回空串`() {
        assertEquals("", listRowTitlePlain(null))
        assertEquals("", listRowTitlePlain(""))
        assertEquals("", listRowTitlePlain("   "))
    }

    @Test
    fun `剥离标签后只剩空白返回空串`() {
        assertEquals("", listRowTitlePlain("[b][/b]"))
    }
}
