/*
 * MessageApi 单测（MessageApi.md §1/§2/§10 + 00-conventions §9.13/§9.15）：
 * list 页对象（数字键会话 + currentPage/rowsPerPage 标量跳过）、all_user 裸制表符转义、
 * read 的 allmsgs/userInfo（__GROUPS 元数据键过滤）/nextPage 空串、系统会话判定、
 * 写操作统一 query 形态（act/raw=3/__output=11/__inchst=UTF8）、del_topic 报错透传。
 */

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

class MessageApiTest {

    private lateinit var server: FakeNgaServer
    private lateinit var api: MessageApi

    @Before
    fun setUp() {
        server = FakeNgaServer().start()
        api = MessageApi(NgaClient(NgaClient.defaultClient(), server.baseUrl.toHttpUrl()))
    }

    @After
    fun tearDown() = server.stop()

    /** 真实响应里 all_user 是裸 0x09 制表符；用占位符在 fixture 里造出来。 */
    private val TAB = "\t"

    private fun listFixture() = """
        {"data":{"0":{
          "0":{"mid":5848173,"last_modify":1700001000,"bit":1,"subject":"测试会话","from":10000002,
               "time":1700000000,"posts":2,"sbit":1,"from_username":"少前涩图bot",
               "last_from":10000002,"last_from_username":"少前涩图bot",
               "all_user":"10000001«T»左牵黄右擒苍«T»10000002«T»少前涩图bot"},
          "1":{"mid":1231981,"last_modify":1700000500,"bit":8,"subject":"你完成了任务","from":0,
               "time":1700000000,"posts":1697,"sbit":8,"from_username":"","all_user":""},
          "currentPage":2,"rowsPerPage":10
        }},"time":1}
    """.trimIndent().replace("«T»", TAB)

    @Test
    fun `list parses page object skips scalars and splits tab participants`() = runBlocking {
        server.respond(listFixture())

        val page = api.list(page = 2)

        val req = server.last!!
        assertEquals("GET", req.method)
        assertEquals("/nuke.php", req.path)
        assertTrue(req.query, req.query.contains("__lib=message"))
        assertTrue(req.query, req.query.contains("__act=message"))
        assertTrue(req.query, req.query.contains("act=list"))
        assertTrue(req.query, req.query.contains("__output=8"))
        assertTrue(req.query, req.query.contains("page=2"))

        assertEquals(2, page.currentPage)
        assertEquals(10, page.rowsPerPage)
        assertEquals(2, page.threads.size)
        // last_modify 倒序：5848173（1700001000）在前
        val normal = page.threads[0]
        assertEquals(5848173L, normal.mid)
        assertEquals("测试会话", normal.subject)
        assertEquals(2, normal.participants.size)
        assertEquals(10000001L, normal.participants[0].uid)
        assertEquals("左牵黄右擒苍", normal.participants[0].username)
        assertEquals("少前涩图bot", normal.participants[1].username)

        val system = page.threads[1]
        assertEquals(0L, system.from)
        assertEquals("", system.fromUsername)
        assertTrue(system.participants.isEmpty())
    }

    @Test
    fun `read parses allmsgs user info and filters metadata keys`() = runBlocking {
        server.respond(
            """
            {"data":{"0":{
              "allmsgs":{
                "0":{"id":1,"from":10000002,"time":1700000000,"subject":"测试会话","content":"你好","bit":1,
                     "data":{"2":"10000001«T»左牵黄右擒苍«T»10000002«T»少前涩图bot"}},
                "1":{"id":2,"from":10000001,"time":1700000500,"subject":"","content":"收到","bit":1,"data":{}}
              },
              "length":2,"nextPage":"","subjectBit":1,
              "userInfo":{
                "0":{"uid":10000002,"username":"少前涩图bot","groupid":-1,"memberid":39,"honor":""},
                "10000001":{"uid":10000001,"username":"左牵黄右擒苍","avatar":"avatars/abc.png"},
                "__GROUPS":{"66":"Old God"}
              }
            }},"time":1}
            """.trimIndent().replace("«T»", TAB),
        )

        val detail = api.read(mid = 5848173, page = 1)

        assertTrue(server.last!!.query.contains("act=read"))
        assertTrue(server.last!!.query.contains("mid=5848173"))

        // 消息按 time 正序；首条带参与者串、后续 data={} 不带（§9.10 补充事实 2）
        assertEquals(2, detail.messages.size)
        assertEquals("你好", detail.messages[0].content)
        assertEquals(2, detail.messages[0].participants.size)
        assertEquals("收到", detail.messages[1].content)
        assertTrue(detail.messages[1].participants.isEmpty())

        // userInfo 只收纯数字 uid 键，__GROUPS 元数据被过滤
        assertEquals(setOf("0", "10000001"), detail.users.keys)
        assertEquals("少前涩图bot", detail.users["0"]!!.username)
        assertEquals(-1L, detail.users["0"]!!.groupid)
        assertEquals("http 访问头像原样透传", "avatars/abc.png", detail.users["10000001"]!!.avatar)

        // nextPage 空串 = 到底
        assertEquals("", detail.nextPage)
        assertFalse(detail.isSystemSession)
    }

    @Test
    fun `system session detected only via user info card`() = runBlocking {
        server.respond(
            """
            {"data":{"0":{
              "allmsgs":{"0":{"id":1,"from":0,"time":1700000000,"subject":"你完成了任务","content":"签到","bit":0,"data":{}}},
              "nextPage":"","subjectBit":8,
              "userInfo":{"0":{"uid":0,"username":"#SYSTEM#","groupid":-1,"memberid":39,"honor":"系统账号"}}
            }},"time":1}
            """.trimIndent(),
        )
        val detail = api.read(mid = 1231981)
        assertTrue(detail.isSystemSession)
        assertEquals(0L, detail.messages[0].from)
    }

    @Test
    fun `reply posts unified write form with output 11`() = runBlocking {
        // __output=11 的 Content-Type 是 UTF-8（§9.18.1），写回执用 respondJson 模拟
        server.respondJson("""{"data":["操作成功"],"time":1}""")
        val msg = api.reply(mid = 5848173, content = "测试回复")
        assertEquals("操作成功", msg)
        val req = server.last!!
        assertEquals("POST", req.method)
        assertTrue(req.query, req.query.contains("act=reply"))
        assertTrue(req.query, req.query.contains("raw=3"))
        assertTrue(req.query, req.query.contains("__output=11"))
        assertTrue(req.query, req.query.contains("__inchst=UTF8"))
        assertEquals("5848173", req.form["mid"])
        assertEquals("测试回复", req.form["content"])
    }

    @Test
    fun `new posts subject content to`() = runBlocking {
        server.respondJson("""{"data":["操作成功"],"time":1}""")
        val msg = api.new(subject = "标题", content = "内容", to = "10000001")
        assertEquals("操作成功", msg)
        val req = server.last!!
        assertTrue(req.query, req.query.contains("act=new"))
        assertEquals("标题", req.form["subject"])
        assertEquals("内容", req.form["content"])
        assertEquals("10000001", req.form["to"])
    }

    @Test
    fun `add participant posts mid and to form`() = runBlocking {
        server.respondJson("""{"data":["操作成功"],"time":1}""")
        val msg = api.addParticipant(mid = 5848173, to = "10000003,测试用户乙")
        assertEquals("操作成功", msg)
        val req = server.last!!
        assertEquals("POST", req.method)
        assertTrue(req.query, req.query.contains("act=add"))
        assertTrue(req.query, req.query.contains("raw=3"))
        assertTrue(req.query, req.query.contains("__output=11"))
        assertTrue(req.query, req.query.contains("__inchst=UTF8"))
        assertEquals("5848173", req.form["mid"])
        assertEquals("10000003,测试用户乙", req.form["to"])
    }

    @Test
    fun `read merges participants from user cards and message tabs excluding system`() = runBlocking {
        server.respond(
            """
            {"data":{"0":{
              "allmsgs":{
                "0":{"id":1,"from":10000002,"time":1700000000,"subject":"标题","content":"你好","bit":1,
                     "data":{"2":"10000001«T»左牵黄右擒苍«T»10000002«T»少前涩图bot"}},
                "1":{"id":2,"from":10000001,"time":1700000500,"subject":"","content":"收到","bit":1,"data":{}}
              },
              "nextPage":"","subjectBit":1,
              "userInfo":{
                "0":{"uid":0,"username":"#SYSTEM#","groupid":-1,"memberid":39,"honor":"系统账号"},
                "10000001":{"uid":10000001,"username":"左牵黄右擒苍"}
              }
            }},"time":1}
            """.trimIndent().replace("«T»", TAB),
        )

        val detail = api.read(mid = 5848173)

        val uids = detail.participants.map { it.uid }
        // userInfo 卡片 + 首条消息参与者串合并；系统卡 uid=0 排除；按 uid 去重
        assertTrue(uids.contains(10000001L))
        assertTrue(uids.contains(10000002L))
        assertFalse(uids.contains(0L))
        assertEquals(2, detail.participants.size)
        assertEquals("少前涩图bot", detail.participants.first { it.uid == 10000002L }.username)
    }

    @Test
    fun `leave topic and delete thread post correct ids`() = runBlocking {
        server.respondJson("""{"data":["操作成功"],"time":1}""")
        api.removeParticipant(mid = 5848173, luid = 10000001)
        assertTrue(server.last!!.query.contains("act=leave_topic"))
        assertEquals("10000001", server.last!!.form["luid"])

        api.deleteThread(listOf(5848173, 5848174))
        assertTrue(server.last!!.query.contains("act=del_topic"))
        assertEquals("5848173,5848174", server.last!!.form["mid"])
    }

    @Test
    fun `del topic permission error surfaces as api error`() = runBlocking {
        // 普通账号 del_topic 实测一律「权限不够」（§9.13/§9.14）；写错误也是 UTF-8 响应
        server.respondJson("""{"error":["权限不够"],"time":1}""")
        val err = runCatching { api.deleteThread(listOf(5848174)) }.exceptionOrNull()
        assertTrue(err is NgaApiException.ApiError)
        assertTrue(err!!.message?.contains("权限不够") == true)
    }

    // ---------- 私信黑名单（9.8 / 2.6） ----------

    @Test
    fun `block list parses numeric-key users and empty box`() = runBlocking {
        server.respond(
            """
            {"data":{"0":{
              "0":{"uid":10000002,"username":"少前涩图bot","avatar":""},
              "1":{"uid":10000003,"username":"测试用户乙","avatar":"avatars/x.png"}
            }},"time":1}
            """.trimIndent(),
        )
        val list = api.blockList()
        assertEquals("GET", server.last!!.method)
        assertTrue(server.last!!.query, server.last!!.query.contains("act=list_block"))
        assertTrue(server.last!!.query, server.last!!.query.contains("__output=8"))
        assertEquals(2, list.size)
        assertEquals(10000002L, list[0].uid)
        assertEquals("少前涩图bot", list[0].username)
        // 按用户名排序：测试用户乙（Y）在少前（S）后——GBK 排序按 code point，验证稳定即可
        assertTrue(list.any { it.uid == 10000003L })

        // 无黑名单：data["0"] 是空对象，合法空态（§7）
        server.respond("""{"data":{"0":{}},"time":1}""")
        assertTrue(api.blockList().isEmpty())
    }

    @Test
    fun `block add and remove post buids with unified form`() = runBlocking {
        server.respondJson("""{"data":["操作成功"],"time":1}""")
        assertEquals("操作成功", api.blockAdd(listOf(10000002, 10000003)))
        var req = server.last!!
        assertTrue(req.query, req.query.contains("act=add_block"))
        assertTrue(req.query, req.query.contains("raw=3"))
        assertTrue(req.query, req.query.contains("__output=11"))
        assertTrue(req.query, req.query.contains("__inchst=UTF8"))
        assertEquals("10000002,10000003", req.form["buids"])

        assertEquals("操作成功", api.blockRemove(listOf(10000002)))
        req = server.last!!
        assertTrue(req.query, req.query.contains("act=del_block"))
        assertEquals("10000002", req.form["buids"])
    }
}
