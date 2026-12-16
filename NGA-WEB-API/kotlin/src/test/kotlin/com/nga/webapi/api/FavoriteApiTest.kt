/*
 * FavoriteApi 单测（`FavorApi.md` #6 / #1 的实测形态）：
 * folderList 的两元素数组形态、夹内列表同构解析、denied 受限行、fav 标记。
 */

package com.nga.webapi.api

import com.nga.webapi.core.FakeNgaServer
import com.nga.webapi.core.NgaClient
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class FavoriteApiTest {

    private lateinit var server: FakeNgaServer
    private lateinit var api: FavoriteApi

    @Before
    fun setUp() {
        server = FakeNgaServer().start()
        api = FavoriteApi(NgaClient(NgaClient.defaultClient(), server.baseUrl.toHttpUrl()))
    }

    @After
    fun tearDown() = server.stop()

    /** `__output=11` 实测形态：`data` = [文件夹数组, 更多标志]（FavorApi.md #6）。 */
    private fun folderFixture() = """
        {"data":[[
          {"id":246565,"type":2,"name":"未命名的收藏夹#565","bytes":8256,"length":516,"default":1},
          {"id":246566,"type":1,"name":"技术备份","bytes":1024,"length":3}
        ],0],"time":1700002000}
    """.trimIndent()

    /** 夹内列表同 TopicListApi #1；首行带 tpcurl fav 标记，次行是受限行（实测字段）。 */
    private fun topicFixture() = """
        {"data":{
          "__CU":{"uid":39841854,"group_bit":1},
          "__ROWS":516,
          "__T":[
            {"tid":48045991,"fid":-7,"subject":"已收藏的主题","author":"某人","authorid":123,"type":0,
             "replies":1398,"postdate":1700000000,"lastpost":1700001000,"digest":0,
             "tpcurl":"/read.php?tid=48045991&fav=:F0e5d321","tpcurl_fav":""},
            {"tid":48080001,"fid":-7,"subject":"帐号权限不足","author":"","authorid":0,"type":0,
             "replies":0,"postdate":0,"lastpost":0,"digest":0,"tpcurl":"",
             "denied":"1","error":"帐号权限不足"}
          ],
          "__T__ROWS":2,"__T__ROWS_PAGE":35,
          "__F":{"name":"未命名的收藏夹#565"}
        },"time":1700002000}
    """.trimIndent()

    @Test
    fun `folderList parses array form`() = runBlocking {
        server.respondJson(folderFixture())

        val page = api.folderList(page = 1)

        val req = server.last!!
        assertEquals("/nuke.php", req.path)
        assertTrue(req.query, req.query.contains("__lib=topic_favor_v2"))
        assertTrue(req.query, req.query.contains("__act=list_folder"))
        // __output 与 page 走 POST 表单（对齐官方 JS：参数进 body）
        assertTrue(req.body, req.body.contains("__output=11"))
        assertTrue(req.body, req.body.contains("page=1"))

        assertEquals(2, page.folders.size)
        assertFalse(page.hasMore)
        val default = page.folders[0]
        assertEquals(246565L, default.id)
        assertEquals("未命名的收藏夹#565", default.name)
        assertEquals(516, default.length)
        assertTrue(default.isDefault)
        assertFalse(page.folders[1].isDefault)
    }

    /**
     * 回归：真实收藏夹响应的 `__F` 是**空数组 `[]`**（2026-12-14 实测 `favor=321433`），
     * 老代码直接 `jsonObject` 会抛 `Element class JsonArray is not a JsonObject`，
     * 让整个夹内列表变成一条看不懂的错误。
     */
    private fun topicFixtureEmptyForum() = """
        {"data":{
          "__CU":{"uid":25020670,"group_bit":360672,"admincheck":null,"rvrc":76},
          "__ROWS":247,
          "__T":[{"tid":37382034,"fid":-547859,"subject":"mumu12 使用感受","author":"炸不出二两油",
                  "authorid":60747436,"type":0,"replies":21,"postdate":1700000000,"lastpost":1700001000}],
          "__T__ROWS_PAGE":35,"__R__ROWS_PAGE":20,
          "__F":[]
        },"time":1797247483}
    """.trimIndent()

    @Test
    fun `favorTopics tolerates empty forum array`() = runBlocking {
        server.respondJson(topicFixtureEmptyForum())

        val page = api.favorTopics(favorId = 321433, page = 1)

        assertEquals(247, page.totalRows)
        assertEquals(1, page.items.size)
        assertEquals(null, page.forumName)
        assertEquals(25020670L, page.currentUid)
    }
    @Test
    fun `favorTopics parses rows with fav marker and denied row`() = runBlocking {
        server.respondJson(topicFixture())

        val page = api.favorTopics(favorId = 246565, page = 1)

        val req = server.last!!
        assertEquals("/thread.php", req.path)
        assertTrue(req.query, req.query.contains("favor=246565"))
        assertTrue(req.query, req.query.contains("__output=11"))

        assertEquals(516, page.totalRows)
        assertEquals(2, page.items.size)
        // fav 标记 → 行内收藏星实心
        assertTrue(page.items[0].isFavored)
        assertEquals("已收藏的主题", page.items[0].subject)
        // 受限行：不可点击，错误文案透出
        assertTrue(page.items[1].isDeniedRow)
        assertEquals("帐号权限不足", page.items[1].error)
        assertFalse(page.items[1].isFavored)
    }
    /**
     * 回归：`type=3`（公开 + 默认）是两位组合掩码，解析后按位判公开/默认，
     * 不能按 `type == 1` 把公开的默认夹误判成私密（FavorApi 9.2 实测）。
     */
    @Test
    fun `folderList parses public-plus-default combined type`() = runBlocking {
        server.respondJson("""
            {"data":[[
              {"id":246567,"type":3,"name":"公开且默认","bytes":1024,"length":9,"default":1}
            ],0],"time":1700002000}
        """.trimIndent())

        val page = api.folderList(page = 1)

        val folder = page.folders.single()
        assertEquals(246567L, folder.id)
        assertEquals(9, folder.length)
        assertTrue(folder.isPublic)
        assertTrue(folder.isDefault)
        assertEquals(3, folder.optValue)
    }

    // ---- 写操作（FavorApi.md #3/#5/#7/#8）----

    /** `__output=11` 的真实成功形态：`data` 是**数组**，文案在 `data[0]`。 */
    private fun okFixture(text: String = "操作成功") = """{"data":["$text"],"time":1700002000}"""

    @Test
    fun `addTopic posts folder tid pid`() = runBlocking {
        server.respondJson(okFixture())

        val msg = api.addTopic(folderId = 321433, tid = 37382034, pid = 0)

        val req = server.last!!
        assertEquals("/nuke.php", req.path)
        assertTrue(req.query, req.query.contains("__lib=topic_favor_v2"))
        assertTrue(req.query, req.query.contains("__act=add"))
        assertTrue(req.query, req.query.contains("__output=11"))
        assertEquals("321433", req.form["folder"])
        assertEquals("37382034", req.form["tid"])
        assertEquals("0", req.form["pid"])
        assertEquals("操作成功", msg)
    }

    /** 楼层收藏：pid 非 0；`folder = -1` 是「随收藏新建夹」。 */
    @Test
    fun `addTopic supports floor pid and new folder`() = runBlocking {
        server.respondJson(okFixture("已经收藏了这个帖子, 操作成功"))

        val msg = api.addTopic(folderId = -1, tid = 37382034, pid = 878987759)

        val req = server.last!!
        assertEquals("-1", req.form["folder"])
        assertEquals("878987759", req.form["pid"])
        assertEquals("已经收藏了这个帖子, 操作成功", msg)
    }

    @Test
    fun `removeTopics joins keys and keeps folder`() = runBlocking {
        server.respondJson(okFixture())

        api.removeTopics(folderId = 321433, keys = listOf("37382034", "37382034_878987759"), page = 2)

        val req = server.last!!
        assertTrue(req.query, req.query.contains("__act=del"))
        assertEquals("37382034,37382034_878987759", req.form["tidarray"])
        assertEquals("321433", req.form["folder"])
        assertEquals("2", req.form["page"])
    }

    @Test
    fun `modifyFolder sends opt bitmask`() = runBlocking {
        server.respondJson(okFixture())

        api.modifyFolder(folderId = 321433, name = "", opt = 2)

        val req = server.last!!
        assertTrue(req.query, req.query.contains("__act=modify_folder"))
        assertTrue(req.query, req.query.contains("__output=11"))
        assertEquals("", req.form["name"])
        assertEquals("2", req.form["opt"])
        assertEquals("321433", req.form["folder"])
    }

    @Test
    fun `deleteFolder posts folder`() = runBlocking {
        server.respondJson(okFixture())

        api.deleteFolder(folderId = 321433)

        val req = server.last!!
        assertTrue(req.query, req.query.contains("__act=del_folder"))
        assertTrue(req.query, req.query.contains("__output=11"))
        assertEquals("321433", req.form["folder"])
    }

    /** 业务错误照常上抛，不要被「操作成功」的默认串吞掉。 */
    @Test
    fun `write surfaces business error`() = runBlocking {
        server.respondJson("""{"error":{"code":2048,"message":"你没有权限查看这个收藏夹"},"time":1}""")
        val e = runCatching { api.addTopic(folderId = 1, tid = 2) }.exceptionOrNull()
        assertTrue(e is com.nga.webapi.core.NgaApiException.ApiError)
    }
}