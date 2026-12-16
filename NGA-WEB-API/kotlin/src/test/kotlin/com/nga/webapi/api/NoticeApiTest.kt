/*
 * NoticeApi 单测（NoticeApi.md §1 + 00-conventions §9.21/9.24）：
 * 裸 JS 字面量（键名无引号）、分组 0/1/2 + unread/lasttime 标量过滤、
 * 官方 tab 归并（组 1 的 10/11/12 并入回复栏）、组值双形态（数组 / 数字键对象）、
 * 空提醒 data["0"]="" 、clear 走 POST __act=del + __output=8、set_post_tag __output=3。
 */

package com.nga.webapi.api

import com.nga.webapi.core.FakeNgaServer
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.core.NgaClient
import com.nga.webapi.model.NoticeBit
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class NoticeApiTest {

    private lateinit var server: FakeNgaServer
    private lateinit var api: NoticeApi

    @Before
    fun setUp() {
        server = FakeNgaServer().start()
        api = NoticeApi(NgaClient(NgaClient.defaultClient(), server.baseUrl.toHttpUrl()))
    }

    @After
    fun tearDown() = server.stop()

    /** §1 实测形态：裸字面量键名 + 三分组 + 标量混在同层。 */
    private fun inboxFixture() = """
        {"data":{"0":{
          "0":[{ 9: 1796632090, 0:1, 1:650, 3:39841854, 6:48090001, 7:890303056, 10:1, 12:0,
                 2:"某人", 4:"UID:39841854", 5:"主题标题"}],
          "1":[{"9":1796630000,"0":10,"1":63137267,"2":"私信人","3":39841854,"6":5848173},
               {"9":1796625000,"0":13,"1":0,"2":"举报人","3":39841854,"6":48090001,"11":"垃圾广告","13":"1"}],
          "2":[{"9":1796620000,"0":17,"1":0,"2":"#SYSTEM#","5":"获得了支持或反对","6":48090001,"7":890303056,"10":0}],
          "unread":3,
          "lasttime":1796632000
        }},"time":1796632093}
    """.trimIndent()

    @Test
    fun `get_all parses bare literal and merges pm events into reply tab`() = runBlocking {
        server.respond(inboxFixture())

        val box = api.getAll()

        val req = server.last!!
        assertEquals("GET", req.method)
        assertEquals("/nuke.php", req.path)
        assertTrue(req.query, req.query.contains("__lib=noti"))
        assertTrue(req.query, req.query.contains("__act=get_all"))
        assertTrue(req.query, req.query.contains("__output=8"))
        assertFalse(req.query.contains("__output=11"))

        // 组 1 的 type 10（私信事件）并入回复栏；type 13 留在私信栏
        assertEquals(2, box.reply.size)
        assertEquals(1, box.message.size)
        assertEquals(1, box.system.size)

        // 回复栏按时间倒序：type 1（1796632090）在前，私信事件（1796630000）在后
        val replyType1 = box.reply[0]
        assertEquals(1, replyType1.type)
        assertEquals("某人", replyType1.actorName)
        assertEquals(48090001L, replyType1.tid)
        assertEquals(890303056L, replyType1.pid)
        assertEquals(1796632090L, replyType1.time)

        // 私信事件：field 6 是会话 mid，不是 tid
        val pmEvent = box.reply[1]
        assertEquals(10, pmEvent.type)
        assertEquals(5848173L, pmEvent.tid)
        assertEquals("私信人", pmEvent.actorName)

        // type 13 举报：reason=field 11、category=field 13，留在私信栏（组 1 非 10/11/12）
        val report = box.message[0]
        assertEquals(13, report.type)
        assertEquals("垃圾广告", report.reason)
        assertEquals("1", report.category)

        // 组 2 type 17 点赞（field 7 存在=楼层被赞）
        val upvote = box.system[0]
        assertEquals(17, upvote.type)
        assertEquals(890303056L, upvote.pid)

        assertEquals(3, box.unread)
        assertEquals(1796632000L, box.lasttime)
    }

    @Test
    fun `empty inbox data0 empty string is legal`() = runBlocking {
        server.respond("""{"data":{"0":""},"time":1}""")
        val box = api.getAll()
        assertTrue(box.isEmpty)
        assertEquals(0, box.unread)
    }

    @Test
    fun `group values tolerate object-wrapped form and skip bad rows`() = runBlocking {
        // 组 0 用数字键包裹对象形态（§1 附带发现 2）；组 1 是空串；脏行 type=0 丢弃
        server.respond(
            """
            {"data":{"0":{
              "0":{"0":{"9":1700000001,"0":2,"1":650,"3":39841854,"6":48090001,
                       "7":890243880,"8":890234408,"2":"虚_幻","4":"UID:39841854","5":"标题"},
                   "1":{"0":0,"1":650,"9":1700000002}},
              "1":"",
              "2":[{"9":1700000003,"0":9,"2":"#SYSTEM#"}],
              "unread":0,"lasttime":1700000003
            }},"time":1}
            """.trimIndent(),
        )
        val box = api.getAll()
        assertEquals(1, box.reply.size)
        val type2 = box.reply[0]
        assertEquals(2, type2.type)
        // type 2：field 7=对方回复 pid、field 8=我的被回复 pid（§9.21.3）
        assertEquals(890243880L, type2.pid)
        assertEquals(890234408L, type2.relatedPid)
        assertEquals(1, box.system.size) // type 9 IP 变化
        assertTrue(box.message.isEmpty())
    }

    @Test
    fun `clear posts act del with output 8`() = runBlocking {
        server.respond("""{"data":{"0":"操作成功"},"time":1}""")
        api.clear()
        val req = server.last!!
        assertEquals("POST", req.method)
        assertTrue(req.query, req.query.contains("__lib=noti"))
        assertEquals("del", req.form["__act"])
        assertEquals("8", req.form["__output"])
    }

    @Test
    fun `set_post_tag uses output 3 and posts no_hint tid pid`() = runBlocking {
        server.respond("""{"data":["操作成功"],"time":1}""")
        val msg = api.setPostNotice(tid = 48090001, pid = 0, noHint = true)
        assertEquals("操作成功", msg)
        val req = server.last!!
        assertTrue(req.query, req.query.contains("__act=set_post_tag"))
        assertTrue(req.query, req.query.contains("__output=3"))
        assertEquals("1", req.form["no_hint"])
        assertEquals("48090001", req.form["tid"])
        assertEquals("0", req.form["pid"])

        api.setPostNotice(tid = 48090001, pid = 890234408, noHint = false)
        assertEquals("0", server.last!!.form["no_hint"])
        assertEquals("890234408", server.last!!.form["pid"])
    }

    @Test
    fun `business error surfaces as api error`() = runBlocking {
        server.respond("""{"error":{"0":"未登录"},"time":1}""")
        val err = runCatching { api.getAll() }.exceptionOrNull()
        assertTrue(err is NgaApiException.ApiError)
    }

    @Test
    fun `parsed items retain server group bit after tab merge`() = runBlocking {
        server.respond(inboxFixture())
        val box = api.getAll()

        // 分组键即 bit；10/11/12 虽并入回复栏，bit 仍为 MSG（「查看私信」按 bit 判）
        assertEquals(NoticeBit.REPLY, box.reply[0].bit)
        assertEquals(NoticeBit.MSG, box.reply[1].bit)
        assertEquals(NoticeBit.MSG, box.message[0].bit)
        assertEquals(NoticeBit.SYS, box.system[0].bit)
    }
}
