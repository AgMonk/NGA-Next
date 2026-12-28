/*
 * UserApi 单测（`UserApi.md` #3/#5/#1 实测形态）：
 * UserDetail 核心字段语义（money 换算 / medal 拆分 / reputation 对象 / more_info 8|9 / userForum）、
 * oldname 两层数组、authorid 列表同构解析。
 */

package com.nga.webapi.api

import com.nga.webapi.core.FakeNgaServer
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.core.NgaClient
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

class UserApiTest {

    private lateinit var server: FakeNgaServer
    private lateinit var api: UserApi

    @Before
    fun setUp() {
        server = FakeNgaServer().start()
        api = UserApi(NgaClient(NgaClient.defaultClient(), server.baseUrl.toHttpUrl()))
    }

    @After
    fun tearDown() = server.stop()

    /** 实测字段形态：money 铜币、medal 逗号、reputation/buffs/more_info 数字键对象。
     *  `__output=11` 下 data 是**数组** `[{...}]`（§9.59 矩阵第一行），fixture 必须钉这个形态。 */
    private val infoFixture = """
        {"data":[{
          "uid":10000001,"username":"测试用户","bit":0,"verified":1,"memberid":39,
          "regdate":1500000000,"posts":1754,"money":82719,"rvrc":178,
          "medal":"423,260","avatar":"mon_202601/abc.png|.a/def.png","sign":"[b]签名[/b]",
          "ipLoc":"广西","usernameChanged":1,"newpm":1,
          "reputation":{"0":{"0":"午夜骷髅党","1":360}},
          "buffs":{"131":{"0":456,"1":131,"6":0,"9":"……咩~","4":1600000000,"5":1900000000}},
          "more_info":{"0":{"type":8,"data":2580},"1":{"type":9,"data":6}},
          "follow_num":12,"follow_by_num":34,
          "userForum":{"0":-10000004,"1":"示例版面"}
        }],"time":1700002000}
    """.trimIndent()

    /** 数字键对象形态（`__output=8`）；objectAt(0) 同样要吃得下（§9.59 第 1 条）。 */
    private val infoFixtureKeyed = """
        {"data":{"0":{
          "uid":10000001,"username":"测试用户","memberid":39
        }},"time":1700002000}
    """.trimIndent()

    @Test
    fun `info parses core fields and derived values`() = runBlocking {
        server.respondJson(infoFixture)

        val u = api.info(uid = 10000001)

        val req = server.last!!
        assertEquals("/nuke.php", req.path)
        assertTrue(req.query, req.query.contains("__lib=ucp"))
        assertTrue(req.query, req.query.contains("__act=get"))
        assertTrue(req.query, req.query.contains("uid=10000001"))
        assertTrue(req.query, req.query.contains("__output=11"))

        assertEquals("测试用户", u.username)
        assertEquals(1754, u.posts)
        // money：82719 铜 = 8 金 27 银 19 铜（官方 calc_money 口径）
        assertEquals(8, u.moneyGold)
        assertEquals(27, u.moneySilver)
        assertEquals(19, u.moneyCopper)
        // 威望×10
        assertEquals(17.8f, u.rvrc / 10f)
        // medal 逗号拆分
        assertEquals(listOf(423L, 260L), u.medalIds)
        // reputation 对象解析
        assertEquals(1, u.reputations.size)
        assertEquals("午夜骷髅党", u.reputations[0].name)
        assertEquals(360L, u.reputations[0].value)
        // more_info：type 8=总赞、9=年度礼物
        assertEquals(2580L, u.totalAgree)
        assertEquals(6L, u.totalGifts)
        // 个人版面（fid 可为负）
        assertEquals(-10000004L, u.personalForumFid)
        assertEquals("示例版面", u.personalForumName)
        assertEquals("广西", u.ipLoc)
        assertEquals(1, u.usernameChanged)
    }

    @Test
    fun `oldname unwraps two level array`() = runBlocking {
        server.respondJson("""{"data":[[{"time":1680179991,"username":"苗尚青"},{"time":1600000000,"username":"旧名"}]],"time":1}""")

        val names = api.oldNames(uid = 17601424)

        val req = server.last!!
        assertTrue(req.query, req.query.contains("__act=oldname"))
        assertTrue(req.body, req.body.contains("uid=17601424"))
        assertEquals(2, names.size)
        assertEquals("苗尚青", names[0].username)
        assertEquals(1680179991L, names[0].time)
    }

    @Test
    fun `oldname empty for never renamed`() = runBlocking {
        server.respondJson("""{"data":[[]],"time":1}""")
        assertTrue(api.oldNames(uid = 1).isEmpty())
    }

    @Test
    fun `userTopics parses authorid list`() = runBlocking {
        server.respondJson("""
            {"data":{"__ROWS":8,"__T":[
              {"tid":1,"fid":7,"subject":"用户主题","author":"测试用户","authorid":666120,"type":0,
               "replies":1,"postdate":1700000000,"lastpost":1700001000,"digest":0,"tpcurl":""}
            ],"__T__ROWS":1,"__F":{"name":"测试版面"}},"time":1}
        """.trimIndent())

        val page = api.userTopics(uid = 666120, page = 2)

        val req = server.last!!
        assertEquals("/thread.php", req.path)
        assertTrue(req.query, req.query.contains("authorid=666120"))
        assertTrue(req.query, req.query.contains("page=2"))
        assertTrue(req.query, !req.query.contains("searchpost"))

        assertEquals(1, page.items.size)
        assertEquals("用户主题", page.items[0].subject)
    }

    /** `authorid` 列表的真实形态：`__F` 与 `__CU` 都是空数组 `[]`（2026-12-14 真机主题 tab 崩点）。 */
    @Test
    fun `userTopics tolerates empty forum array`() = runBlocking {
        server.respondJson(
            """{"data":{"__ROWS":1,"__T":[
              {"tid":3,"fid":7,"subject":"主题","author":"测试用户乙","authorid":10000003,"type":0,
               "replies":0,"postdate":1700000000,"lastpost":1700000000,"digest":0,"tpcurl":""}
            ],"__T__ROWS_PAGE":35,"__F":[],"__CU":[]},"time":1}""",
        )

        val page = api.userTopics(uid = 10000003)

        assertEquals(1, page.items.size)
        assertNull(page.forumName)
        assertNull(page.currentUid)
        assertEquals(35, page.rowsPage)
    }

    @Test
    fun `userReplies adds searchpost`() = runBlocking {
        server.respondJson("""
            {"data":{"__ROWS":2,"__T":[
              {"tid":2,"fid":7,"subject":"回复过的主题","author":"别人","authorid":777,"type":0,
               "replies":5,"postdate":1700000000,"lastpost":1700001000,"digest":0,"tpcurl":""}
            ],"__T__ROWS":1,"__F":{"name":"测试版面"}},"time":1}
        """.trimIndent())

        val page = api.userReplies(uid = 666120)

        val req = server.last!!
        assertTrue(req.query, req.query.contains("searchpost=1"))
        assertTrue(req.query, req.query.contains("authorid=666120"))
        assertEquals(1, page.items.size)
    }

    /** 7.17 本版回复：`searchpost=1` 之外再带 `fid`，只查作者在当前版面内的回复。 */
    @Test
    fun `userReplies forum reply scopes fid`() = runBlocking {
        server.respondJson("""
            {"data":{"__ROWS":2,"__T":[
              {"tid":2,"fid":7,"subject":"本版回复过的主题","author":"别人","authorid":777,"type":0,
               "replies":5,"postdate":1700000000,"lastpost":1700001000,"digest":0,"tpcurl":""}
            ],"__T__ROWS":1,"__F":[],"__CU":[]},"time":1}
        """.trimIndent())

        val page = api.userReplies(uid = 666120, fid = 7L)

        val req = server.last!!
        assertEquals("/thread.php", req.path)
        assertTrue(req.query, req.query.contains("searchpost=1"))
        assertTrue(req.query, req.query.contains("authorid=666120"))
        assertTrue(req.query, req.query.contains("fid=7"))
        assertEquals(1, page.items.size)
        assertEquals("本版回复过的主题", page.items[0].subject)
    }

    /** NGA 正式版面大量是负 fid（大漩涡 -7 等），本版筛选不能按 `> 0` 丢掉。 */
    @Test
    fun `userReplies forum scope accepts negative fid`() = runBlocking {
        server.respondJson("""
            {"data":{"__ROWS":2,"__T":[
              {"tid":2,"fid":-7,"subject":"本版回复过的主题","author":"别人","authorid":777,"type":0,
               "replies":5,"postdate":1700000000,"lastpost":1700001000,"digest":0,"tpcurl":""}
            ],"__T__ROWS":1,"__F":[],"__CU":[]},"time":1}
        """.trimIndent())

        api.userReplies(uid = 666120, fid = -7L)

        val req = server.last!!
        assertTrue(req.query, req.query.contains("fid=-7"))
    }

    @Test
    fun `forum scope omits missing fid zero`() = runBlocking {
        server.respondJson("""
            {"data":{"__ROWS":2,"__T":[],"__T__ROWS":0,"__F":[],"__CU":[]},"time":1}
        """.trimIndent())

        api.userTopics(uid = 666120, fid = 0L)

        val req = server.last!!
        assertFalse(req.query, req.query.contains("fid="))
    }

    /** 全站回复：不传 `fid` 参数（旧口径，避免给检索请求白挂一个版面限定）。 */
    @Test
    fun `userReplies without forum omits fid`() = runBlocking {
        server.respondJson("""
            {"data":{"__ROWS":2,"__T":[
              {"tid":2,"fid":7,"subject":"回复过的主题","author":"别人","authorid":777,"type":0,
               "replies":5,"postdate":1700000000,"lastpost":1700001000,"digest":0,"tpcurl":""}
            ],"__T__ROWS":1,"__F":[],"__CU":[]},"time":1}
        """.trimIndent())

        api.userReplies(uid = 666120)

        val req = server.last!!
        assertFalse(req.query, req.query.contains("fid="))
    }

    /** 7.17 本版主题（复用同一检索口径）：主题检索带 `fid` 限定，不带 `searchpost`。 */
    @Test
    fun `userTopics forum topics scopes fid`() = runBlocking {
        server.respondJson("""
            {"data":{"__ROWS":8,"__T":[
              {"tid":1,"fid":7,"subject":"本版主题","author":"测试用户","authorid":666120,"type":0,
               "replies":1,"postdate":1700000000,"lastpost":1700001000,"digest":0,"tpcurl":""}
            ],"__T__ROWS":1,"__F":[],"__CU":[]},"time":1}
        """.trimIndent())

        val page = api.userTopics(uid = 666120, fid = 7L)

        val req = server.last!!
        assertEquals("/thread.php", req.path)
        assertTrue(req.query, req.query.contains("authorid=666120"))
        assertTrue(req.query, req.query.contains("fid=7"))
        assertFalse(req.query, req.query.contains("searchpost"))
        assertEquals(1, page.items.size)
    }

    /**
     * `__output=11` 真实形态：`data` 是**数组** `[{...}]`，不是数字键对象。
     * 2026-12-14 真机「用户中心 → 解析失败（ucp get data）」就是这个。
     */
    @Test
    fun `info accepts data as array`() = runBlocking {
        server.respondJson(
            """{"data":[{"uid":10000003,"username":"测试用户乙","gid":76,"group":"助手",
               "money":12345,"rvrc":4088,"medal":"362,234","sign":"签名",
               "ipLoc":"浙江","usernameChanged":0}],"time":1700002000}""",
        )

        val u = api.info(uid = 10000003)

        assertEquals(10000003, u.uid)
        assertEquals("测试用户乙", u.username)
        assertEquals("助手", u.group)
        assertEquals(1, u.moneyGold)
        assertEquals(23, u.moneySilver)
        assertEquals(45, u.moneyCopper)
        assertEquals(0, u.usernameChanged)
    }

    @Test
    fun `info parses keyed object form too`() = runBlocking {
        server.respondJson(infoFixtureKeyed)
        val u = api.info(uid = 10000001)
        assertEquals("测试用户", u.username)
        assertEquals(39L, u.memberid)
    }

    /**
     * 8.11 最近主题：`load_topic_by_uid` 的 `data` 是**数字键对象**（不是文档 §6 记的两层数组），
     * 且 `recommend` 是字符串 `"recommend"`、无作者名字段 → 逐字段取值，按 postdate 降序。
     */
    @Test
    fun `recent topics parses keyed object and sorts by postdate`() = runBlocking {
        server.respondJson(
            """{"data":{
               "0":{"tid":46398049,"fid":-10000004,"subject":"表情包图床","type":0,
                    "postdate":1773849595,"quote_from":0,"authorid":10000003,"recommend":"recommend"},
               "1":{"tid":46202242,"fid":335,"subject":"审核bot","type":8192,
                    "postdate":1770996097,"quote_from":12,"authorid":10000003,"recommend":null}
               },"time":1700003000}""",
        )

        val list = api.recentTopics(uid = 10000003)

        assertEquals(2, list.size)
        assertEquals(46398049L, list[0].tid)
        assertEquals(-10000004L, list[0].fid)
        assertEquals("表情包图床", list[0].subject)
        assertEquals(1773849595L, list[0].postdate)
        assertEquals("10000003", list[0].authorid)
        assertEquals(12L, list[1].quoteFrom)
        // 端点无作者名：author 留空让 UI 隐藏该列（不伪造 "UIDxxx" 展示）
        assertEquals("", list[0].displayAuthor)
        assertEquals("10000003", list[0].authorid)
    }

    @Test
    fun `recent topics accepts array-wrapped keyed object`() = runBlocking {
        // 形态 B：data 是数组，首个元素才是数字键对象，且键从 1 起（没有 0）
        server.respondJson(
            """{"data":[{"1":{"tid":47337793,"fid":666,"subject":"龙牙，找个公会","type":0,
                    "postdate":1786237596,"quote_from":0,"authorid":42812857,"recommend":"recommend"},
               "2":{"tid":47317569,"fid":510502,"subject":"LR宠物还能手动调大小吗","type":0,
                    "postdate":1786153839,"quote_from":0,"authorid":42812857,"recommend":"recommend"}}],
               "time":1700003000}""",
        )

        val list = api.recentTopics(uid = 42812857)

        assertEquals(2, list.size)
        assertEquals(47337793L, list[0].tid)
        assertEquals(666L, list[0].fid)
        assertEquals("龙牙，找个公会", list[0].subject)
    }

    @Test
    fun `recent topics tolerates empty data`() = runBlocking {
        server.respondJson("""{"data":[],"time":1700003000}""")
        assertTrue(api.recentTopics(uid = 10000003).isEmpty())
    }

    /**
     * 声望明细两种容器形态（`AccountApi.md` §12 实测 2026-12-15）：
     * `__output=8` 是数字键对象、`__output=11`（我们实际用的）是数组 of 三元组。
     * 只按对象解析会让 o11 读到空列表，所以两条都要钉住。
     */
    @Test
    fun `reputation parses array-of-triples from output 11`() {
        val u = Json { ignoreUnknownKeys = true; coerceInputValues = true }.decodeFromString(
            com.nga.webapi.model.UserDetail.serializer(),
            """
            {"uid":10000001,"username":"自己","reputation":[
              ["N币",269,"用于N币商店兑换,作货币使用"],
              ["格里芬G.K",240,"少女前线版面的声望"],
              ["少前2：追放",45]
            ]}
            """.trimIndent(),
        )
        assertEquals(3, u.reputations.size)
        assertEquals("N币", u.reputations[0].name)
        assertEquals(269L, u.reputations[0].value)
        assertEquals("用于N币商店兑换,作货币使用", u.reputations[0].description)
        assertEquals("少前2：追放", u.reputations[2].name)
        assertNull("没有第三段就是没有备注", u.reputations[2].description)
    }

    @Test
    fun `reputation parses object-of-objects from output 8`() {
        val u = Json { ignoreUnknownKeys = true; coerceInputValues = true }.decodeFromString(
            com.nga.webapi.model.UserDetail.serializer(),
            """{"uid":1,"username":"x","reputation":{"0":{"0":"少前2：追放","1":45,"2":"版面声望"}}}""",
        )
        assertEquals(1, u.reputations.size)
        assertEquals("少前2：追放", u.reputations[0].name)
        assertEquals(45L, u.reputations[0].value)
        assertEquals("版面声望", u.reputations[0].description)
    }

    @Test
    fun `reputation absent means empty list`() {
        // 他人 ucp get 根本不返回该键（同上文档 §12），这里必须退化成空列表而不是抛异常
        val u = Json { ignoreUnknownKeys = true; coerceInputValues = true }.decodeFromString(
            com.nga.webapi.model.UserDetail.serializer(),
            """{"uid":66040506,"username":"他人","rvrc":11}""",
        )
        assertTrue(u.reputations.isEmpty())
    }

    @Test
    fun `user detail deserializes minimal object`() {
        // 缺字段容错（老缓存/服务端裁剪场景）
        val u = Json { ignoreUnknownKeys = true; coerceInputValues = true }.decodeFromString(
            com.nga.webapi.model.UserDetail.serializer(),
            """{"uid":1,"username":"x"}""",
        )
        assertEquals(0, u.money)
        assertNull(u.totalAgree)
        assertTrue(u.reputations.isEmpty())
    }

    /**
     * 7.7 IP 属地：走 `func=ucp` 的 HTML 形态（`UserApi.md` §4 实测，不受 ucp get 限流）。
     * 页面里的 `__UCPUSER` 是裸对象，且签名可能带 `;` `}`，必须花括号配平后才能取出。
     */
    @Test
    fun `ipLocation 走 func=ucp HTML 形态并配平花括号`() = runBlocking {
        server.respond(
            """
            <html><head><script>
            var __UCPUSER ={"uid":666120,"username":"某用户","ipLoc":"北京","sign":"签名;带}括号"};
            var __OTHER ={"x":1};
            </script><body>...</body></html>
            """.trimIndent(),
        )

        assertEquals("北京", api.ipLocation(666120))

        val req = server.last!!
        assertEquals("/nuke.php", req.path)
        assertTrue(req.query, req.query.contains("func=ucp"))
        assertTrue(req.query, req.query.contains("uid=666120"))
        // 不补 __output：该形态靠 HTML 判断
        assertTrue(req.query, !req.query.contains("__output"))
    }

    /** 页面里没有 `__UCPUSER`（异常页/游客化）时回退 JSON 形态；限流兜底只放这里。 */
    @Test
    fun `ipLocation 缺 __UCPUSER 时回退 JSON 形态`() = runBlocking {
        server.respondBytesFn { exchange ->
            val query = exchange.requestURI.rawQuery.orEmpty()
            if (query.contains("func=ucp")) {
                "<html><body>没有目标对象</body></html>".toByteArray(com.nga.webapi.core.NgaCharset.GB18030) to
                    "text/html; charset=GBK"
            } else {
                infoFixture.toByteArray(Charsets.UTF_8) to "text/json; charset=UTF-8"
            }
        }

        assertEquals("广西", api.ipLocation(10000001))
        assertEquals(2, server.requests)
    }

    /** HTML 已正常解析出 `__UCPUSER` 但无 `ipLoc` = 该用户无属地；不能再去打一次 JSON `ucp get`。 */
    @Test
    fun `ipLocation 有 __UCPUSER 但无 ipLoc 时不再回退 JSON`() = runBlocking {
        server.respond(
            """<html><script>var __UCPUSER ={"uid":10000001,"username":"某用户"};</script></html>""",
        )

        assertNull(api.ipLocation(10000001))
        assertEquals(1, server.requests)
    }

    // ---------- 用户备注（§10–12，成功结构未确认，解析按容错口径钉住） ----------

    /** §10 数组形态：GET query 精确断言（不带 `__output`），rid 键兼容 `rid`/`id`、文本键兼容 `remark`/`content`。 */
    @Test
    fun `remarkGet parses array form and asserts query`() = runBlocking {
        server.respondJson(
            """
            {"data":[
              {"rid":101,"uid":666,"remark":"测试备注","pub":1,"time":1700000000},
              {"id":102,"uid":666,"content":"第二条备注"}
            ],"time":1}
            """.trimIndent(),
        )

        val list = api.remarkGet(uid = 666)

        val req = server.last!!
        assertEquals("/nuke.php", req.path)
        assertTrue(req.query, req.query.contains("__lib=user_remark"))
        assertTrue(req.query, req.query.contains("__act=get"))
        assertTrue(req.query, req.query.contains("raw=1"))
        assertTrue(req.query, req.query.contains("uid=666"))
        assertFalse(req.query, req.query.contains("__output"))

        assertEquals(2, list.size)
        assertEquals(101L, list[0].rid)
        assertEquals(666L, list[0].uid)
        assertEquals("测试备注", list[0].remark)
        assertTrue(list[0].pub)
        assertEquals(1700000000L, list[0].rawTime)
        assertEquals(102L, list[1].rid)
        assertEquals("第二条备注", list[1].remark)
        assertFalse(list[1].pub)
    }

    /** §10 数字键对象形态（`{"0":{…},"1":{…}}`）：键名不限制为数字，文本键兼容 `text`。 */
    @Test
    fun `remarkGet parses numeric-keyed object form`() = runBlocking {
        server.respondJson(
            """
            {"data":{
              "0":{"rid":201,"uid":777,"remark":"键对象备注","pub":0},
              "1":{"id":202,"uid":777,"text":"第二条"}
            },"time":1}
            """.trimIndent(),
        )

        val list = api.remarkGet(uid = 777)

        assertEquals(2, list.size)
        assertEquals(201L, list[0].rid)
        assertEquals("键对象备注", list[0].remark)
        assertFalse(list[0].pub)
        assertEquals(202L, list[1].rid)
        assertEquals("第二条", list[1].remark)
    }

    /** §10 空数组 / 空串 / HTML 字符串降级：空态返回空列表；整段字符串按一条 rid=0 不可删备注。 */
    @Test
    fun `remarkGet tolerates empty data and string payload`() = runBlocking {
        server.respondJson("""{"data":[],"time":1}""")
        assertTrue(api.remarkGet(uid = 1).isEmpty())

        server.respondJson("""{"data":"","time":1}""")
        assertTrue(api.remarkGet(uid = 1).isEmpty())

        server.respondJson("""{"data":"<p>HTML 备注文本</p>","time":1}""")
        val list = api.remarkGet(uid = 1)
        assertEquals(1, list.size)
        assertEquals(0L, list[0].rid)
        assertEquals(1L, list[0].uid)
        assertEquals("HTML 备注文本", list[0].remark)
    }

    /** §10 权限不够：抛 ApiError，detail 是可读文案（`error[0]="权限不够"`）。 */
    @Test
    fun `remarkGet permission denied throws readable ApiError`() = runBlocking {
        server.respondJson("""{"error":{"0":"权限不够"}}""")

        val e = runCatching { api.remarkGet(uid = 666) }.exceptionOrNull()
        assertTrue(e is NgaApiException.ApiError)
        val apiError = e as NgaApiException.ApiError
        assertEquals("权限不够", apiError.detail)
        assertTrue(e.message!!.isNotBlank())
    }

    /** §11 添加备注：form 字段 uid/remark/pub=1；中文与特殊字符按 UTF-8 编码后还原。 */
    @Test
    fun `remarkAdd posts form with pub 1 and utf-8 remark`() = runBlocking {
        server.respondJson("""{"data":["备注已添加"],"time":1}""")

        val msg = api.remarkAdd(uid = 666, remark = "备注&特殊字符=+ 空格", pub = true)

        val req = server.last!!
        assertEquals("POST", req.method)
        assertEquals("666", req.form["uid"])
        assertEquals("备注&特殊字符=+ 空格", req.form["remark"])
        assertEquals("1", req.form["pub"])
        assertEquals("备注已添加", msg)
    }

    /** §11 `pub=false`：表单 `pub` 传空串（JS `pub?1:''`），不传 `"0"`。 */
    @Test
    fun `remarkAdd pub false posts empty string`() = runBlocking {
        server.respondJson("""{"data":["操作成功"],"time":1}""")

        api.remarkAdd(uid = 666, remark = "匿名备注", pub = false)

        val req = server.last!!
        assertEquals("666", req.form["uid"])
        assertEquals("匿名备注", req.form["remark"])
        assertEquals("", req.form["pub"])
    }

    /** §11 回执缺 `data[0]`：不抛解析错，缺省「操作成功」。 */
    @Test
    fun `remarkAdd missing data zero falls back to success text`() = runBlocking {
        server.respondJson("""{"data":{},"time":1}""")
        assertEquals("操作成功", api.remarkAdd(uid = 666, remark = "备注"))
    }

    /** §12 删除备注：form 字段 uid/rid（JS 参数名 `id`，POST 字段 `rid`）。 */
    @Test
    fun `remarkDel posts form uid and rid`() = runBlocking {
        server.respondJson("""{"data":["备注已删除"],"time":1}""")

        val msg = api.remarkDel(uid = 666, rid = 101)

        val req = server.last!!
        assertEquals("POST", req.method)
        assertEquals("666", req.form["uid"])
        assertEquals("101", req.form["rid"])
        assertEquals("备注已删除", msg)
    }

    /** §12 删除遇权限不够：同样抛可读 ApiError。 */
    @Test
    fun `remarkDel permission denied throws readable ApiError`() = runBlocking {
        server.respondJson("""{"error":{"0":"权限不够"}}""")

        val e = runCatching { api.remarkDel(uid = 666, rid = 101) }.exceptionOrNull()
        assertTrue(e is NgaApiException.ApiError)
        assertEquals("权限不够", (e as NgaApiException.ApiError).detail)
    }

    // ---------- 8.15 用户信息 HTML 模式（`func=ucp` + `__UCPUSER`） ----------

    /**
     * HTML 模式：`GET /nuke.php?func=ucp&uid=<UID>`（不传 `__output`，GB18030 整包解码），
     * 从 `var __UCPUSER ={...};` 花括号配平抠出 JSON，字段口径与 `ucp get` 一致。
     */
    @Test
    fun `infoHtml parses __UCPUSER fields and asserts query`() = runBlocking {
        server.respond(
            """
            <html><head><script>
            var __UCPUSER ={"uid":666120,"username":"某用户","group":"学徒","memberid":39,
              "bit":0,"regdate":1500000000,"posts":1754,"money":82719,"rvrc":178,
              "medal":"423,260","avatar":"mon_202601/abc.png|.a/def.png","sign":"[b]签名[/b]",
              "ipLoc":"北京","usernameChanged":1,
              "reputation":{"0":{"0":"午夜骷髅党","1":360}}};
            var __OTHER ={"x":1};
            </script><body>...</body></html>
            """.trimIndent(),
        )

        val u = api.infoHtml(uid = 666120)

        val req = server.last!!
        assertEquals("/nuke.php", req.path)
        assertTrue(req.query, req.query.contains("func=ucp"))
        assertTrue(req.query, req.query.contains("uid=666120"))
        // 不补 __output：该形态靠 HTML 判断
        assertTrue(req.query, !req.query.contains("__output"))

        assertEquals(666120L, u.uid)
        assertEquals("某用户", u.username)
        assertEquals("学徒", u.group)
        assertEquals(39L, u.memberid)
        assertEquals(1500000000L, u.regdate)
        assertEquals(1754, u.posts)
        // money 铜币换算（与 JSON 主路径同一口径）
        assertEquals(8, u.moneyGold)
        assertEquals(27, u.moneySilver)
        assertEquals(19, u.moneyCopper)
        assertEquals(17.8f, u.rvrc / 10f)
        assertEquals(listOf(423L, 260L), u.medalIds)
        assertEquals("[b]签名[/b]", u.sign)
        assertEquals("北京", u.ipLoc)
        assertEquals(1, u.usernameChanged)
        assertEquals(1, u.reputations.size)
        assertEquals("午夜骷髅党", u.reputations[0].name)
        assertEquals(360L, u.reputations[0].value)
    }

    /** 签名里出现 `;` `}` 与转义引号：必须花括号配平，不能用 `.+;` 正则（§4 实测坑）。 */
    @Test
    fun `infoHtml tolerates sign with semicolon and brace`() = runBlocking {
        server.respond(
            """
            <html><head><script>
            var __UCPUSER ={"uid":65715782,"username":"括号用户","sign":"签名;带}括号\"引号\"",
              "ipLoc":"浙江省","reputation":{"0":{"0":"声望A","1":12}}};
            </script><body>...</body></html>
            """.trimIndent(),
        )

        val u = api.infoHtml(uid = 65715782)

        assertEquals(65715782L, u.uid)
        assertEquals("签名;带}括号\"引号\"", u.sign)
        assertEquals("浙江省", u.ipLoc)
        assertEquals(1, u.reputations.size)
        assertEquals("声望A", u.reputations[0].name)
    }

    /** 页面缺 `__UCPUSER`（异常页 / 游客化）：抛 ParseError，由上层回退。 */
    @Test
    fun `infoHtml missing __UCPUSER throws ParseError`() = runBlocking {
        server.respond("<html><body>没有目标对象（游客化/异常页）</body></html>")

        val e = runCatching { api.infoHtml(uid = 666120) }.exceptionOrNull()
        assertTrue(e is NgaApiException.ParseError)
        assertTrue(e!!.message!!.contains("__UCPUSER"))
    }

    /** 抠出的 JSON 不是对象 / 不可解析：ParseError，不静默返回空资料。 */
    @Test
    fun `infoHtml rejects malformed json`() = runBlocking {
        server.respond("var __UCPUSER ={oops not json;")

        val e = runCatching { api.infoHtml(uid = 666120) }.exceptionOrNull()
        assertTrue(e is NgaApiException.ParseError)
    }

    /** 载荷里 uid=0（用户不存在 / 匿名化占位）：与 JSON 主路径同口径抛 ParseError。 */
    @Test
    fun `infoHtml rejects uid zero in payload`() = runBlocking {
        server.respond("var __UCPUSER ={\"uid\":0,\"username\":\"UID666120\"};")

        val e = runCatching { api.infoHtml(uid = 666120) }.exceptionOrNull()
        assertTrue(e is NgaApiException.ParseError)
    }

    /** HTML 形态缺键（他人视角的 reputation / more_info 等）：走模型默认值，不抛解析错。 */
    @Test
    fun `infoHtml falls back to model defaults on missing keys`() = runBlocking {
        server.respond("var __UCPUSER ={\"uid\":777,\"username\":\"简版用户\",\"sign\":\"\"};")

        val u = api.infoHtml(uid = 777)

        assertEquals(777L, u.uid)
        assertEquals("简版用户", u.username)
        assertEquals(0, u.posts)
        assertEquals(0, u.money)
        assertTrue(u.reputations.isEmpty())
        assertTrue(u.medalIds.isEmpty())
        assertEquals("", u.ipLoc)
    }
}
