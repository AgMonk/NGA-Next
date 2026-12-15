/*
 * FollowApi 单测（`00-conventions.md` §9.41 实测形态）：
 * 动态 5 段数字键对象（data[1]/data[4] 可能是空串）、get_follow 空对象=到底、
 * follow 写回执 {"0":"操作成功"}、get_follow 必须避开 __output=11。
 */

package com.nga.webapi.api

import com.nga.webapi.core.FakeNgaServer
import com.nga.webapi.core.NgaCharset
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.core.NgaClient
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class FollowApiTest {

    private lateinit var server: FakeNgaServer
    private lateinit var api: FollowApi

    @Before
    fun setUp() {
        server = FakeNgaServer().start()
        api = FollowApi(NgaClient(NgaClient.defaultClient(), server.baseUrl.toHttpUrl()))
    }

    @After
    fun tearDown() = server.stop()

    /** §9.41 ① 实测形态：5 段数字键对象；无关注时 data[1]/data[4] 是空串。 */
    private fun pushFixture() = """
        {"data":{
          "0":{
            "0":{"0":9001,"1":1,"2":63137267,"3":48090001,"4":0,"5":0,"6":1700000000,
                 "summary":"你关注的 [uid=63137267]某人[/uid] 发布了主题 [tid=48090001]新帖[/tid]"},
            "1":{"0":9002,"1":3,"2":25020670,"3":48045991,"4":890141583,"5":666120,"6":1700000100,
                 "summary":"你关注的 [uid=25020670]另一人[/uid] 收藏了主题"}
          },
          "1":{"63137267":{"uid":63137267,"username":"某人","avatar":"avatars/abc.png"},"25020670":""},
          "2":115,
          "3":1,
          "4":{"48090001":{"tid":48090001,"subject":"新帖标题","fid":7}}
        },"time":1700002000}
    """.trimIndent()

    @Test
    fun `push list parses five segments with empty-string tables`() = runBlocking {
        server.respond(pushFixture())

        val page = api.pushList(page = 1)

        val req = server.last!!
        assertEquals("/nuke.php", req.path)
        assertTrue(req.query, req.query.contains("__lib=follow_v2"))
        assertTrue(req.query, req.query.contains("__act=get_push_list"))
        assertTrue(req.body, req.body.contains("__output=8"))
        assertTrue(req.body, req.body.contains("page=1"))

        assertEquals(115, page.totalPages)
        assertEquals(1, page.page)
        assertEquals(2, page.items.size)

        val first = page.items[0]
        assertEquals(1, first.type) // 发布主题
        assertEquals("某人", first.username) // data[1] 用户表命中
        assertEquals("新帖标题", first.subject) // data[4] 主题表命中

        val second = page.items[1]
        assertEquals(3, second.type) // 收藏
        assertEquals(666120L, second.targetUid) // field 5 是被收藏主题作者
        // data[1] 里 25020670 是空串 → username 查表失败为 null，走 summary 兜底
        assertEquals(null, second.username)
        assertEquals("你关注的 [uid=25020670]另一人[/uid] 收藏了主题", second.summary)
    }

    @Test
    fun `push list with no follows tolerates empty-string tables`() = runBlocking {
        server.respond("""{"data":{"0":{},"1":"","2":"","3":"","4":""},"time":1}""")
        val page = api.pushList()
        assertTrue(page.items.isEmpty())
    }

    @Test
    fun `follow list empty object means no more`() = runBlocking {
        server.respond(
            """{"data":{"0":{"0":{"uid":63137267,"username":"某人","avatar":"http://img.nga.178.com/avatars/abc.png"}}},"time":1}""",
        )
        val page1 = api.followList(page = 1)
        assertEquals(1, page1.items.size)
        assertEquals("某人", page1.items[0].username)
        assertTrue(page1.hasMore)
        // avatar 老域 178 → 换 img.nga.cn（§9.41 ④ / §9.57：178 全系失效）
        assertTrue(page1.items[0].avatar!!.startsWith("http://img.nga.cn/avatars/"))

        // 超出末页：data[0] 空对象、无 data[1]
        server.respond("""{"data":{"0":{}},"time":1}""")
        val page2 = api.followList(page = 2)
        assertTrue(page2.items.isEmpty())
        assertFalse(page2.hasMore)
    }

    @Test
    fun `follow list must avoid output 11`() = runBlocking {
        server.respond("""{"data":{"0":{}},"time":1}""")
        api.followList()
        assertTrue(server.last!!.body, server.last!!.body.contains("__output=8"))
        assertFalse(server.last!!.query.contains("__output=11"))
    }

    @Test
    fun `toggle follow posts type 1 or 8`() = runBlocking {
        server.respond("""{"data":{"0":"操作成功"},"time":1}""")
        assertEquals("操作成功", api.toggleFollow(targetUid = 63137267, follow = true))
        assertTrue(server.last!!.body, server.last!!.body.contains("type=1"))
        assertTrue(server.last!!.body, server.last!!.body.contains("id=63137267"))

        assertEquals("操作成功", api.toggleFollow(targetUid = 63137267, follow = false))
        assertTrue(server.last!!.body, server.last!!.body.contains("type=8"))
    }

    @Test
    fun `unreadable follow payload throws parse error`() = runBlocking {
        server.respond("""{"error":["2048:请求错误"],"time":1}""")
        val err = runCatching { api.followList() }.exceptionOrNull()
        assertTrue(err is NgaApiException.ApiError)
    }
}
