package com.nga.webapi.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/**
 * `read.php` HTML 降级解析（`TopicHtmlParser`）：用线上实测抓回来的真实 HTML 页面做回归。
 *
 * 样本来源（2026-12-30 实测）：
 * - `read-37938704-author-60871278-p1.html`：tid=37938704&authorid=60871278，只看作者**单页**筛选视图
 *   （无 `__PAGE`，7 行 lou=0..6），同参数的 JSON `__ROWS=7`；全帖 `setDefault[11]`=227111（全帖楼层数）。
 * - `read-37938704-author-42140880-p1.html`：tid=37938704&authorid=42140880 只看作者**多页**第 1 页
 *   （`__PAGE`={1:3,2:1,3:20}，20 行 lou=0..19），JSON `__ROWS=43`（全帖第 3 页 lou=40..42）。
 * - `read-47523310-author-39841854-p1.html`：tid=47523310（个人版面 fid=-993945）只看作者单页；
 *   个人版面的 `__REPUTATIONS` 值在 HTML 里是**字符串**（`"39841854":"1749"`）且 `"0"` 排在最后。
 */
class TopicHtmlParserTest {

    private fun resource(name: String): String =
        requireNotNull(javaClass.classLoader?.getResourceAsStream("html/$name")) { "缺少测试样本 html/$name" }
            .bufferedReader(Charsets.UTF_8).use { it.readText() }

    @Test
    fun `只看作者 单页 HTML 降级 totalRows 为筛选后层数 而不是全帖回复数+1`() {
        val html = resource("read-37938704-author-60871278-p1.html")
        val page = TopicHtmlParser.parse(html, tid = 37938704L, pageHint = "1", filterAuthorId = 60871278L)
        assertEquals("7 行 lou=0..6 → 筛选后 7 层（JSON __ROWS=7）", 7, page.totalRows)
        assertEquals(7, page.posts.size)
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 6), page.posts.map { it.lou })
        assertEquals("全帖楼层数仍在 header.replies（HTML 口径直接取 setDefault[11]）", 227111, page.header?.replies)
        assertEquals("分页器只该有 1 页", 1, (page.totalRows + page.rowsPage - 1) / page.rowsPage)
    }

    @Test
    fun `只看作者 多页 HTML 降级 总页数不缩水`() {
        val html = resource("read-37938704-author-42140880-p1.html")
        val page = TopicHtmlParser.parse(html, tid = 37938704L, pageHint = "1", filterAuthorId = 42140880L)
        // 第 1 页 20 行 lou=0..19，总页数 3 → 下限按「末页起点 + 1」= 41；JSON __ROWS=43
        assertEquals(41, page.totalRows)
        assertEquals(3, (page.totalRows + page.rowsPage - 1) / page.rowsPage)
        assertEquals(1, page.page)
    }

    @Test
    fun `只看作者 HTML 降级 解析行尾无分号的 __CUSTOM_LEVEL 自定义声望等级`() {
        val html = resource("read-37938704-author-60871278-p1.html")
        val page = TopicHtmlParser.parse(html, tid = 37938704L, pageHint = "1", filterAuthorId = 60871278L)
        val meta = page.userMeta
        assertEquals(21, meta.customLevels.size)
        assertEquals(3000, meta.customLevels.first().rank)
        assertEquals("智能AI(过去式)", meta.customLevels.first().name)
        assertEquals(-21000, meta.customLevels.last().rank)
        assertEquals("妹妹酱", meta.customLevels.last().name)
        assertEquals("16LAB研究员", meta.levelNameOf(1000))
        assertEquals("妹妹酱", meta.levelNameOf(-1000))
    }

    @Test
    fun `只看作者 单页 HTML 降级 个人版面声望取字符串值兜底表`() {
        val html = resource("read-47523310-author-39841854-p1.html")
        val page = TopicHtmlParser.parse(html, tid = 47523310L, pageHint = "1", filterAuthorId = 39841854L)
        assertEquals("JSON __ROWS=12（lou 0,1,2,4..11）", 12, page.totalRows)
        val meta = page.userMeta
        assertEquals(-993945, meta.reputationKind)
        assertEquals(1749, meta.reputationValues[39841854L])
        val author = page.users[39841854L]
        assertNotNull("样本应带作者用户对象", author)
        // 作者自己的 reputation 串（"61_284,102_240,191_45"）不含个人版面种类 -993945 → 走兜底表
        assertEquals(1749, meta.reputationOf(author))
        assertEquals(emptyMap<Int, String>(), meta.reputationNames)
    }
}
