package com.nga.webapi.api

import com.nga.webapi.core.FakeNgaServer
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.core.NgaClient
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.nio.charset.Charset
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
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
          "__CU":{"uid":10000001,"group_bit":1,"admincheck":"","rvrc":0},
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

    /**
     * `lite=js` 包裹形态样本（§13）：信封被 `window.script_muti_get_var_store=` 包着，
     * `data` 与 `__output=8` 同构；`__F.custom_level` 是字符串里的裸键字面量。
     */
    private fun liteFixture() = """
        window.script_muti_get_var_store={"data":{
          "__T":{"tid":48045991,"fid":-7,"subject":"快速浏览","author":"某人","authorid":123,
                 "replies":1398,"locked":0,"recommend":0,"postdate":1700000000,
                 "lastpost":1700001000,"lastposter":"另一个人","digest":0},
          "__R":{
            "0":{"pid":0,"fid":-7,"tid":48045991,"authorid":123,"type":0,"content":"正文","lou":0},
            "1":{"pid":890503131,"fid":-7,"tid":48045991,"authorid":456,"type":0,"content":"回复内容","lou":56}
          },
          "__U":{
            "123":{"uid":123,"username":"某人","avatar":"","credit":10},
            "456":{"uid":456,"username":"另一人","avatar":"","credit":0}
          },
          "__F":{"custom_level":"[{r:100,n:\"临时盒饭\"},{r:500,n:\"跑龙套\"}]","name":"测试版面"},
          "__R__ROWS":2,"__R__ROWS_PAGE":20,"__ROWS":1399,"__PAGE":1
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
    fun `读主题 JSON 解析产出全部声望种类名`() = runBlocking {
        val body = readFixture().replace(
            "\"__U\":{",
            "\"__U\":{\"__REPUTATIONS\":{\"91\":{\"0\":\" 脱非入欧 \",\"123\":120},\"-61285727\":{\"0\":\"瓜版声望\"}},",
        )
        server.respondJson(body)

        val page = api.readTopic(tid = 48045991)

        assertEquals(91, page.userMeta.reputationKind)
        assertEquals(" 脱非入欧 ", page.userMeta.reputationName)
        assertEquals(
            mapOf(91 to "脱非入欧", -61285727 to "瓜版声望"),
            page.userMeta.reputationNames,
        )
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

    /**
     * 只看匿名楼层视图（`TopicReadApi.md` §17；`00-conventions.md` §9.47）：
     * `pid` 只是入口锚点，请求须带 `pid=<匿名楼 pid>&opt=512`，`page` 照常透传。
     */
    @Test
    fun `只看匿名 传 anonymPid 时带 pid 与 opt 且 page 透传`() = runBlocking {
        server.respondJson(readFixture())
        api.readTopic(tid = 37938704, page = "2", anonymPid = 890503131)

        val q = server.last!!.query
        assertTrue(q, q.contains("tid=37938704"))
        assertTrue(q, q.contains("page=2"))
        assertTrue(q, q.contains("pid=890503131"))
        assertTrue(q, q.contains("opt=512"))
    }

    /** 不传 `anonymPid` 时请求 URL 与旧形态逐字节等价：不能带 `pid` 与 `opt`。 */
    @Test
    fun `不传 anonymPid 时 query 不带 pid 与 opt`() = runBlocking {
        server.respondJson(readFixture())
        api.readTopic(tid = 1, page = "1", authorId = 123)

        val q = server.last!!.query
        assertFalse(q, q.contains("pid="))
        assertFalse(q, q.contains("opt="))
        assertTrue(q, q.contains("authorid=123"))
    }

    /** `anonymPid <= 0` 视同不传，不拼 `pid` / `opt`。 */
    @Test
    fun `anonymPid 小于等于零视同不传`() = runBlocking {
        server.respondJson(readFixture())
        api.readTopic(tid = 1, page = "1", anonymPid = 0)
        var q = server.last!!.query
        assertFalse(q, q.contains("pid="))
        assertFalse(q, q.contains("opt="))

        server.respondJson(readFixture())
        api.readTopic(tid = 1, page = "1", anonymPid = -1)
        q = server.last!!.query
        assertFalse(q, q.contains("pid="))
        assertFalse(q, q.contains("opt="))
    }

    /**
     * 楼层定位（§7）：`pidAnchor > 0` 时拼 `pid=<pid>&to=1`。`to=1` 是 302 定位——
     * 本层不跟随，调用方捕获 Redirect 拿到 page 后再按 page 正常读一次。
     */
    @Test
    fun `pidAnchor 带锚点时拼 pid 与 to=1`() = runBlocking {
        server.respondJson(readFixture())
        api.readTopic(tid = 48045991, page = "3", pidAnchor = 890503131)

        val q = server.last!!.query
        assertTrue(q, q.contains("tid=48045991"))
        assertTrue(q, q.contains("pid=890503131"))
        assertTrue(q, q.contains("to=1"))
    }

    /** 不传 `pidAnchor`：URL 不带 `pid` 与 `to=1`（既有正常列表形态）。 */
    @Test
    fun `不传 pidAnchor 时 query 不带 pid 与 to`() = runBlocking {
        server.respondJson(readFixture())
        api.readTopic(tid = 1, page = "1")

        val q = server.last!!.query
        assertFalse(q, q.contains("pid="))
        assertFalse(q, q.contains("to=1"))
    }

    /** `pidAnchor` 为 0 / 负数视同不传：不拼 `pid`、不拼 `to`。 */
    @Test
    fun `pidAnchor 小于等于零视同不传`() = runBlocking {
        server.respondJson(readFixture())
        api.readTopic(tid = 1, page = "1", pidAnchor = 0)
        var q = server.last!!.query
        assertFalse(q, q.contains("pid="))
        assertFalse(q, q.contains("to=1"))

        server.respondJson(readFixture())
        api.readTopic(tid = 1, page = "1", pidAnchor = -1)
        q = server.last!!.query
        assertFalse(q, q.contains("pid="))
        assertFalse(q, q.contains("to=1"))
    }

    /**
     * 筛选视图里 `lou` 不连续（隐藏/审核楼层整行不返回）：`posts` 按原顺序返回，
     * `totalRows` 取筛选视图 `__ROWS`，不是全帖数（这里 `__T.replies=226223`，兜底会得 226224）。
     */
    @Test
    fun `只看匿名视图 lou 跳号按原顺序返回 总数取 ROWS`() = runBlocking {
        val sample = """
            {"data":{
              "__T":{"tid":37938704,"fid":-7,"subject":"匿名楼跳号","author":"某匿名","authorid":-1,
                     "replies":226223,"locked":0,"recommend":0,"postdate":1700000000,
                     "lastpost":1700001000,"lastposter":"另一个匿名","digest":0},
              "__R":{
                "0":{"pid":890500001,"authorid":-1,"content":"匿名楼三","lou":3},
                "1":{"pid":890500007,"authorid":-2,"content":"匿名楼七","lou":7}
              },
              "__U":{"-1":{"uid":-1,"username":"#anony_aaa"},"-2":{"uid":-2,"username":"#anony_bbb"}},
              "__R__ROWS":19,"__R__ROWS_PAGE":20,"__ROWS":163,"__PAGE":1
            },"encode":"GBK","time":1700002000}
        """.trimIndent()
        server.respondJson(sample)

        val page = api.readTopic(tid = 37938704, anonymPid = 890503131)

        assertEquals(listOf(3, 7), page.posts.map { it.lou })
        assertEquals("匿名楼三", page.posts[0].content)
        assertEquals("匿名楼七", page.posts[1].content)
        assertEquals(163, page.totalRows)
    }

    @Test
    fun `lite 包裹响应 解出 T R U 三张表`() {
        val root = api.parseLitePayload(liteFixture())
        val data = root["data"] as? JsonObject ?: error("data 应为对象")
        assertTrue(data.containsKey("__T"))
        assertTrue(data.containsKey("__R"))
        assertTrue(data.containsKey("__U"))
    }

    @Test
    fun `lite 通道 custom_level 裸键字面量进 customLevels`() = runBlocking {
        server.respondJson(liteFixture())
        val page = api.readTopicLite(tid = 48045991, pid = 890503131, opt = 2)

        assertEquals(2, page.userMeta.customLevels.size)
        // customLevels 按 rank 降序，500 档在前
        assertEquals(500, page.userMeta.customLevels.first().rank)
        assertEquals("跑龙套", page.userMeta.customLevels.first().name)
        assertEquals("测试版面", page.forumName)
    }

    @Test
    fun `lite 缺少包裹前缀 按解析失败抛错`() {
        assertThrows(NgaApiException.ParseError::class.java) {
            api.parseLitePayload("""{"data":{"__T":{}},"time":1}""")
        }
    }

    @Test
    fun `lite 包裹后是数组或字符串 按解析失败抛错`() {
        assertThrows(NgaApiException.ParseError::class.java) {
            api.parseLitePayload("window.script_muti_get_var_store=[1,2,3]")
        }
        assertThrows(NgaApiException.ParseError::class.java) {
            api.parseLitePayload("window.script_muti_get_var_store=\"hello\"")
        }
    }

    @Test
    fun `lite 空响应 按解析失败抛错`() {
        assertThrows(NgaApiException.ParseError::class.java) { api.parseLitePayload("") }
        assertThrows(NgaApiException.ParseError::class.java) { api.parseLitePayload("   ") }
    }

    @Test
    fun `lite 请求 query 带 lite js 不传 output`() = runBlocking {
        server.respondJson(liteFixture())
        api.readTopicLite(tid = 48045991, pid = 890503131, opt = 2, page = "3")

        val q = server.last!!.query
        assertTrue(q, q.contains("lite=js"))
        assertTrue(q, q.contains("tid=48045991"))
        assertTrue(q, q.contains("pid=890503131"))
        assertTrue(q, q.contains("opt=2"))
        assertTrue(q, q.contains("page=3"))
        assertFalse(q, q.contains("__output"))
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
