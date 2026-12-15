package com.nga.webapi.api

import com.nga.webapi.core.FakeNgaServer
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.core.NgaClient
import com.nga.webapi.model.TopicMisc
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TopicListApiTest {

    private lateinit var server: FakeNgaServer
    private lateinit var api: TopicListApi

    @Before
    fun setUp() {
        server = FakeNgaServer().start()
        api = TopicListApi(NgaClient(NgaClient.defaultClient(), server.baseUrl.toHttpUrl()))
    }

    @After
    fun tearDown() = server.stop()

    /**
     * 结构照 2026-12-14 实测（`fid=-7` 登录态）：行字段 17 个，
     * 合集行多 `parent` / `topic_misc_var`；游客响应没有 `__CU`。
     */
    private fun fixture(loggedIn: Boolean = true) = """
        {"data":{
          ${if (loggedIn) """"__CU":{"uid":39841854,"group_bit":1,"admincheck":"","rvrc":0},""" else ""}
          "__GLOBAL":{"_ATTACH_BASE_VIEW":"img.nga.cn/attachments"},
          "__ROWS":12000,
          "__T":[
            {"tid":48045991,"fid":-7,"subject":"第一条","author":"某人","authorid":123,"type":0,"icon":0,
             "replies":1398,"postdate":1700000000,"lastpost":1700001000,"lastposter":"另一个人",
             "lastmodify":1700001000,"recommend":3,"quote_from":0,"digest":0,
             "topic_misc":"AgLQUfU","jdata":null,"tpcurl":"",
             "parent":{"0":510567,"1":47206901,"2":"[股市]技术分析"},
             "topic_misc_var":{"2":47206901}},
            {"tid":48073226,"fid":-7,"subject":"第二条","author":"别人","authorid":456,"type":0,"icon":0,
             "replies":10,"postdate":1700000000,"lastpost":1700000500,"lastposter":"别人",
             "lastmodify":0,"recommend":0,"quote_from":0,"digest":1,
             "topic_misc":"AwAAAP8BAAAAIg","jdata":{"a":1},"tpcurl":"",
             "parent":null,
             "topic_misc_var":{"3":255,"1":34}}
          ],
          "__T__ROWS":2,"__T__ROWS_PAGE":35,"__R__ROWS_PAGE":20,
          "__F":{"name":"测试版面","custom_level":0}
        },"time":1700002000}
    """.trimIndent()

    @Test
    fun `版面列表 解析条目与分页容量`() = runBlocking {
        server.respondJson(fixture())

        val page = api.forumList(fid = -7, page = 2, orderBy = TopicOrder.LAST_POST_DESC)

        val req = server.last!!
        assertEquals("/thread.php", req.path)
        assertTrue(req.query, req.query.contains("fid=-7"))
        assertTrue(req.query, req.query.contains("page=2"))
        assertTrue(req.query, req.query.contains("order_by=lastpostdesc"))
        assertTrue(req.query, req.query.contains("__output=11"))

        assertEquals(2, page.items.size)
        assertEquals(12000, page.totalRows)
        assertEquals(35, page.rowsPage)
        assertEquals(39841854L, page.currentUid)
        assertEquals("测试版面", page.forumName)
        assertEquals("第一条", page.items[0].subject)
        assertEquals(1398, page.items[0].replies)

        // 合集行：topic_misc_var[2] 与 parent 都要能用
        assertEquals(47206901L, page.items[0].stid)
        assertEquals("[股市]技术分析", page.items[0].parentName)
        assertEquals(510567L, page.items[0].parentFid)
        // 非合集行
        assertEquals(0L, page.items[1].stid)
        assertNull(page.items[1].parentName)
        // 字体位：{"1":34} = 蓝 + 粗
        assertEquals(34, page.items[1].fontBits)
    }

    @Test
    fun `游客访问公开版面 没有 __CU 也不算失败`() = runBlocking {
        server.respondJson(fixture(loggedIn = false))

        val page = api.forumList(fid = 7)

        assertEquals(2, page.items.size)
        assertNull(page.currentUid)
        assertEquals("测试版面", page.forumName)
    }

    @Test
    fun `合集列表 用 stid 定位 不带 fid`() = runBlocking {
        server.respondJson(fixture())

        api.collectionList(stid = 47206901, page = 2)

        val q = server.last!!.query
        assertTrue(q, q.contains("stid=47206901"))
        assertTrue("合集只能用 stid，不能混 fid", !q.contains("fid="))
        assertTrue(q, q.contains("page=2"))
        assertTrue(q, q.contains("__output=11"))
    }

    @Test
    fun `不传排序时不带 order_by`() = runBlocking {
        server.respondJson(fixture())
        api.forumList(fid = -7)
        assertTrue(server.last!!.query, !server.last!!.query.contains("order_by"))
    }

    /**
     * 4.3 版面精华：官方 `common.js:166-169` 是 `recommend=1&order_by=postdatedesc&admin=1&fid=`，
     * 实测（`TopicListApi.md` §2）`admin=1` 可省，`recommend=1` 必须带。
     */
    @Test
    fun `版面精华带 recommend=1`() = runBlocking {
        server.respondJson(fixture())

        api.forumList(fid = -7, page = 1, orderBy = TopicOrder.POST_DATE_DESC, digestOnly = true)

        val q = server.last!!.query
        assertTrue(q, q.contains("recommend=1"))
        assertTrue(q, q.contains("fid=-7"))
        assertTrue(q, q.contains("order_by=postdatedesc"))
        assertTrue(q, q.contains("__output=11"))
    }

    @Test
    fun `普通列表不带 recommend`() = runBlocking {
        server.respondJson(fixture())
        api.forumList(fid = -7)
        assertTrue(server.last!!.query, !server.last!!.query.contains("recommend="))
    }

    /**
     * 4.7 合集精华区：官方 `common.js:168` 是 `key=&content=36&stid=`——
     * 合集**没有** `recommend` 语义，两个入口不能互换（`TopicListApi.md` §11）。
     */
    @Test
    fun `合集精华用 key空串 + content=36 且不带 recommend`() = runBlocking {
        server.respondJson(fixture())

        api.collectionList(stid = 47206901, page = 1, digestOnly = true)

        val q = server.last!!.query
        assertTrue(q, q.contains("stid=47206901"))
        assertTrue("空 key 也要下发", q.contains("key="))
        assertTrue(q, q.contains("content=36"))
        assertTrue("合集精华不能混 recommend", !q.contains("recommend="))
    }

    @Test
    fun `合集普通列表不带 content`() = runBlocking {
        server.respondJson(fixture())
        api.collectionList(stid = 47206901)
        val q = server.last!!.query
        assertTrue(q, !q.contains("content=") && !q.contains("key="))
    }

    /**
     * `__output=8` 的 `__T` 是数字键对象（web-vite `normalizeTopicRows` 同款归一）。
     * 合集精华这类走 8 的响应不能因为形态不同被当成空页。
     */
    @Test
    fun `__T 数字键对象形态也能解析`() = runBlocking {
        server.respondJson(
            """{"data":{"__ROWS":20,"__T":{"0":{"tid":101,"fid":7,"subject":"对象形态","recommend":1},"1":{"tid":102,"fid":7,"subject":"第二行"}},"__F":{"name":"测试版面"}}}""",
        )

        val page = api.collectionList(stid = 47206901, digestOnly = true)

        assertEquals(2, page.items.size)
        assertEquals(listOf(101L, 102L), page.items.map { it.tid })
        assertEquals(2, page.rawRowCount)
        assertEquals("测试版面", page.forumName)
    }

    /**
     * 实测 `fid=7&page=300`：`__T` 为 JSON `null`、`__ROWS` 仍是 3770576。
     * 这种「翻过头」要当成空页交给调用方判到底，不能抛解析失败。
     */
    @Test
    fun `翻页越界 __T 为 null 时按空页处理`() = runBlocking {
        server.respondJson(
            """{"data":{"__ROWS":3770576,"__T__ROWS_PAGE":35,"__T":null,"__F":{"name":"艾泽拉斯议事厅"}}}""",
        )
        val page = api.forumList(fid = 7, page = 300)
        assertTrue("越界页应为空", page.items.isEmpty())
        assertEquals(0, page.rawRowCount)
        assertEquals(3770576, page.totalRows)
    }

    /**
     * `__ROWS` 是版面主题总数（实测 3770576），一页 35 条也能拿到同样的值，
     * 所以「本页拿到 35 条 + totalRows 3770576」不能推出还有下一页——这里锁住字段语义。
     */
    @Test
    fun `__ROWS 是主题总数 与本页条数无关`() = runBlocking {
        server.respondJson(fixture().replace("\"__ROWS\":12000", "\"__ROWS\":3770576"))
        val page = api.forumList(fid = 7)
        assertEquals(3770576, page.totalRows)
        assertEquals(2, page.rawRowCount)
    }

    @Test
    fun `返回 HTML 页面时报解析失败 而不是空列表`() = runBlocking {        server.respond("<html><body>版面页</body></html>")
        var thrown: Throwable? = null
        try {
            api.forumList(fid = -7)
        } catch (e: NgaApiException) {
            thrown = e
        }
        assertTrue("HTML 响应应判解析失败", thrown is NgaApiException.ParseError)
    }

    /**
     * 实测 `fid=-7` 游客：HTTP 403 + `{"error":["1:未登录","<br/><a ...>[登录]</a> …"]}`。
     * 客户端要把文案剥干净并归到「未登录」，好让 UI 直接引导登录。
     */
    @Test
    fun `游客访问需登录版面 403 归为未登录`() = runBlocking {
        server.respondStatus(
            403,
            """{"error":["1:\u672a\u767b\u5f55","<br\/><a style=\"color:darkred\" href=\"\/nuke.php?__lib=login\">[\u767b\u5f55]<\/a>"]}""",
        )
        var thrown: Throwable? = null
        try {
            api.forumList(fid = -7)
        } catch (e: NgaApiException) {
            thrown = e
        }
        assertTrue("403 未登录应单独归类，实际 $thrown", thrown is NgaApiException.NotLoggedIn)
        assertEquals("未登录", (thrown as NgaApiException.NotLoggedIn).detail)
    }

    @Test
    fun `其它 403 保留文案与状态码`() = runBlocking {
        server.respondStatus(403, """{"error":["2:\u6743\u9650\u4e0d\u8db3"]}""")
        var thrown: Throwable? = null
        try {
            api.forumList(fid = -7)
        } catch (e: NgaApiException) {
            thrown = e
        }
        assertTrue(thrown is NgaApiException.ApiError)
        thrown as NgaApiException.ApiError
        assertEquals(403, thrown.httpCode)
        assertEquals(2, thrown.code)
        assertEquals("权限不足", thrown.detail)
    }

    @Test
    fun `topic_misc 非法串不崩 十进制老形态走兜底`() {
        assertEquals(0L, TopicMisc.stid(""))
        assertEquals(0L, TopicMisc.stid("abc"))
        // 老形态：16777216 = 1 shl 24 → 合集 id 1
        assertEquals(1L, TopicMisc.stid("16777216"))
    }
}
