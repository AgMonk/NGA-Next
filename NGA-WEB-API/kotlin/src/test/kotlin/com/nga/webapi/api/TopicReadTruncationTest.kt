package com.nga.webapi.api

import com.nga.webapi.core.FakeNgaServer
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.core.NgaClient
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * `read.php` 截断容错（`00-conventions.md` §9.5）：JSON 概率性截断 → 重试 → HTML 降级。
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