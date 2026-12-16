/*
 * AvatarApi 单测（ResourceApi.md §10 / §12、UserApi.md §7 / §8）：
 * editInfo 请求参数与解析、缺 checksum 抛错、uploadBase 清洗；avatarSlotOf 多形态；
 * uploadAvatar 表单字段（func/avatar/uid/lite/checksum、keep 小写、新图避开已占位槽位、字段名 n<uid>_<slot>）；
 * 图床单引号响应解析；error_code=6 与 error 对象映射；setAvatar 表单与空串清空、data[0] 文案。
 */

package com.nga.webapi.api

import com.nga.webapi.core.FakeNgaServer
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.core.NgaClient
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AvatarApiTest {

    private lateinit var server: FakeNgaServer
    private lateinit var api: AvatarApi

    private val uid = 63137267L

    @Before
    fun setUp() {
        server = FakeNgaServer().start()
        api = AvatarApi(NgaClient(NgaClient.defaultClient(), server.baseUrl.toHttpUrl()))
    }

    @After
    fun tearDown() = server.stop()

    /** §10 成功响应：data[0] 头像串、data[1] checksum、data[2] uploadBase。 */
    private fun editInfoFixture(
        avatars: String = "|https://img.nga.cn/avatars/ab/63137267_0.jpg?n|.a/63137267_1.jpg?n",
        checksum: String = "abc123checksum",
        uploadBase: String = "https://img8.nga.cn/attach.php?checksum=abc123checksum&opt=",
    ) = """{"data":{"0":"$avatars","1":"$checksum","2":"$uploadBase"},"time":1700000000}"""

    @Test
    fun `editInfo 解析头像列表 checksum 并清洗 uploadBase`() = runBlocking {
        server.respondJson(editInfoFixture())

        val info = api.editInfo(uid)

        val req = server.last!!
        assertEquals("GET", req.method)
        assertEquals("/nuke.php", req.path)
        assertTrue(req.query, req.query.contains("__lib=set_avatar"))
        assertTrue(req.query, req.query.contains("__act=get"))
        assertTrue(req.query, req.query.contains("uid=$uid"))
        assertTrue(req.query, req.query.contains("edit=1"))
        assertTrue(req.query, req.query.contains("raw=3"))
        assertTrue(req.query, req.query.contains("__output=3"))
        assertTrue(req.query, req.query.contains("__inchst=UTF8"))

        assertEquals(2, info.avatars.size)
        assertEquals("https://img.nga.cn/avatars/ab/63137267_0.jpg?n", info.avatars[0])
        // 变体 `.a/...` 补全为首项同目录的完整地址（对齐 web-vite avatarUrlsOf）
        assertEquals("https://img.nga.cn/avatars/ab/63137267_1.jpg?n", info.avatars[1])
        assertEquals("abc123checksum", info.checksum)
        // 官方 JS：去掉 checksum=xxx& 段，checksum 只放 body 里
        assertEquals("https://img8.nga.cn/attach.php?opt=", info.uploadBase)
    }

    @Test
    fun `editInfo 缺 checksum 或 uploadBase 抛 ParseError`() = runBlocking {
        server.respondJson(editInfoFixture(checksum = "", uploadBase = "https://img8.nga.cn/attach.php?opt="))
        val err1 = runCatching { api.editInfo(uid) }.exceptionOrNull()
        assertTrue(err1 is NgaApiException.ParseError)
        assertTrue(err1?.message.orEmpty().contains("无法获取头像上传参数"))

        server.respondJson(editInfoFixture(checksum = "cs", uploadBase = ""))
        val err2 = runCatching { api.editInfo(uid) }.exceptionOrNull()
        assertTrue(err2 is NgaApiException.ParseError)
    }

    @Test
    fun `avatarSlotOf 多形态匹配 大小写不敏感 无匹配返回 null`() {
        assertEquals("0", api.avatarSlotOf("|.a/63137267_0.jpg?n", uid))
        assertEquals("1", api.avatarSlotOf("https://img.nga.cn/avatars/ab/63137267_1.png", uid))
        assertEquals("12", api.avatarSlotOf("/avatars/x/63137267_12.gif", uid))
        // 大写扩展名 / 混合大小写
        assertEquals("3", api.avatarSlotOf(".a/63137267_3.JPG?n", uid))
        // 站外绝对地址、无槽位序号
        assertNull(api.avatarSlotOf("https://example.com/pic.jpg", uid))
        assertNull(api.avatarSlotOf("https://img.nga.cn/avatars/ab/other_9.jpg", 12345L))
    }

    @Test
    fun `uploadAvatar 表单字段齐全 保留项小写 keep 新图避开已占位槽位`() = runBlocking {
        val uploadBase = "${server.baseUrl}/attach.php?opt="
        server.respondJson("window.script_muti_get_var_store={data:{url:'|.a/63137267_0.jpg?n|.a/63137267_1.jpg?n',isImg:'jpg'}}")

        val url = api.uploadAvatar(
            uid = uid,
            checksum = "abc123checksum",
            uploadBase = uploadBase,
            keep = listOf(AvatarApi.AvatarKeep(slot = "0", value = "keep")),
            files = listOf("data:image/png;base64,NEWBASE64"),
        )

        val req = server.last!!
        assertEquals("POST", req.method)
        assertEquals("/attach.php", req.path)
        assertTrue(req.query, req.query.contains("func=upload"))
        assertTrue(req.query, req.query.contains("avatar=1"))
        assertTrue(req.query, req.query.contains("uid=$uid"))
        val form = req.form
        assertEquals("1", form["__output"])
        assertEquals("upload", form["func"])
        assertEquals("1", form["avatar"])
        assertEquals("$uid", form["uid"])
        assertEquals("js", form["lite"])
        assertEquals("abc123checksum", form["checksum"])
        // 保留项：字段名 n<uid>_<slot>，值必须小写 keep
        assertEquals("keep", form["n${uid}_0"])
        // 新图：槽位 0 已被占用，分配 1
        assertEquals("data:image/png;base64,NEWBASE64", form["n${uid}_1"])

        assertTrue(url, url.contains(".a/63137267_0.jpg?n"))
        assertTrue(url, url.contains(".a/63137267_1.jpg?n"))
    }

    @Test
    fun `uploadAvatar 绝对地址保留项 槽位为空 原样回传`() = runBlocking {
        val uploadBase = "${server.baseUrl}/attach.php?opt="
        server.respondJson("window.script_muti_get_var_store={data:{url:'|.a/63137267_0.jpg?n'}}")

        api.uploadAvatar(
            uid = uid,
            checksum = "cs",
            uploadBase = uploadBase,
            keep = listOf(AvatarApi.AvatarKeep(slot = "", value = "https://example.com/old.png")),
            files = emptyList(),
        )

        val form = server.last!!.form
        // 无槽位条目：字段名 n<uid>_，值为原绝对地址
        assertEquals("https://example.com/old.png", form["n${uid}_"])
        assertNull(form["n${uid}_keep"])
    }

    @Test
    fun `uploadAvatar 单引号图床响应解析成功 兼容 data 数组首项字符串`() = runBlocking {
        val uploadBase = "${server.baseUrl}/attach.php?opt="
        server.respondJson("window.script_muti_get_var_store={data:['|.a/63137267_2.jpg?n']}")

        val url = api.uploadAvatar(uid, "cs", uploadBase, keep = emptyList(), files = listOf("data:image/gif;base64,X"))
        assertEquals("|.a/63137267_2.jpg?n", url)
    }

    @Test
    fun `uploadAvatar error_code=6 映射可读错误`() = runBlocking {
        val uploadBase = "${server.baseUrl}/attach.php?opt="
        server.respondJson("window.script_muti_get_var_store={error_code:6,error:'文件类型错误'}")

        val err = runCatching {
            api.uploadAvatar(uid, "cs", uploadBase, keep = emptyList(), files = listOf("data:image/png;base64,X"))
        }.exceptionOrNull()

        assertTrue(err is NgaApiException.ApiError)
        val apiError = err as NgaApiException.ApiError
        assertEquals(6, apiError.code)
        assertTrue(apiError.detail.orEmpty().contains("文件类型错误"))
        assertTrue(apiError.detail.orEmpty().startsWith("6 "))
    }

    @Test
    fun `uploadAvatar error 对象 0 号文案抛 ApiError`() = runBlocking {
        val uploadBase = "${server.baseUrl}/attach.php?opt="
        server.respondJson("window.script_muti_get_var_store={error:{'0':'权限不够'}}")

        val err = runCatching {
            api.uploadAvatar(uid, "cs", uploadBase, keep = emptyList(), files = listOf("data:image/png;base64,X"))
        }.exceptionOrNull()

        assertTrue(err is NgaApiException.ApiError)
        assertEquals("权限不够", (err as NgaApiException.ApiError).detail)
    }

    @Test
    fun `uploadAvatar 未返回地址抛 ParseError`() = runBlocking {
        val uploadBase = "${server.baseUrl}/attach.php?opt="
        server.respondJson("window.script_muti_get_var_store={data:{}}")

        val err = runCatching {
            api.uploadAvatar(uid, "cs", uploadBase, keep = emptyList(), files = listOf("data:image/png;base64,X"))
        }.exceptionOrNull()
        assertTrue(err is NgaApiException.ParseError)
        assertTrue(err?.message.orEmpty().contains("未返回地址"))
    }

    @Test
    fun `uploadAvatar 响应不可解析抛 ParseError 带响应摘要`() = runBlocking {
        val uploadBase = "${server.baseUrl}/attach.php?opt="
        server.respond("<html>502 Bad Gateway</html>")

        val err = runCatching {
            api.uploadAvatar(uid, "cs", uploadBase, keep = emptyList(), files = listOf("data:image/png;base64,X"))
        }.exceptionOrNull()
        assertTrue(err is NgaApiException.ParseError)
    }

    @Test
    fun `setAvatar 表单字段齐全 返回 data0 文案`() = runBlocking {
        server.respondJson("""{"data":{"0":"操作成功 需等待缓存更新"},"time":1700000000}""")

        val msg = api.setAvatar(uid, "|.a/63137267_0.jpg?n")

        val req = server.last!!
        assertEquals("POST", req.method)
        assertEquals("/nuke.php", req.path)
        val form = req.form
        assertEquals("set_avatar", form["__lib"])
        assertEquals("set", form["__act"])
        assertEquals("$uid", form["uid"])
        assertEquals("|.a/63137267_0.jpg?n", form["avatar"])
        assertEquals("", form["disable"])
        assertEquals("3", form["raw"])
        assertEquals("操作成功 需等待缓存更新", msg)
    }

    @Test
    fun `setAvatar 空串即清空全部头像`() = runBlocking {
        server.respondJson("""{"data":{"0":"操作成功"},"time":1700000000}""")

        api.setAvatar(uid, "")

        val form = server.last!!.form
        assertEquals("", form["avatar"])
    }

    @Test
    fun `setAvatar 错误信封经 requireOk 抛 ApiError`() = runBlocking {
        server.respond("""{"error":{"0":"未登录"},"time":1}""")
        val err = runCatching { api.setAvatar(uid, "x") }.exceptionOrNull()
        assertTrue(err is NgaApiException.ApiError)
    }
}
