package com.nga.webapi.api

import com.nga.webapi.core.FakeNgaServer
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.core.NgaClient
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.Assert.assertThrows

/**
 * 签名图片接口（2.11）契约测试：钉住「query 位置 + 表单体 + 编码形态 + 删除短名格式」。
 * 事实源：`ResourceApi.md` §11/§12、`AccountApi.md` 末尾「签名图片」。
 */
class SignImageApiTest {

    private lateinit var server: FakeNgaServer
    private lateinit var api: SignImageApi

    @Before
    fun setUp() {
        server = FakeNgaServer().start()
        val client = NgaClient(
            client = NgaClient.defaultClient(),
            baseUrl = server.baseUrl.toHttpUrl(),
        )
        api = SignImageApi(client)
    }

    @After
    fun tearDown() = server.stop()

    // ------------------------------------------------------------ 上下文

    @Test
    fun `editContext 解析 checksum 与 uploadBase 并带上 GET query`() = runBlocking {
        server.respondJson(
            """{"data":{"0":"","1":"cs123","2":"${server.baseUrl}/attach.php?checksum=cs123&opt="},"time":1}""",
        )

        val ctx = api.editContext(uid = 39841854)

        val req = server.last!!
        assertEquals("GET", req.method)
        assertEquals("/nuke.php", req.path)
        assertTrue(req.query, req.query.contains("__lib=set_sign"))
        assertTrue(req.query, req.query.contains("__act=get_edit"))
        assertTrue(req.query, req.query.contains("uid=39841854"))
        assertTrue(req.query, req.query.contains("opt=1"))
        assertTrue(req.query, req.query.contains("__output=3"))
        assertTrue(req.query, req.query.contains("__inchst=UTF8"))
        assertEquals("cs123", ctx.checksum)
        assertEquals("${server.baseUrl}/attach.php?checksum=cs123&opt=", ctx.uploadBase)
    }

    @Test
    fun `editContext 缺字段 抛 ParseError 可读文案`() = runBlocking {
        server.respondJson("""{"data":{"0":"","1":"","2":""},"time":1}""")

        val e = assertThrows(NgaApiException.ParseError::class.java) {
            runBlocking { api.editContext(uid = 39841854) }
        }
        assertTrue(e.message.orEmpty(), e.message.orEmpty().contains("无法获取签名图片上传参数"))
    }

    @Test
    fun `editContext 权限不够 抛 ApiError 透传文案`() = runBlocking {
        server.respondJson("""{"error":{"0":"权限不够"}}""")

        val e = assertThrows(NgaApiException.ApiError::class.java) {
            runBlocking { api.editContext(uid = 63137267) }
        }
        assertEquals("权限不够", e.detail)
    }

    // ------------------------------------------------------------ 列表项映射

    @Test
    fun `signImageOf 去 t jpg 后缀并拼接 base 与短名`() {
        val img = api.signImageOf("1z/10/l9/abc.png.t.jpg", "https://user-file.nga.cn")
        assertEquals("https://user-file.nga.cn1z/10/l9/abc.png.t.jpg", img.url)
        assertEquals("abc.png", img.name)
        assertEquals(".u/abc.png", img.short)

        val plain = api.signImageOf("xyz.webp", "https://user-file.nga.cn/")
        assertEquals("xyz.webp", plain.name)
        assertEquals(".u/xyz.webp", plain.short)
    }

    @Test
    fun `list 制表符分割并按 base 拼接`() = runBlocking {
        server.respondJson(
            "window.script_muti_get_var_store={data:{base:'https://user-file.nga.cn'," +
                "thumbs:'1z/10/l9/a.png.t.jpg\\t1z/10/l9/b.webp',nouse:''}}",
        )

        val images = api.list(uid = 39841854, ctx = context())

        val req = server.last!!
        assertTrue(req.query, req.query.contains("func=uget"))
        assertTrue(req.query, req.query.contains("uid=39841854"))
        assertTrue(req.query, req.query.contains("__output=1"))
        assertFalse(req.query, req.query.contains("opt=1"))
        assertTrue(req.query, req.query.contains("opt="))
        assertEquals(2, images.size)
        assertEquals("https://user-file.nga.cn1z/10/l9/a.png.t.jpg", images[0].url)
        assertEquals(".u/a.png", images[0].short)
        assertEquals("b.webp", images[1].name)
        assertEquals(".u/b.webp", images[1].short)
    }

    @Test
    fun `list 空 thumbs 返回空列表`() = runBlocking {
        server.respondJson("""{"data":{"base":"https://user-file.nga.cn","thumbs":""}}""")

        val images = api.list(uid = 39841854, ctx = context())

        assertTrue(images.isEmpty())
    }

    @Test
    fun `list 响应 error 抛 ApiError`() = runBlocking {
        server.respondJson("""{"error":{"0":"列表失败"}}""")

        val e = assertThrows(NgaApiException.ApiError::class.java) {
            runBlocking { api.list(uid = 39841854, ctx = context()) }
        }
        assertEquals("列表失败", e.detail)
    }

    // ------------------------------------------------------------ 上传

    @Test
    fun `upload URL 带 func uid opt=1 且表单 urlencoded 字段齐全`() = runBlocking {
        server.respondBytesFn { ex ->
            if (ex.requestURI.path == "/nuke.php") {
                """{"data":{"0":"","1":"cs123","2":"${server.baseUrl}/attach.php?checksum=cs123&opt="},"time":1}"""
                    .toByteArray(Charsets.UTF_8) to "text/json; charset=UTF-8"
            } else {
                """{"data":{"0":{"url":"|.u/39841854_0.png?n"}}}""".toByteArray(Charsets.UTF_8) to
                    "text/json; charset=UTF-8"
            }
        }
        val ctx = api.editContext(uid = 39841854)

        val dataUrl = "data:image/png;base64,AAA"
        val message = api.upload(uid = 39841854, ctx = ctx, dataUrl = dataUrl)

        val req = server.last!!
        assertEquals("POST", req.method)
        assertEquals("/attach.php", req.path)
        assertTrue(req.query, req.query.contains("func=uupload"))
        assertTrue(req.query, req.query.contains("uid=39841854"))
        assertTrue(req.query, req.query.contains("opt=1"))
        assertTrue(req.query, req.query.contains("__output=1"))
        assertTrue(req.contentType.orEmpty().startsWith("application/x-www-form-urlencoded"))
        assertEquals(dataUrl, req.form["upload_file_base64_1"])
        assertEquals("1", req.form["opt"])
        assertEquals("cs123", req.form["checksum"])
        assertEquals("39841854", req.form["uid"])
        assertEquals("1", req.form["__output"])
        assertEquals("", message)
    }

    @Test
    fun `upload error_code=6 抛可读错误`() = runBlocking {
        server.respondBytesFn { ex ->
            if (ex.requestURI.path == "/nuke.php") {
                """{"data":{"0":"","1":"cs123","2":"${server.baseUrl}/attach.php?checksum=cs123&opt="},"time":1}"""
                    .toByteArray(Charsets.UTF_8) to "text/json; charset=UTF-8"
            } else {
                """{"error_code":6,"error":"文件类型错误"}""".toByteArray(Charsets.UTF_8) to
                    "text/json; charset=UTF-8"
            }
        }
        val ctx = api.editContext(uid = 39841854)

        val e = assertThrows(NgaApiException.ApiError::class.java) {
            runBlocking { api.upload(uid = 39841854, ctx = ctx, dataUrl = "data:image/png;base64,AAA") }
        }
        assertEquals(6, e.code)
        assertEquals("文件类型错误", e.detail)
    }

    @Test
    fun `upload data 0 msg 作为错误文案抛出`() = runBlocking {
        server.respondBytesFn { ex ->
            if (ex.requestURI.path == "/nuke.php") {
                """{"data":{"0":"","1":"cs123","2":"${server.baseUrl}/attach.php?checksum=cs123&opt="},"time":1}"""
                    .toByteArray(Charsets.UTF_8) to "text/json; charset=UTF-8"
            } else {
                """{"data":{"0":{"msg":"用户文件过多"}}}""".toByteArray(Charsets.UTF_8) to
                    "text/json; charset=UTF-8"
            }
        }
        val ctx = api.editContext(uid = 39841854)

        val e = assertThrows(NgaApiException.ApiError::class.java) {
            runBlocking { api.upload(uid = 39841854, ctx = ctx, dataUrl = "data:image/png;base64,AAA") }
        }
        assertEquals("用户文件过多", e.detail)
    }

    @Test
    fun `delete error_code=100 且 msg 操作成功 视为成功`() = runBlocking {
        server.respondBytesFn { ex ->
            if (ex.requestURI.path == "/nuke.php") {
                """{"data":{"0":"","1":"cs16","2":"${server.baseUrl}/attach.php?checksum=cs16&opt=16"},"time":1}"""
                    .toByteArray(Charsets.UTF_8) to "text/json; charset=UTF-8"
            } else {
                """{"error_code":100,"msg":"操作成功"}""".toByteArray(Charsets.UTF_8) to
                    "text/json; charset=UTF-8"
            }
        }

        // ec=100 是成功码（契约 §12），不得抛错
        api.delete(uid = 63137267, name = "abc.png")
    }

    @Test
    fun `delete 顶层 msg 作为错误文案抛出`() = runBlocking {
        server.respondBytesFn { ex ->
            if (ex.requestURI.path == "/nuke.php") {
                """{"data":{"0":"","1":"cs16","2":"${server.baseUrl}/attach.php?checksum=cs16&opt=16"},"time":1}"""
                    .toByteArray(Charsets.UTF_8) to "text/json; charset=UTF-8"
            } else {
                """{"msg":"用户文件不存在"}""".toByteArray(Charsets.UTF_8) to "text/json; charset=UTF-8"
            }
        }

        val e = assertThrows(NgaApiException.ApiError::class.java) {
            runBlocking { api.delete(uid = 63137267, name = "abc.png") }
        }
        assertEquals("用户文件不存在", e.detail)
    }

    @Test
    fun `upload error_code=100 视为成功`() = runBlocking {
        server.respondBytesFn { ex ->
            if (ex.requestURI.path == "/nuke.php") {
                """{"data":{"0":"","1":"cs123","2":"${server.baseUrl}/attach.php?checksum=cs123&opt="},"time":1}"""
                    .toByteArray(Charsets.UTF_8) to "text/json; charset=UTF-8"
            } else {
                """{"error_code":100,"msg":"操作成功"}""".toByteArray(Charsets.UTF_8) to
                    "text/json; charset=UTF-8"
            }
        }
        val ctx = api.editContext(uid = 39841854)

        val message = api.upload(uid = 39841854, ctx = ctx, dataUrl = "data:image/png;base64,AAA")

        assertEquals("", message)
    }

    // ------------------------------------------------------------ 删除

    @Test
    fun `delete 先 GET opt16 再 POST multipart 带 del 短名与 checksum`() = runBlocking {
        var getQuery: String? = null
        server.respondBytesFn { ex ->
            if (ex.requestURI.path == "/nuke.php") {
                getQuery = ex.requestURI.rawQuery.orEmpty()
                """{"data":{"0":"","1":"cs16","2":"${server.baseUrl}/attach.php?checksum=cs16&opt=16"},"time":1}"""
                    .toByteArray(Charsets.UTF_8) to "text/json; charset=UTF-8"
            } else {
                ByteArray(0) to "text/plain"
            }
        }

        api.delete(uid = 63137267, name = "63137267Q16p83712fsK0S1-1.png")

        // 第一次：GET opt=16 取 fresh checksum
        assertTrue(getQuery.orEmpty(), getQuery.orEmpty().contains("opt=16"))
        assertTrue(getQuery.orEmpty(), getQuery.orEmpty().contains("__act=get_edit"))
        assertEquals(2, server.requests)

        val postReq = server.last!!
        assertEquals("POST", postReq.method)
        assertEquals("/attach.php", postReq.path)
        assertTrue(postReq.query, postReq.query.contains("func=uupload"))
        assertTrue(postReq.query, postReq.query.contains("opt=16"))
        assertTrue(postReq.query, postReq.query.contains("uid=63137267"))
        assertTrue(postReq.query, postReq.query.contains("__output=1"))
        assertTrue(postReq.contentType.orEmpty().startsWith("multipart/form-data"))
        assertTrue(postReq.body, postReq.body.contains("name=\"del\""))
        assertTrue(postReq.body, postReq.body.contains(".u/63137267Q16p83712fsK0S1-1.png"))
        assertTrue(postReq.body, postReq.body.contains("checksum"))
        assertTrue(postReq.body, postReq.body.contains("cs16"))
    }

    @Test
    fun `delete 剥掉 img 包裹与 t jpg 后缀`() = runBlocking {
        server.respondBytesFn { ex ->
            if (ex.requestURI.path == "/nuke.php") {
                """{"data":{"0":"","1":"cs16","2":"${server.baseUrl}/attach.php?checksum=cs16&opt=16"},"time":1}"""
                    .toByteArray(Charsets.UTF_8) to "text/json; charset=UTF-8"
            } else {
                ByteArray(0) to "text/plain"
            }
        }

        api.delete(uid = 63137267, name = "[img].u/abc.PNG.t.jpg[/img]")

        val postReq = server.last!!
        assertTrue(postReq.body, postReq.body.contains("name=\"del\""))
        assertTrue(postReq.body, postReq.body.contains(".u/abc.PNG"))
        assertFalse(postReq.body, postReq.body.contains(".t.jpg"))
    }

    @Test
    fun `delete 空响应视为成功`() = runBlocking {
        server.respondBytesFn { ex ->
            if (ex.requestURI.path == "/nuke.php") {
                """{"data":{"0":"","1":"cs16","2":"${server.baseUrl}/attach.php?checksum=cs16&opt=16"},"time":1}"""
                    .toByteArray(Charsets.UTF_8) to "text/json; charset=UTF-8"
            } else {
                ByteArray(0) to "text/plain"
            }
        }

        // 不抛异常即通过
        api.delete(uid = 63137267, name = "abc.png")
    }

    @Test
    fun `delete 响应 error 抛 ApiError`() = runBlocking {
        server.respondBytesFn { ex ->
            if (ex.requestURI.path == "/nuke.php") {
                """{"data":{"0":"","1":"cs16","2":"${server.baseUrl}/attach.php?checksum=cs16&opt=16"},"time":1}"""
                    .toByteArray(Charsets.UTF_8) to "text/json; charset=UTF-8"
            } else {
                """{"error":{"0":"删除失败"}}""".toByteArray(Charsets.UTF_8) to "text/json; charset=UTF-8"
            }
        }

        val e = assertThrows(NgaApiException.ApiError::class.java) {
            runBlocking { api.delete(uid = 63137267, name = "abc.png") }
        }
        assertEquals("删除失败", e.detail)
    }

    // ------------------------------------------------------------ 辅助

    private fun context(): SignImageContext = SignImageContext(
        checksum = "cs123",
        uploadBase = "${server.baseUrl}/attach.php?checksum=cs123&opt=",
    )
}
