package com.nga.webapi.api

import com.nga.webapi.core.FakeNgaServer
import com.nga.webapi.core.NgaClient
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.nio.charset.Charset
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TopicReadApiTest {

    private lateinit var server: FakeNgaServer
    private lateinit var api: TopicReadApi

    @Before
    fun setUp() {
        server = FakeNgaServer().start()
        api = TopicReadApi(NgaClient(NgaClient.defaultClient(), server.baseUrl.toHttpUrl()))
    }

    @After
    fun tearDown() = server.stop()

    private fun readFixture() = """
        {"data":{
          "__CU":{"uid":39841854,"group_bit":1,"admincheck":"","rvrc":0},
          "__GLOBAL":{"_ATTACH_BASE_VIEW":"img.nga.cn/attachments"},
          "__T":{"tid":48045991,"fid":-7,"subject":"测试主题","author":"某人","authorid":123,
                 "replies":1398,"locked":0,"recommend":0,"postdate":1700000000,
                 "lastpost":1700001000,"lastposter":"另一个人","digest":0,
                 "topic_misc":"16777216","quote_from":0,"quote_to":0,"this_visit_rows":20},
          "__R":{
            "0":{"pid":0,"fid":-7,"tid":48045991,"authorid":123,"type":0,"score":5,"score_2":1,
                 "recommend":0,"postdate":1700000000,"subject":"主楼","alterinfo":"",
                 "content":"正文<br/>第二行[s:a2:干杯]","lou":0,"content_length":20,
                 "from_client":"ios","reply_to":0,"postdatetimestamp":1700000000},
            "1":{"pid":890503131,"fid":-7,"tid":48045991,"authorid":456,"type":0,"score":0,"score_2":0,
                 "recommend":0,"postdate":1700000100,"subject":"","alterinfo":"2026-12-10 12:00\t改了标题",
                 "content":"回复内容","lou":56,"content_length":4,
                 "from_client":"","reply_to":0,"postdatetimestamp":1700000100}
          },
          "__U":{
            "123":{"uid":123,"username":"某人","avatar":"mon_202401/01/a.png","credit":10,"rvrc":5,
                   "postnum":100,"groupid":0,"memberid":0,"medal":"","reputation":"","signature":"签名",
                   "site":"","honor":"","regdate":1500000000,"mute_time":0,"thisvisit":1700000000},
            "-1":{"uid":-1,"username":"#anony_abc123","avatar":""},
            "999":{"uid":999,"username":"UID:999","avatar":""}
          },
          "__F":{"custom_level":0,"name":"测试版面"},
          "__R__ROWS":2,"__R__ROWS_PAGE":20,"__ROWS":1399,"__PAGE":3
        },"encode":"GBK","time":1700002000}
    """.trimIndent()

    @Test
    fun `读主题 解析楼层 用户 主题头与分页`() = runBlocking {
        server.respondJson(readFixture())

        val page = api.readTopic(tid = 48045991, page = "3")

        val req = server.last!!
        assertEquals("/read.php", req.path)
        assertEquals("GET", req.method)
        assertTrue(req.query, req.query.contains("tid=48045991"))
        assertTrue(req.query, req.query.contains("page=3"))
        assertTrue(req.query, req.query.contains("__output=8"))

        assertEquals("测试主题", page.header!!.subject)
        assertEquals(-7L, page.header!!.fid)
        assertEquals(1399, page.totalRows)
        assertEquals(3, page.page)
        assertEquals(20, page.rowsPage)

        // __R 是数字键对象，顺序即楼层顺序
        assertEquals(2, page.posts.size)
        assertEquals(0, page.posts[0].lou)
        assertEquals("正文<br/>第二行[s:a2:干杯]", page.posts[0].content)
        // 审核/隐藏楼层造成 lou 跳号：40..54 之后是 56
        assertEquals(56, page.posts[1].lou)
        assertTrue(page.posts[1].alterinfo.contains('\t'))

        // 用户表：正 uid、匿名负 uid、游客匿名化
        assertEquals("某人", page.user(123)!!.username)
        assertEquals("#anony_abc123", page.user(-1)!!.username)
        assertEquals("", page.user(999)!!.avatar)
        assertEquals("测试版面", page.forumName)
    }

    @Test
    fun `只看作者 传 authorid 且 page=e 原样透传`() = runBlocking {
        server.respondJson(readFixture())
        api.readTopic(tid = 1, page = "e", authorId = 123)
        val q = server.last!!.query
        assertTrue(q, q.contains("authorid=123"))
        assertTrue(q, q.contains("page=e"))
    }

    @Test
    fun `槽位区间按 lou 计算 含末页收缩`() {
        val page = TopicPageFixture.page(page = 3, rowsPage = 20, totalRows = 1399)
        assertEquals(40..59, page.slotRange())

        val last = TopicPageFixture.page(page = 70, rowsPage = 20, totalRows = 1399)
        // 70 页只到 1380..1398，不能越界成 1399
        assertEquals(1380..1398, last.slotRange())
    }

    @Test
    fun `没有 __T 时不崩 返回空头`() = runBlocking {
        server.respondJson("""{"data":{"__R":{},"__ROWS":0},"time":1}""")
        val page = api.readTopic(tid = 1)
        assertNull(page.header)
        assertTrue(page.posts.isEmpty())
        assertEquals(0, page.totalRows)
    }

    /**
     * 实测 `read.php?__output=8` 响应头是 `Content-Type: text/javascript; charset=GBK`，
     * 带 `__inchst=UTF8` 也不转 UTF-8（`00-conventions.md` §9.53）。
     * 按 UTF-8 解会得到满屏 U+FFFD，所以这条按 GBK 编码回，断言中文能读出来。
     */
    @Test
    fun `read 接口响应是 GBK 时 中文正常解码`() = runBlocking {
        val body = readFixture().replace("测试主题", "测试主题（GBK）").replace("正文", "正文中文")
        server.respondBytes(body.toByteArray(Charset.forName("GBK")), "text/javascript; charset=GBK")
        val page = api.readTopic(tid = 48045991)
        assertEquals("测试主题（GBK）", page.header?.subject)
        assertTrue(page.posts.first().content.contains("正文中文"))
        assertTrue(
            "不应出现替换字符，实际 ${page.posts.first().content}",
            !page.posts.first().content.contains('\uFFFD'),
        )
    }
}

/** 只用来构造 [com.nga.webapi.model.TopicPage] 的小工厂，避免测试里重复写参数。 */
private object TopicPageFixture {
    fun page(page: Int, rowsPage: Int, totalRows: Int) = com.nga.webapi.model.TopicPage(
        header = null,
        posts = emptyList(),
        users = emptyMap(),
        totalRows = totalRows,
        page = page,
        rowsPage = rowsPage,
    )
}
