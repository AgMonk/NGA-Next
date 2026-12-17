package com.nga.webapi.api

import com.nga.webapi.core.FakeNgaServer
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.core.NgaCharset
import com.nga.webapi.core.NgaClient
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * `read.php` 截断容错（`00-conventions.md` §9.5）：JSON 概率性截断 → 重试 → HTML 降级。
 *
 * 样本：`nga/read-48101003-p1.html`，2026-12-14 游客身份抓的**无 `__output`** 原始页
 * （GBK，62 KB），同一主题的 JSON 形态实测反复截断，正好用来验降级通道。
 */
class TopicReadTruncationTest {

    private lateinit var server: FakeNgaServer
    private lateinit var api: TopicReadApi

    @Before
    fun setUp() {
        server = FakeNgaServer().start()
        api = TopicReadApi(NgaClient(NgaClient.defaultClient(), server.baseUrl.toHttpUrl()))
    }

    @After
    fun tearDown() = server.stop()

    private fun sampleHtml(): String =
        checkNotNull(javaClass.getResourceAsStream("/nga/read-48101003-p1.html")) {
            "缺少测试样本 read-48101003-p1.html"
        }.use { it.readBytes().toString(Charsets.UTF_8) }

    @Test
    fun `HTML 形态 解出主题头 分页与楼层`() {
        val page = TopicHtmlParser.parse(sampleHtml(), tid = 48101003, pageHint = "1")

        assertNotNull(page.header)
        assertEquals(48101003L, page.header!!.tid)
        assertTrue("标题要取 currentTopicName", page.header!!.subject.contains("凡人修仙传204集"))
        assertEquals("影音讨论区", page.forumName)
        assertEquals(1, page.page)
        assertEquals(20, page.rowsPage)
        assertEquals(20, page.posts.size)
        assertEquals((0..19).toList(), page.posts.map { it.lou })
        assertEquals("__ROWS 缺席时按 setDefault[11]+1 还原全帖楼层数", 53, page.totalRows)
    }

    @Test
    fun `HTML 形态 正文是 BBCode 源码且换行已还原`() {
        val page = TopicHtmlParser.parse(sampleHtml(), tid = 48101003, pageHint = "1")
        val main = page.posts.first { it.lou == 0 }

        assertTrue("主楼正文要有内容", main.content.length > 100)
        assertFalse("`<br/>` 必须还原成换行，不能漏标签", main.content.contains("<br"))
        assertTrue("正文换行按 \\n 落地", main.content.contains("\n"))
        assertTrue("内嵌图片保留 BBCode", main.content.contains("[img]"))
        assertTrue("表情保留原样", page.posts.first { it.lou == 5 }.content.contains("[s:ac:偷笑]"))
        assertTrue("楼层作者作者 id 来自 proc 实参", main.authorid > 0)
    }

    @Test
    fun `HTML 形态 用户表与组名徽章声望可用`() {
        val page = TopicHtmlParser.parse(sampleHtml(), tid = 48101003, pageHint = "1")

        val author = page.users[67072949]
        assertNotNull("setAll 里的作者表要解出来", author)
        assertEquals("UID:67072949", author!!.username)
        assertEquals("学徒", page.userMeta.groups[39])
        assertEquals("龙年大吉", page.userMeta.medals[454]?.name)
        assertEquals("首键即本版声望种类", 75, page.userMeta.reputationKind)
        assertNotNull(page.userMeta.reputationName)
    }

    @Test
    fun `JSON 截断时 重试后能拿到完整包`() = runBlocking {
        val broken = """{"error":0,"data":{"__T":{"tid":48101003,"subj"""
        var calls = 0
        server.respondBytesOnceThenOk(
            broken = broken,
            full = JSON_OK,
            times = 1,
        )
        val page = api.readTopic(tid = 48101003, page = "1")
        calls = server.requests
        assertEquals("首试失败 + 重试成功 = 2 次请求", 2, calls)
        assertEquals("用的是第 2 次（完整）响应的 __PAGE", 2, page.page)
        assertEquals(2, page.posts.size)
    }

    @Test
    fun `贴条 JSON 占位正文为空时 回落无输出 HTML 取回正文`() = runBlocking {
        val html = sampleHtml()
        val target = TopicHtmlParser.parse(html, tid = 48101003, pageHint = "1").posts.first()
        val pid = target.pid
        val placeholder = """{"error":0,"data":{"__T":{"tid":48101003,"fid":-576177,"subject":"凡人修仙传204集"},"__ROWS":1,"__R__ROWS_PAGE":20,"__PAGE":1,"__R":{"0":{"pid":$pid,"lou":0,"authorid":0,"subject":"对主题发表了一条评论","content":""}},"__U":{}}}"""
        server.respondBytesFn { exchange ->
            val q = exchange.requestURI.rawQuery.orEmpty()
            if (q.contains("__output=8")) {
                placeholder.toByteArray(Charsets.UTF_8) to "text/javascript; charset=UTF-8"
            } else {
                html.toByteArray(NgaCharset.GB18030) to "text/html; charset=GBK"
            }
        }
        val page = api.readReplyByPid(pid)

        assertEquals(1, page.posts.size)
        assertEquals(pid, page.posts.single().pid)
        assertTrue("贴条正文要从 HTML 页补回", page.posts.single().content.isNotBlank())
        assertEquals(target.content, page.posts.single().content)
    }

    @Test
    fun `JSON 一直截断时 降级成 HTML 页`() = runBlocking {
        val broken = """{"error":0,"data":{"__T":{"tid":48101003,"subj"""
        var jsonCalls = 0
        server.respondBytesFn { exchange ->
            val q = exchange.requestURI.rawQuery.orEmpty()
            if (q.contains("__output=8")) {
                jsonCalls++
                broken.toByteArray(Charsets.UTF_8) to "text/javascript; charset=UTF-8"
            } else {
                sampleHtml().toByteArray(NgaCharset.GB18030) to "text/html; charset=GBK"
            }
        }
        val page = api.readTopic(tid = 48101003, page = "1")

        assertEquals("JSON 首试 + 2 次重试", 3, jsonCalls)
        assertEquals(20, page.posts.size)
        assertEquals(53, page.totalRows)
        assertTrue(page.header!!.subject.contains("凡人修仙传204集"))
        assertTrue("降级后作者表也要有", page.users.isNotEmpty())
    }

    @Test
    fun `JSON 与 HTML 都残缺时 抛带两侧原因的 ParseError`() = runBlocking {
        var jsonCalls = 0
        server.respondBytesFn { exchange ->
            val q = exchange.requestURI.rawQuery.orEmpty()
            if (q.contains("__output=8")) jsonCalls++
            "<html><body>502 Bad Gateway</body></html>".toByteArray(Charsets.UTF_8) to "text/html; charset=UTF-8"
        }
        val e = runCatching { api.readTopic(tid = 48101003, page = "1") }.exceptionOrNull()
        assertTrue("要抛 ParseError，实际 $e", e is NgaApiException.ParseError)
        assertTrue("文案要带 JSON 与 HTML 两侧原因", e!!.message!!.contains("HTML 降级"))
        assertEquals(3, jsonCalls)
    }

    private companion object {
        /** 最小可用 JSON 形态：2 层楼、3 页、第 2 页命中（用来检查「用的是哪次响应」）。 */
        const val JSON_OK = """{"error":0,"data":{"__T":{"tid":48101003,"fid":-576177,"subject":"凡人修仙传204集","replies":52},"__ROWS":53,"__R__ROWS_PAGE":20,"__PAGE":2,"__R":{"0":{"pid":1,"lou":20,"authorid":67072949,"content":"a"},"1":{"pid":2,"lou":21,"authorid":67072949,"content":"b"}},"__U":{"67072949":{"uid":67072949,"username":"UID:67072949"}},"__F":{"name":"影音讨论区"}}}"""
    }
}

/** 前 [times] 次返回 [broken]，之后返回 [full]（模拟概率性截断）。 */
private fun FakeNgaServer.respondBytesOnceThenOk(broken: String, full: String, times: Int) {
    var left = times
    respondBytesFn {
        val body = if (left > 0) {
            left--
            broken
        } else {
            full
        }
        body.toByteArray(Charsets.UTF_8) to "text/javascript; charset=UTF-8"
    }
}