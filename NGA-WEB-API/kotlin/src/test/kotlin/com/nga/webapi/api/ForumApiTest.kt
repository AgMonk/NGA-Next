package com.nga.webapi.api

import com.nga.webapi.core.FakeNgaServer
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.core.NgaClient
import com.nga.webapi.model.ForumSearchItem
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.URLDecoder

class ForumApiTest {

    private lateinit var server: FakeNgaServer
    private lateinit var api: ForumApi

    @Before
    fun setUp() {
        server = FakeNgaServer().start()
        api = ForumApi(NgaClient(NgaClient.defaultClient(), server.baseUrl.toHttpUrl()))
    }

    @After
    fun tearDown() = server.stop()

    private fun sample(): String =
        checkNotNull(javaClass.getResourceAsStream("/nga/forum-search.json")) {
            "缺少测试样本 forum-search.json"
        }.use { it.readBytes().toString(Charsets.UTF_8) }

    @Test
    fun `版面搜索 真实响应 解析合集与 relevance`() = runBlocking {
        server.respondJson(sample())

        val items = api.search("少前")

        val req = server.last!!
        assertEquals("/forum.php", req.path)
        val key = URLDecoder.decode(req.query.substringAfter("key=").substringBefore("&"), "UTF-8")
        assertEquals("少前", key)
        assertTrue(req.query, req.query.contains("__output=11"))

        assertEquals(8, items.size)
        val first = items.first()
        assertEquals(-195362L, first.fid)
        assertEquals("少前2：追放", first.name)
        assertEquals(0L, first.stid)
        assertTrue("relevance 是 double", first.relevance > 9.0)

        // 合集条目：stid != 0，fid 是它所属版面
        val col = items.first { it.stid != 0L }
        assertEquals(-60157311L, col.fid)
        assertEquals(28803353L, col.stid)
        assertTrue(col.isCollection)
    }

    @Test
    fun `搜索结果 index 是十六进制 GBK 关键词`() = runBlocking {
        server.respondJson(sample())

        val items = api.search("少前")
        items.forEach {
            assertTrue("indexText 应解出中文：${it.index}", it.indexText.contains("少前") || it.name.contains("少前"))
        }
        // 直接验解码器：c9d9c7b0 = 少前
        assertEquals("少前", ForumSearchItem.decodeHexGbk("c9d9c7b0"))
        assertEquals("少前", ForumSearchItem.decodeHexGbk("C9D9C7B0"))
        assertEquals("", ForumSearchItem.decodeHexGbk("xyz"))
        assertEquals("", ForumSearchItem.decodeHexGbk("abc"))
    }

    @Test
    fun `收藏列表 解析分组数组`() = runBlocking {
        server.respondJson(
            """{"data":[[
                {"id":-195362,"fid":-195362,"name":"少前2：追放","info":null},
                {"id":-60157311,"fid":-60157311,"name":"少前:云图计划","info":{"0":1}},
                {"id":35925536,"stid":35925536,"name":"游戏合集"}
            ]],"time":1}""",
        )

        val groups = api.favorList()

        assertEquals("/nuke.php", server.last!!.path)
        val q = server.last!!.query
        assertTrue(q, q.contains("__lib=forum_favor2"))
        assertTrue(q, q.contains("action=get"))
        assertTrue(q, q.contains("__output=11"))

        assertEquals(1, groups.size)
        assertEquals(3, groups[0].forums.size)
        assertEquals("少前2：追放", groups[0].forums[0].name)
        assertEquals(-60157311L, groups[0].forums[1].fid)
        // 合集收藏条目：fid 缺失（默认 0），stid / id = 合集 id
        val collection = groups[0].forums[2]
        assertEquals(0L, collection.fid)
        assertEquals(35925536L, collection.stid)
        assertEquals(35925536L, collection.id)
        assertTrue(collection.isCollection)
        assertTrue(!groups[0].forums[0].isCollection)
    }

    @Test
    fun `收藏与取消收藏 请求形态按合集区分`() = runBlocking {
        server.respondJson("""{"data":{"0":"操作成功 请刷新页面"},"time":1}""")
        assertEquals("操作成功 请刷新页面", api.favorAdd(fid = 7))
        var q = server.last!!.query
        assertEquals("POST", server.last!!.method)
        // 2026-12-14：writeFavor 的 __output 改 11（3 会回 GBK script 壳，ForumApi.md §10）
        assertTrue(q, q.contains("action=add") && q.contains("fid=7") && q.contains("__output=11"))

        api.favorAdd(fid = -60157311, stid = 28803353)
        assertTrue(server.last!!.query, server.last!!.query.contains("fid=t28803353"))

        api.favorDel(fid = -60157311, stid = 28803353)
        q = server.last!!.query
        assertTrue("删合集用 stid= 参数", q.contains("action=del") && q.contains("stid=28803353"))

        api.favorDel(fid = 7)
        assertTrue(server.last!!.query, server.last!!.query.contains("action=del") && server.last!!.query.contains("fid=7"))

        api.favorSync()
        assertTrue(server.last!!.query, server.last!!.query.contains("action=sync"))
    }

    @Test
    fun `版面管理信息 走 POST 表单`() = runBlocking {
        server.respondJson("""{"data":{"fid":7,"name":"网事杂谈","custom_level":0},"time":1}""")

        val info = api.modifyInfo(7)

        assertEquals("POST", server.last!!.method)
        assertTrue(server.last!!.query, server.last!!.query.contains("__lib=modify_forum"))
        assertTrue("fid 放 body", server.last!!.body.contains("fid=7"))
        assertTrue("__output 放 body", server.last!!.body.contains("__output=3"))
        assertEquals("网事杂谈", info["name"]?.toString()?.trim('"'))
    }

    @Test
    fun `子版面屏蔽与取消屏蔽 请求形态对齐 web-vite`() = runBlocking {
        server.respondJson("""{"data":["操作成功 请刷新页面"],"time":1}""")

        // add = 屏蔽（取消合并显示）
        val addMsg = api.blockSubForumAdd(fid = 7, mirrorId = 12700430)
        assertEquals("操作成功 请刷新页面", addMsg)
        var req = server.last!!
        assertEquals("POST", req.method)
        assertEquals("/nuke.php", req.path)
        assertTrue(req.query, req.query.contains("__lib=user_option"))
        assertTrue(req.query, req.query.contains("__act=set"))
        assertTrue(req.query, req.query.contains("raw=3"))
        assertTrue(req.query, req.query.contains("add=12700430"))
        assertTrue(req.query, req.query.contains("__output=11"))
        assertEquals("7", req.form["fid"])
        assertEquals("1", req.form["type"])
        assertEquals("add_to_block_tids", req.form["info"])

        // del = 取消屏蔽（恢复合并显示）
        api.blockSubForumDel(fid = 7, mirrorId = 12700430)
        req = server.last!!
        assertTrue(req.query, req.query.contains("del=12700430"))
        assertEquals("7", req.form["fid"])
    }

    @Test
    fun `搜索被限流时抛限流异常`() = runBlocking {        server.respondStatus(503, "<html>busy</html>", "text/html")
        var thrown: Throwable? = null
        try {
            api.search("少前")
        } catch (e: NgaApiException) {
            thrown = e
        }
        assertTrue("503 应归为限流，实际 $thrown", thrown is NgaApiException.RateLimited)
    }
}
