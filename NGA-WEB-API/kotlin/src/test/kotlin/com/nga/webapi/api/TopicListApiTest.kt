package com.nga.webapi.api

import com.nga.webapi.core.FakeNgaServer
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.core.NgaClient
import com.nga.webapi.model.TopicMisc
import com.nga.webapi.model.TopicSummary
import com.nga.webapi.model.privilegePageOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    /**
     * `__F.sub_forums` 数组形态（`__output=11`）：`[id, name, "", mirrorId, bit]`，
     * 顺序保持服务端给的顺序；缺字段 / 非法行（id 解不出）整行跳过，不抛异常。
     */
    @Test
    fun `sub_forums 数组形态按位序解析 非法行跳过`() = runBlocking {
        server.respondJson(
            """{"data":{"__ROWS":0,"__T":[],"__F":{"name":"测试版面","sub_forums":[
            [510567,"综合讨论","",0,0],
            [47206901,"[股市]技术分析","",510567,16],
            ["bad","无 id 行","",0,0]
        ]}}}""".trimIndent(),
        )

        val page = api.forumList(fid = 7)

        assertEquals(2, page.subForums.size)
        assertEquals(510567L, page.subForums[0].id)
        assertEquals("综合讨论", page.subForums[0].name)
        assertEquals(0L, page.subForums[0].mirrorId)
        assertEquals(0, page.subForums[0].bit)
        assertFalse(page.subForums[0].isCollection)

        assertEquals(47206901L, page.subForums[1].id)
        assertEquals("[股市]技术分析", page.subForums[1].name)
        assertEquals(510567L, page.subForums[1].mirrorId)
        assertEquals(16, page.subForums[1].bit)
        assertTrue(page.subForums[1].isCollection)
    }

    /**
     * `__F.sub_forums` 数字键对象形态（`__output=8`）：
     * `{"0":id,"1":name,"2":"","3":mirrorId,"4":bit}`，与数组形态同口径归一。
     */
    @Test
    fun `sub_forums 数字键对象形态也能解析`() = runBlocking {
        server.respondJson(
            """{"data":{"__ROWS":0,"__T":[],"__F":{"name":"测试版面","sub_forums":{
            "0":{"0":510567,"1":"综合讨论","2":"","3":0,"4":0},
            "1":{"0":47206901,"1":"[股市]技术分析","2":"","3":510567,"4":16}
        }}}}""".trimIndent(),
        )

        val page = api.forumList(fid = 7)

        assertEquals(2, page.subForums.size)
        assertEquals(510567L, page.subForums[0].id)
        assertEquals("综合讨论", page.subForums[0].name)
        assertEquals(47206901L, page.subForums[1].id)
        assertTrue(page.subForums[1].isCollection)
    }

    @Test
    fun `sub_forums 缺失时为空列表且不崩`() = runBlocking {
        server.respondJson(fixture())
        val page = api.forumList(fid = -7)
        assertTrue(page.subForums.isEmpty())
    }

    /**
     * 合集视图面包屑（§4.2）：`__F.fid`/`__F.name` 是**父版面**，合集名在
     * `__F.set_topic_subject`；坑——不能拿 `__F.name` 当合集名。
     */
    @Test
    fun `合集视图 父版面取 __F 的 fid 与 name 合集名取 set_topic_subject`() = runBlocking {
        server.respondJson(
            """{"data":{"__ROWS":0,"__T":[],"__F":{
            "fid":541,"name":"游戏专版/合集","set_topic_subject":"独立游戏","set_topic_tid":35925536
        }}}""".trimIndent(),
        )

        val page = api.collectionList(stid = 35925536)

        assertEquals(541L, page.forumFid)
        assertEquals("游戏专版/合集", page.forumName)
        assertEquals("独立游戏", page.collectionName)
    }

    /**
     * 普通版面视图：`set_topic_subject` 缺失、或等于版面名时，都不当成合集（§4.2 客户端要点）。
     */
    @Test
    fun `普通版面视图 set_topic_subject 缺失或等于版面名 不当合集`() = runBlocking {
        server.respondJson(
            """{"data":{"__ROWS":0,"__T":[],"__F":{"name":"网事杂谈"}}}""".trimIndent(),
        )
        assertNull(api.forumList(fid = 114).collectionName)

        server.respondJson(
            """{"data":{"__ROWS":0,"__T":[],"__F":{"name":"网事杂谈","set_topic_subject":"网事杂谈"}}}""".trimIndent(),
        )
        assertNull(api.forumList(fid = 114).collectionName)
    }

    /**
     * 权限页（§7）：`GET /nuke.php?__lib=view_privilege&__act=view&fid=<fid>&__output=11&__inchst=UTF8`，
     * `data` 是 HTML 字符串数组；分段标题是 `h4.til`，链接标签剥掉、`<br>` 转换行。
     */
    @Test
    fun `viewPrivilege data 为 HTML 字符串数组时解析分段`() = runBlocking {
        server.respondJson(
            """{"data":["<h4 class=til>版面层级</h4><a href='/nuke.php?func=ucp&uid=553117'>月弧</a><br>副版主","<h4 class=til>满足以下条件可以访问</h4>登录用户"],"time":1700002000}""",
        )

        val page = api.viewPrivilege(fid = 7)

        val req = server.last!!
        assertEquals("/nuke.php", req.path)
        assertTrue(req.query, req.query.contains("fid=7"))
        assertTrue(req.query, req.query.contains("__lib=view_privilege"))
        assertTrue(req.query, req.query.contains("__act=view"))
        assertTrue(req.query, req.query.contains("__output=11"))
        assertTrue(req.query, req.query.contains("__inchst=UTF8"))

        assertFalse(page.isEmpty)
        assertEquals(listOf("版面层级", "满足以下条件可以访问"), page.sections.map { it.title })
        assertTrue(page.sections[0].body.contains("月弧"))
        assertFalse("链接标签应剥掉", page.sections[0].body.contains("<a"))
        assertTrue(page.sections[0].body.contains("\n"))
        assertTrue(page.sections[1].body.contains("登录用户"))
    }

    @Test
    fun `viewPrivilege data 为单字符串形态也能解析`() = runBlocking {
        server.respondJson("""{"data":"<h4 class=til>版面层级</h4>公开版面"}""")

        val page = api.viewPrivilege(fid = 7)

        assertEquals(1, page.sections.size)
        assertEquals("版面层级", page.sections[0].title)
        assertTrue(page.sections[0].body.contains("公开版面"))
    }

    @Test
    fun `viewPrivilege data 缺失时返回空页不抛`() = runBlocking {
        server.respondJson("""{"time":1700002000}""")

        val page = api.viewPrivilege(fid = 7)

        assertTrue(page.isEmpty)
        assertTrue(page.sections.isEmpty())
    }

    /**
     * `privilegePageOf` 纯函数：按 `h4` 分段、去标签、`<br>`→换行、实体两遍解码。
     * 样本形状照实测（§7）：`h4.til` 标题 + 版主链接 + 条件说明。
     */
    @Test
    fun `privilegePageOf 按 h4 分段 去标签 br 换行 实体两遍解码`() {
        val html = listOf(
            "<h4 class=til>版面层级</h4>上级：<a href='/nuke.php?func=ucp&uid=1'>版主</a><br>副版主",
            "<h4 class=til>可以发布主题</h4>标题含 &amp;lt;脚本&amp;gt; 与 &amp;#39;引号",
        )

        val page = privilegePageOf(html)

        assertEquals(2, page.sections.size)
        assertEquals("版面层级", page.sections[0].title)
        assertTrue(page.sections[0].body.contains("版主"))
        assertTrue("br 应转成换行", page.sections[0].body.contains("\n"))
        assertFalse(page.sections[0].body.contains("<a"))

        // 两遍解码：&amp;lt; → &lt; → <；&amp;#39; → &#39; → '
        assertTrue(page.sections[1].body.contains("<脚本>"))
        assertTrue(page.sections[1].body.contains("'引号"))
    }

    @Test
    fun `privilegePageOf 没有 h4 时整段作为一节 标题版面权限`() {
        val page = privilegePageOf(listOf("纯文本权限说明<br>第二行"))

        assertEquals(1, page.sections.size)
        assertEquals("版面权限", page.sections[0].title)
        assertTrue(page.sections[0].body.contains("纯文本权限说明"))
        assertTrue(page.sections[0].body.contains("\n"))
    }

    @Test
    fun `privilegePageOf 空片段列表返回空页`() {
        assertTrue(privilegePageOf(emptyList()).isEmpty)
    }

    /**
     * 版头主题（`__F.topped_topic`，TopicListApi.md §4.4）：列表接口只给 tid、不给标题正文，
     * 标题/主楼要再发一次 `read.php?tid=<它>`；属版面级配置，翻页不变。
     */
    @Test
    fun `topped_topic 解析为版头 tid`() = runBlocking {
        server.respondJson(
            """{"data":{"__ROWS":0,"__T":[],"__F":{"name":"网事杂谈","topped_topic":3593852}}}""",
        )
        val page = api.forumList(fid = -7)
        assertEquals(3593852L, page.forumHeaderTid)
    }

    /** `topped_topic` 为 0 / 缺失 / 非数字一律归一为 null，不抛异常。 */
    @Test
    fun `topped_topic 为 0 缺失或非数字 归一为 null`() = runBlocking {
        server.respondJson(
            """{"data":{"__ROWS":0,"__T":[],"__F":{"name":"网事杂谈","topped_topic":0}}}""",
        )
        assertNull(api.forumList(fid = -7).forumHeaderTid)

        server.respondJson(
            """{"data":{"__ROWS":0,"__T":[],"__F":{"name":"网事杂谈"}}}""",
        )
        assertNull(api.forumList(fid = -7).forumHeaderTid)

        server.respondJson(
            """{"data":{"__ROWS":0,"__T":[],"__F":{"name":"网事杂谈","topped_topic":"abc"}}}""",
        )
        assertNull(api.forumList(fid = -7).forumHeaderTid)
    }

    /**
     * TopicListApi.md 2026-12-16 实测：`thread.php?__output=8` 的 tid=48112659 行 `author`
     * 偶发为数字 `2318020`。行内文本字段（`subject` / `author` / `lastposter`）非字符串时
     * 也须按字符串读取，不能丢行或中断整张列表。
     */
    @Test
    fun `行内文本字段偶发数字时按字符串解析且不丢行`() = runBlocking {
        server.respondJson(
            """{"data":{"__ROWS":1,"__T":[{"tid":48112659,"fid":-195362,"subject":48112659,"author":2318020,"authorid":2318020,"lastposter":2318020,"replies":1,"postdate":1700000000,"lastpost":1700000100}],"__F":{"name":"测试版面"}}}""",
        )
        val page = api.forumList(fid = -195362)
        assertEquals(1, page.items.size)
        val row = page.items.single()
        assertEquals(48112659L, row.tid)
        assertEquals("48112659", row.subject)
        assertEquals("2318020", row.author)
        assertEquals("2318020", row.lastposter)
        assertEquals(2318020L, row.authorUid)
    }

    /** 合集子主题行 `subject` 为布尔 `false`：归一成空串，展示标题回退 `parent[2]` 合集名。 */
    @Test
    fun `合集子主题行 subject 为布尔 false 时回退 parent 合集名`() = runBlocking {
        server.respondJson(
            """{"data":{"__ROWS":1,"__T":[{"tid":48073300,"fid":-7,"subject":false,"author":"某人","authorid":123,"lastposter":"别人","replies":2,"parent":{"0":510567,"2":"[股市]技术分析"}}],"__F":{"name":"测试版面"}}}""",
        )
        val row = api.forumList(fid = -7).items.single()
        assertEquals("", row.subject)
        assertEquals("[股市]技术分析", row.parentName)
        assertEquals("[股市]技术分析", row.displaySubject)
    }

    /** `FlexibleTextSerializer` 不依赖 lenient：严格 Json 下也能吃数字 / 布尔 false，并保留字符串 `"false"`。 */
    @Test
    fun `非 lenient 解码也兼容数字与布尔 false 文本字段`() {
        val strict = Json { ignoreUnknownKeys = true; coerceInputValues = true }
        val row = strict.decodeFromString(
            TopicSummary.serializer(),
            """{"tid":1,"fid":2,"subject":false,"author":2318020,"authorid":2318020,"lastposter":123,"parent":{"0":5,"2":"合集名"}}""",
        )
        assertEquals("", row.subject)
        assertEquals("合集名", row.displaySubject)
        assertEquals("2318020", row.author)
        assertEquals("123", row.lastposter)

        // 真正加引号的字符串 "false" 仍是合法标题，不能被当成占位吞掉
        val quoted = strict.decodeFromString(
            TopicSummary.serializer(),
            """{"tid":2,"fid":2,"subject":"false"}""",
        )
        assertEquals("false", quoted.subject)
        assertEquals("false", quoted.displaySubject)
    }
}
