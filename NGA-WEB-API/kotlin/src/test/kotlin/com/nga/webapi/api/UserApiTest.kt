/*
 * UserApi 单测（`UserApi.md` #3/#5/#1 实测形态）：
 * UserDetail 核心字段语义（money 换算 / medal 拆分 / reputation 对象 / more_info 8|9 / userForum）、
 * oldname 两层数组、authorid 列表同构解析。
 */

package com.nga.webapi.api

import com.nga.webapi.core.FakeNgaServer
import com.nga.webapi.core.NgaClient
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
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
          "uid":39841854,"username":"测试用户","bit":0,"verified":1,"memberid":39,
          "regdate":1500000000,"posts":1754,"money":82719,"rvrc":178,
          "medal":"423,260","avatar":"mon_202601/abc.png|.a/def.png","sign":"[b]签名[/b]",
          "ipLoc":"广西","usernameChanged":1,"newpm":1,
          "reputation":{"0":{"0":"午夜骷髅党","1":360}},
          "buffs":{"131":{"0":456,"1":131,"6":0,"9":"……咩~","4":1600000000,"5":1900000000}},
          "more_info":{"0":{"type":8,"data":2580},"1":{"type":9,"data":6}},
          "follow_num":12,"follow_by_num":34,
          "userForum":{"0":-993945,"1":"松下村塾"}
        }],"time":1700002000}
    """.trimIndent()

    /** 数字键对象形态（`__output=8`）；objectAt(0) 同样要吃得下（§9.59 第 1 条）。 */
    private val infoFixtureKeyed = """
        {"data":{"0":{
          "uid":39841854,"username":"测试用户","memberid":39
        }},"time":1700002000}
    """.trimIndent()

    @Test
    fun `info parses core fields and derived values`() = runBlocking {
        server.respondJson(infoFixture)

        val u = api.info(uid = 39841854)

        val req = server.last!!
        assertEquals("/nuke.php", req.path)
        assertTrue(req.query, req.query.contains("__lib=ucp"))
        assertTrue(req.query, req.query.contains("__act=get"))
        assertTrue(req.query, req.query.contains("uid=39841854"))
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
        assertEquals(-993945L, u.personalForumFid)
        assertEquals("松下村塾", u.personalForumName)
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
              {"tid":3,"fid":7,"subject":"主题","author":"银之石","authorid":25020670,"type":0,
               "replies":0,"postdate":1700000000,"lastpost":1700000000,"digest":0,"tpcurl":""}
            ],"__T__ROWS_PAGE":35,"__F":[],"__CU":[]},"time":1}""",
        )

        val page = api.userTopics(uid = 25020670)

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

    /**
     * `__output=11` 真实形态：`data` 是**数组** `[{...}]`，不是数字键对象。
     * 2026-12-14 真机「用户中心 → 解析失败（ucp get data）」就是这个。
     */
    @Test
    fun `info accepts data as array`() = runBlocking {
        server.respondJson(
            """{"data":[{"uid":25020670,"username":"银之石","gid":76,"group":"助手",
               "money":12345,"rvrc":4088,"medal":"362,234","sign":"签名",
               "ipLoc":"浙江","usernameChanged":0}],"time":1700002000}""",
        )

        val u = api.info(uid = 25020670)

        assertEquals(25020670, u.uid)
        assertEquals("银之石", u.username)
        assertEquals("助手", u.group)
        assertEquals(1, u.moneyGold)
        assertEquals(23, u.moneySilver)
        assertEquals(45, u.moneyCopper)
        assertEquals(0, u.usernameChanged)
    }

    @Test
    fun `info parses keyed object form too`() = runBlocking {
        server.respondJson(infoFixtureKeyed)
        val u = api.info(uid = 39841854)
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
               "0":{"tid":46398049,"fid":-993945,"subject":"表情包图床","type":0,
                    "postdate":1773849595,"quote_from":0,"authorid":25020670,"recommend":"recommend"},
               "1":{"tid":46202242,"fid":335,"subject":"审核bot","type":8192,
                    "postdate":1770996097,"quote_from":12,"authorid":25020670,"recommend":null}
               },"time":1700003000}""",
        )

        val list = api.recentTopics(uid = 25020670)

        assertEquals(2, list.size)
        assertEquals(46398049L, list[0].tid)
        assertEquals(-993945L, list[0].fid)
        assertEquals("表情包图床", list[0].subject)
        assertEquals(1773849595L, list[0].postdate)
        assertEquals("25020670", list[0].authorid)
        assertEquals(12L, list[1].quoteFrom)
        // 端点无作者名：author 留空让 UI 隐藏该列（不伪造 "UIDxxx" 展示）
        assertEquals("", list[0].displayAuthor)
        assertEquals("25020670", list[0].authorid)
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
        assertTrue(api.recentTopics(uid = 25020670).isEmpty())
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
            {"uid":39841854,"username":"自己","reputation":[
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

        assertEquals("广西", api.ipLocation(39841854))
        assertEquals(2, server.requests)
    }
}
