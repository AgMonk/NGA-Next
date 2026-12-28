package com.nga.webapi.api

import com.nga.webapi.core.FakeNgaServer
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.core.NgaClient
import com.nga.webapi.model.BlockConfig
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 走真 HTTP 的契约测试：断言「路径 + 查询串 + 表单体」的**确切形态**。
 * 这一层守的是 `AccountApi.md` §5/§6/§7 与 `00-conventions.md` §9.50 的硬约束
 * （参数位置、`__inchst=UTF8`、三行 payload、双解码），改动接口时先看这里红不红。
 */
class AccountApiTest {

    private lateinit var server: FakeNgaServer
    private lateinit var api: AccountApi

    @Before
    fun setUp() {
        server = FakeNgaServer().start()
        val client = NgaClient(
            client = NgaClient.defaultClient(),
            baseUrl = server.baseUrl.toHttpUrl(),
        )
        api = AccountApi(client)
    }

    @After
    fun tearDown() = server.stop()

    // ------------------------------------------------------------ 屏蔽配置

    @Test
    fun `读屏蔽配置 走 POST 表单 uid 并同时兼容 GBK 与制表符`() = runBlocking {
        // 真实制表符在严格 JSON 中非法，且整包 GBK —— 两条坑一起踩
        server.respond("""{"data":{"0":"1\n关键词A\t关键词B\n12345/某用户 67890","1":7,"2":0},"time":1}""")

        val cfg = api.getBlockConfig(uid = 10000001)

        val req = server.last!!
        assertEquals("POST", req.method)
        assertEquals("/nuke.php", req.path)
        assertTrue(req.query, req.query.contains("__lib=ucp"))
        assertTrue(req.query, req.query.contains("__act=get_block_word"))
        assertTrue(req.query, req.query.contains("__output=8"))
        assertEquals("uid=10000001", req.body)
        assertEquals("关键词A\t关键词B", cfg.keywords)
        assertEquals("12345/某用户 67890", cfg.users)
    }

    @Test
    fun `读屏蔽配置 能读 UTF-8 落盘的历史数据`() = runBlocking {
        server.respond(
            """{"data":{"0":"1\n关键词\n12345/测试用户乙"},"time":1}""",
            charset = Charsets.UTF_8,
        )
        val cfg = api.getBlockConfig()
        assertEquals("12345/测试用户乙", cfg.users)
    }

    @Test
    fun `写屏蔽配置 必带 __inchst=UTF8 且 payload 为三行`() = runBlocking {
        server.respond("""{"data":{"0":"操作成功","1":8},"time":1}""")

        val version = api.setBlockConfig(BlockConfig(keywords = "关键词A", users = "12345/某用户"))

        val req = server.last!!
        assertTrue(req.query, req.query.contains("__inchst=UTF8"))
        assertTrue(req.query, req.query.contains("__act=set_block_word"))
        // 表单体按 UTF-8 百分号编码：关键词中文不能是 GBK 字节
        assertTrue(req.body, req.body.contains("data=1%0A"))
        assertTrue(req.body, req.body.contains("12345"))
        assertEquals(8L, version)
    }

    @Test
    fun `拉黑 先整份重读再写回，关键词不丢`() = runBlocking {
        server.respond("""{"data":{"0":"1\n关键词A\n12345"},"time":1}""")

        val result = api.toggleBlockUser(uid = 1, targetUid = 67890, block = true)

        // 读到的关键词原样保留，新 UID 追加到名单
        assertEquals("关键词A", result.keywords)
        assertEquals("12345 67890", result.users)
        // 一定有两次请求：先 get 再 set
        assertEquals(2, server.requests)
    }

    @Test
    fun `取消拉黑 命中 uid 前缀形态`() = runBlocking {
        server.respond("""{"data":{"0":"1\n关键词A\n12345/某用户 67890"},"time":1}""")
        val result = api.toggleBlockUser(uid = 1, targetUid = 12345, block = false)
        assertEquals("67890", result.users)
        assertEquals("关键词A", result.keywords)
    }

    @Test
    fun `写屏蔽配置 空配置被服务端接受但客户端要拿到版本号`() = runBlocking {
        server.respond("""{"data":{"0":"","1":0},"time":1}""")
        var thrown: Throwable? = null
        try {
            api.setBlockConfig(BlockConfig())
        } catch (e: NgaApiException) {
            thrown = e
        }
        assertTrue("空回执应被判为解析失败", thrown is NgaApiException.ParseError)
    }

    // ------------------------------------------------------------ 签到

    @Test
    fun `签到状态 解析 data 数组的 状态 钱包 文案`() = runBlocking {
        server.respond(
            """{"data":[
                {"uid":10000004,"continued":0,"sum":146,"last_continued":1,"last_continued_day":19932,
                 "last_time":1722103006,"week":64,"bak_continued":null,"last_day":19932,"now_day":20797},
                {"uid":10000004,"money":459121,"money_n":0,"have_common_exam":0},
                ["我们做朋友好吗?"]],"time":1796882771}""",
        )
        val overview = api.checkInStatus()
        val req = server.last!!
        assertEquals("GET", req.method)
        assertTrue(req.query, req.query.contains("__lib=check_in"))
        assertTrue(req.query, req.query.contains("__output=11"))
        assertEquals(false, overview.status.signedToday)
        assertEquals(146, overview.status.sum)
        assertEquals(459121L, overview.wallet!!.money)
        assertEquals(listOf("我们做朋友好吗?"), overview.messages)
    }

    @Test
    fun `签到状态 已签判定用 now_day 与 last_day`() = runBlocking {
        server.respond(
            """{"data":[{"uid":1,"now_day":20797,"last_day":20797}],"time":1}""",
        )
        assertTrue(api.checkInStatus().status.signedToday)
    }

    @Test
    fun `重复签到 抛 ApiError 且带上错误文案`() = runBlocking {
        server.respond("""{"error":{"0":"你今天已经签到了(以当前服务器时间 2026-12-07 16:29:21 计算)"},"time":1}""")
        var thrown: NgaApiException.ApiError? = null
        try {
            api.checkIn()
        } catch (e: NgaApiException.ApiError) {
            thrown = e
        }
        assertTrue("应抛 ApiError", thrown != null)
        assertTrue(thrown!!.detail!!.contains("已经签到"))
        // 空表单也必须带 Content-Length，否则 nginx 411
        assertEquals(0, server.last!!.body.length)
        assertEquals("POST", server.last!!.method)
    }

    // ------------------------------------------------------------ 签名

    @Test
    fun `写签名 参数分布在 query 与 body 两处`() = runBlocking {
        server.respond("""{"data":{"0":"操作成功 需等待缓存更新"},"time":1}""")
        val msg = api.setSignature(uid = 10000001, signature = "[b]hi[/b]")
        val req = server.last!!
        assertTrue(req.query, req.query.contains("__act=set"))
        assertTrue(req.query, req.query.contains("__output=3"))
        assertTrue(req.query, req.query.contains("__inchst=UTF8"))
        assertTrue(req.body, req.body.contains("__lib=set_sign"))
        assertTrue(req.body, req.body.contains("uid=10000001"))
        assertTrue(req.body, req.body.contains("raw=3"))
        assertTrue(req.body, req.body.contains("sign=%5Bb%5Dhi%5B%2Fb%5D"))
        assertEquals("操作成功 需等待缓存更新", msg)
    }

    @Test
    fun `读签名 走 GET 且带 opt 与 inchst`() = runBlocking {
        server.respond("""{"data":{"0":"[b]签名[/b]"},"time":1}""")
        val sign = api.getSignature(uid = 10000001)
        val req = server.last!!
        assertEquals("GET", req.method)
        assertTrue(req.query, req.query.contains("__act=get"))
        assertTrue(req.query, req.query.contains("opt=1"))
        assertTrue(req.query, req.query.contains("__inchst=UTF8"))
        assertEquals("[b]签名[/b]", sign)
    }
}
