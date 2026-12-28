package com.nga.webapi.api

import com.nga.webapi.core.DecodeMode
import com.nga.webapi.core.FakeNgaServer
import com.nga.webapi.core.NgaClient
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 图床绝对 URL 请求（`getUrlRaw` / `postUrlFormRaw`）：查询串与表单体不丢、Cookie 不串。 */
class NgaClientUrlTest {

    private lateinit var server: FakeNgaServer
    private lateinit var client: NgaClient

    @Before
    fun setUp() {
        server = FakeNgaServer().start()
        client = NgaClient(
            baseUrl = "https://bbs.nga.cn".toHttpUrl(),
            cookies = { "ngaPassportUid=1; ngaPassportCid=cid" },
        )
    }

    @After
    fun tearDown() = server.stop()

    @Test
    fun `getUrlRaw 请求绝对地址并保留已有查询串`() = runBlocking {
        server.respondJson("""{"data":{"base":"x","thumbs":""}}""")
        val url = "${server.baseUrl}/attach.php?checksum=abc&opt=&func=uget&uid=7&__output=1"
        val raw = client.getUrlRaw(url, DecodeMode.UTF8)
        val req = server.last!!
        assertEquals("GET", req.method)
        assertEquals("/attach.php", req.path)
        assertTrue(req.query, req.query.contains("func=uget"))
        assertTrue(req.query, req.query.contains("checksum=abc"))
        assertTrue(raw.contains("thumbs"))
    }

    @Test
    fun `postUrlFormRaw 表单走 urlencoded 且不丢 URL 查询串`() = runBlocking {
        server.respondJson("""{"data":{"url":"|.a/1_0.jpg?n"}}""")
        val url = "${server.baseUrl}/attach.php?opt=&func=upload&uid=7"
        client.postUrlFormRaw(
            url = url,
            form = mapOf("func" to "upload", "checksum" to "abc", "n7_0" to "data:image/png;base64,AAA"),
            decode = DecodeMode.UTF8,
        )
        val req = server.last!!
        assertEquals("POST", req.method)
        assertTrue(req.query, req.query.contains("func=upload"))
        assertTrue(req.contentType.orEmpty().startsWith("application/x-www-form-urlencoded"))
        assertEquals("upload", req.form["func"])
        assertEquals("abc", req.form["checksum"])
        assertEquals("data:image/png;base64,AAA", req.form["n7_0"])
    }

    @Test
    fun `非 php 路径不带 Cookie`() = runBlocking {
        server.respondJson("ok")
        var seenCookie: String? = "unset"
        server.respondBytesFn { ex ->
            seenCookie = ex.requestHeaders.getFirst("Cookie")
            "ok".toByteArray() to "text/plain"
        }
        client.getUrlRaw("${server.baseUrl}/static/a.png", DecodeMode.UTF8)
        assertNull(seenCookie)
    }
}