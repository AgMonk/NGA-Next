/*
 * SearchApi / TopicListApi.search 单测（TopicListApi.md §3/§3.1 实测形态）：
 * content 位、fid/stid 互斥、410=NoResult 带官方文案、__P 命中回复解析。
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

class SearchApiTest {

    private lateinit var server: FakeNgaServer
    private lateinit var topicApi: TopicListApi
    private lateinit var searchApi: SearchApi

    @Before
    fun setUp() {
        server = FakeNgaServer().start()
        topicApi = TopicListApi(NgaClient(NgaClient.defaultClient(), server.baseUrl.toHttpUrl()))
        searchApi = SearchApi(NgaClient(NgaClient.defaultClient(), server.baseUrl.toHttpUrl()))
    }

    @After
    fun tearDown() = server.stop()

    private fun hitFixture() = """
        {"data":{
          "__ROWS":931,
          "__T":[
            {"tid":48090001,"fid":7,"subject":"命中主题","author":"某人","authorid":111,"type":0,
             "replies":3,"postdate":1700000000,"lastpost":1700001000,"digest":0,
             "tpcurl":"","content":"正文命中摘要","content_length":120,
             "__P":{"tid":48090001,"pid":890696567,"authorid":111,"subject":"命中回复",
                    "content":"回复[quote]原文[/quote]正文","postdate":1700001000,"content_length":18}}
          ],
          "__T__ROWS":1,"__T__ROWS_PAGE":35,
          "__F":{"name":"测试版面"}
        },"time":1700002000}
    """.trimIndent()

    /** HTTP 410 实测形态（`__output=8` 的 error 对象 + data.__MESSAGE）。 */
    private fun noResultBody() = """
        {"error":{"0":"2048:没有符合条件的结果","1":"","2":""},
         "data":{"__MESSAGE":{"0":2048,"1":"没有符合条件的结果","2":"","3":410}},
         "time":1700002000}
    """.trimIndent()

    /**
     * 回归（2026-12-14 真实响应）：搜索结果的 `__F` 是空数组 `[]`，
     * 老代码 `data["__F"]?.jsonObject` 直接抛 `Element class JsonArray is not a JsonObject`，
     * 登录用户搜任何词都只会看到这一条乱码错误。
     */
    @Test
    fun `search tolerates empty forum array`() = runBlocking {
        server.respondJson(
            """
            {"data":{
              "__CU":{"uid":25020670,"group_bit":360672},
              "__ROWS":120,
              "__T":[{"tid":48090001,"fid":-7,"subject":"命中主题","author":"某人","authorid":111,
                      "type":0,"replies":3,"postdate":1700000000,"lastpost":1700001000,"digest":0}],
              "__T__ROWS_PAGE":35,"__F":[]
            },"time":1700002000}
            """.trimIndent()
        )

        val page = topicApi.search(key = "4090", content = 4)

        assertEquals(1, page.items.size)
        assertEquals(null, page.forumName)
        assertEquals(25020670L, page.currentUid)
    }
    @Test
    fun `search builds query with content and page`() = runBlocking {
        server.respondJson(hitFixture())

        val page = topicApi.search(key = "NGA", content = 8, fids = listOf(7L, 650L), page = 2)

        val req = server.last!!
        assertTrue(req.query, req.query.contains("key=NGA"))
        assertTrue(req.query, req.query.contains("content=8"))
        // OkHttp 会把逗号百分号编码（fid=7,650 → fid=7%2C650）
        assertTrue(req.query, req.query.contains("fid=7%2C650"))
        assertTrue(req.query, req.query.contains("page=2"))
        assertTrue(req.query, req.query.contains("__output=11"))
        assertEquals(931, page.totalRows)
    }

    @Test
    fun `digest mode sets recommend and bit32`() = runBlocking {
        server.respondJson(hitFixture())
        topicApi.search(key = "x", content = 4, onlyDigest = true)
        val q = server.last!!.query
        assertTrue(q, q.contains("recommend=1"))
        assertTrue(q, q.contains("content=36")) // 4 | 32
    }

    @Test
    fun `stid search is exclusive`() = runBlocking {
        server.respondJson(hitFixture())
        topicApi.search(key = "独立游", content = 5, stid = 35925536L)
        val q = server.last!!.query
        assertTrue(q, q.contains("stid=35925536"))
        assertTrue(q, !q.contains("fid="))
    }

    @Test
    fun `hit reply row exposes pid and content`() = runBlocking {
        server.respondJson(hitFixture())
        val page = topicApi.search(key = "NGA", content = 8)
        val row = page.items.single()
        assertEquals(890696567L, row.hitPid)
        assertEquals("回复[quote]原文[/quote]正文", row.hitContent)
    }

    @Test
    fun `410 maps to NoResult with official text`() = runBlocking {
        server.respondStatus(410, noResultBody())

        val err = runCatching { topicApi.search(key = "不存在词xx", content = 4) }
            .exceptionOrNull()

        assertTrue("应为 NoResult：$err", err is NgaApiException.NoResult)
        // errorOf 剥离错误码后的文案
        assertEquals("没有符合条件的结果", (err as NgaApiException.NoResult).detail)
    }

    @Test
    fun `searchApi delegates topics`() = runBlocking {
        server.respondJson(hitFixture())
        val page = searchApi.topics(key = "NGA", content = 4)
        assertEquals(1, page.items.size)
    }

    // ==================== R4：11.5 搜版面（forum.php?key=，ForumApi.md #1 实测形态） ====================

    /** 实测形态（2026-12-07）：`data` 是数组，行字段 fid/stid/name/index/relevance/descrip/url/parent。 */
    private fun forumsFixture() = """
        {"data":[
          {"fid":650,"stid":0,"name":"原神","index":"6c496d","relevance":2.5,"descrip":"米哈游","url":"","parent":null},
          {"fid":726,"stid":35925536,"name":"独立游戏合集","index":"6c49","relevance":1.2,"descrip":"","url":"","parent":null}
        ],"time":1700002000}
    """.trimIndent()

    @Test
    fun `forums parses array rows`() = runBlocking {
        server.respondJson(forumsFixture())

        val items = searchApi.forums(key = "魔兽", page = 1)

        val req = server.last!!
        assertEquals("/forum.php", req.path)
        assertTrue(req.query, req.query.contains("key="))
        assertTrue(req.query, req.query.contains("__output=11"))

        assertEquals(2, items.size)
        assertEquals("原神", items[0].name)
        assertEquals(650L, items[0].fid)
        assertEquals(2.5, items[0].relevance, 0.001)
        // 合集条目 stid != 0
        assertTrue(items[1].isCollection)
        assertEquals(35925536L, items[1].stid)
    }

    @Test
    fun `forums empty data array is legal empty`() = runBlocking {
        // §9.59：空数组是合法形态（0 项），不是失败
        server.respondJson("""{"data":[],"time":1}""")
        val items = searchApi.forums(key = "不存在的版面")
        assertTrue(items.isEmpty())
    }

    @Test
    fun `forums skips rows with missing fields`() = runBlocking {
        // 容错口径：字符串行丢弃；缺字段行按默认值解析（fid=0），UI 层按 fid/stid>0 过滤不可点行
        server.respondJson("""
            {"data":[
              {"fid":650,"stid":0,"name":"原神","relevance":1.0},
              {"name":"缺fid的行"},
              "bad-row",
              {}
            ],"time":1}
        """.trimIndent())
        val items = searchApi.forums(key = "任意")
        assertEquals(3, items.size)
        assertEquals("原神", items[0].name)
        // 缺字段行 fid=0：UI 可据此判定为不可点
        assertEquals(0L, items[1].fid)
    }

    @Test
    fun `forums 410 maps to NoResult`() = runBlocking {
        server.respondStatus(410, noResultBody())
        val err = runCatching { searchApi.forums(key = "不存在") }.exceptionOrNull()
        assertTrue("应为 NoResult：$err", err is NgaApiException.NoResult)
    }

    @Test
    fun `forums requires login error surfaces`() = runBlocking {
        // 实测（2026-12-14）：匿名请求返回 200 + 业务错误 `2048:必须登录才能使用此功能`
        server.respondJson(
            """{"error":["2048:必须登录才能使用此功能",null,null],
                "data":{"__MESSAGE":{"0":2048,"1":"必须登录才能使用此功能","3":200}},"time":1797249439}""",
        )
        val err = runCatching { searchApi.forums(key = "魔兽") }.exceptionOrNull()
        assertTrue("应为 ApiError：$err", err is NgaApiException.ApiError)
        assertTrue(err!!.message!!.contains("必须登录"))
    }

    // ==================== 11.4 用户名 → uid（ucp get&username=） ====================

    /**
     * 真机抓到的形态（2026-12-14，`username=Demonsist`）：`data` 是**数组**，
     * 老代码按 `data` 直接取 `uid` → 永远「解析失败（ucp get user）」。
     */
    @Test
    fun `resolve uid from array wrapped ucp get`() = runBlocking {
        server.respondJson(
            """{"data":[{"uid":42812857,"username":"Demonsist","gid":39,"group":"学徒"}],"time":1797253479}"""
        )

        val uid = searchApi.resolveUidByUsername("Demonsist")

        val req = server.last!!
        assertEquals("/nuke.php", req.path)
        assertTrue(req.query, req.query.contains("username=Demonsist"))
        assertTrue(req.query, req.query.contains("__act=get"))
        assertEquals(42812857L, uid)
    }

    @Test
    fun `resolve uid from bare object still works`() = runBlocking {
        server.respondJson("""{"data":{"uid":123,"username":"x"},"time":1}""")
        assertEquals(123L, searchApi.resolveUidByUsername("x"))
    }

    @Test
    fun `resolve uid without uid field is parse error`() = runBlocking {
        server.respondJson("""{"data":[{"username":"nobody"}],"time":1}""")
        val err = runCatching { searchApi.resolveUidByUsername("nobody") }.exceptionOrNull()
        assertTrue("应为 ParseError：$err", err is NgaApiException.ParseError)
    }

    // ==================== 正文 `[@xxx]` 提及解析（2026-12-21） ====================

    @Test
    fun `mention numeric prefers username lookup`() = runBlocking {
        server.respondJson("""{"data":[{"uid":777,"username":"12345"}],"time":1}""")
        // 纯数字先按用户名反查：查到就用该用户名的 uid，而不是直接把 12345 当 uid
        assertEquals(777L, searchApi.resolveUserByNameOrUid("12345"))
        assertTrue(server.last!!.query.contains("username=12345"))
    }

    @Test
    fun `mention numeric falls back to uid when username missing`() = runBlocking {
        server.respondJson("""{"data":[],"time":1}""")
        assertEquals(12345L, searchApi.resolveUserByNameOrUid("12345"))
    }

    @Test
    fun `mention non numeric missing returns null`() = runBlocking {
        server.respondJson("""{"data":[],"time":1}""")
        assertNull(searchApi.resolveUserByNameOrUid("不存在的人"))
        assertEquals(null, SearchApi.uidFallbackOf("不存在的人"))
        assertEquals(null, SearchApi.uidFallbackOf("0"))
        assertEquals(42L, SearchApi.uidFallbackOf(" 42 "))
    }
}
