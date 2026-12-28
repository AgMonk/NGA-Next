/*
 * 15.6 `authYs4funGameInfo`（`UserApi.md` §13 / `ResourceApi.md` §9）单测：
 * 请求路径/query/表单字段、角色列表解析、错误信封 ApiError、缺字段容错。
 * 成功响应结构未实测，fixture 字段取自官方 JS 使用点（`bbscodeSpec.js:247-287`）。
 */

package com.nga.webapi.api

import com.nga.webapi.core.FakeNgaServer
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.core.NgaClient
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class GameInfoApiTest {

    private lateinit var server: FakeNgaServer
    private lateinit var api: UserApi

    @Before
    fun setUp() {
        server = FakeNgaServer().start()
        api = UserApi(NgaClient(NgaClient.defaultClient(), server.baseUrl.toHttpUrl()))
    }

    @After
    fun tearDown() = server.stop()

    /** 正常回包：角色列表数组 + JS 读取的玩家资料字段。 */
    private val okFixture = """
        {"data":[{
          "current_hero_info_list":[
            {"hero_id":101,"hero_avatar":"mon_hero/1.png","level":42},
            {"hero_id":202,"hero_avatar":"mon_hero/2.png","level":37}
          ],
          "user_avatar":"mon_202601/me.png",
          "nick_name":"测试指挥官",
          "current_level":120,
          "skzy_uid":"skzy_8899",
          "game_day_count":512,
          "current_achievement":88,
          "unknown_key":"keep-in-raw"
        }],"time":1700000000}
    """.trimIndent()

    @Test
    fun `authYs4funGameInfo posts query form and parses heroes`() = runBlocking {
        server.respondJson(okFixture)

        val info = api.authYs4funGameInfo(uid = 666120, key = "armory-key", gameId = 128)

        val req = server.last!!
        assertEquals("POST", req.method)
        assertEquals("/nuke.php", req.path)
        assertTrue(req.query, req.query.contains("__lib=auth_ys4fun"))
        assertTrue(req.query, req.query.contains("__act=get_game_info"))
        assertTrue(req.query, req.query.contains("__output=3"))
        assertEquals("666120", req.form["uid"])
        assertEquals("armory-key", req.form["key"])
        assertEquals("128", req.form["game_id"])

        assertEquals("测试指挥官", info.nickName)
        assertEquals("mon_202601/me.png", info.userAvatar)
        assertEquals(120L, info.currentLevel)
        assertEquals("skzy_8899", info.skzyUid)
        assertEquals(512L, info.gameDayCount)
        assertEquals(88L, info.currentAchievement)

        val heroes = info.heroes()
        assertEquals(2, heroes.size)
        assertEquals(101L, heroes[0].heroId)
        assertEquals("mon_hero/1.png", heroes[0].heroAvatar)
        assertEquals(42L, heroes[0].level)
        assertEquals(202L, heroes[1].heroId)
        assertEquals("mon_hero/2.png", heroes[1].heroAvatar)
        assertEquals(37L, heroes[1].level)
        // 原始对象保留，未知字段兜底
        assertTrue(info.raw != null)
    }

    /** 角色列表也可能是数字键对象（JS `for k in prof.current_hero_info_list` 形态）。 */
    @Test
    fun `authYs4funGameInfo accepts numeric-keyed hero object`() = runBlocking {
        server.respondJson(
            """
            {"data":[{
              "current_hero_info_list":{
                "0":{"hero_id":77,"hero_avatar":"mon_hero/77.png","level":15}
              },
              "nick_name":"键对象指挥官"
            }],"time":1}
            """.trimIndent(),
        )

        val info = api.authYs4funGameInfo(uid = 1, key = "k")

        val heroes = info.heroes()
        assertEquals(1, heroes.size)
        assertEquals(77L, heroes[0].heroId)
        assertEquals("mon_hero/77.png", heroes[0].heroAvatar)
        assertEquals(15L, heroes[0].level)
        assertEquals("键对象指挥官", info.nickName)
    }

    /** 错误信封（未登录 / 权限不够等）：抛 ApiError，detail 是可读文案。 */
    @Test
    fun `authYs4funGameInfo error envelope throws ApiError`() = runBlocking {
        server.respondJson("""{"error":{"0":"权限不够"}}""")

        val e = runCatching { api.authYs4funGameInfo(uid = 666120, key = "k") }.exceptionOrNull()
        assertTrue(e is NgaApiException.ApiError)
        assertEquals("权限不够", (e as NgaApiException.ApiError).detail)
        assertTrue(e.message!!.isNotBlank())
    }

    /** 缺 `data[0]`：不静默返回空资料，抛 ParseError。 */
    @Test
    fun `authYs4funGameInfo missing data zero throws ParseError`() = runBlocking {
        server.respondJson("""{"data":[],"time":1}""")

        val e = runCatching { api.authYs4funGameInfo(uid = 1, key = "k") }.exceptionOrNull()
        assertTrue(e is NgaApiException.ParseError)
    }

    /** 缺字段 / 多键：走模型默认值，不抛解析错；坏角色条目被忽略。 */
    @Test
    fun `authYs4funGameInfo tolerates missing fields and bad entries`() = runBlocking {
        server.respondJson(
            """
            {"data":[{
              "nick_name":"简版指挥官",
              "current_hero_info_list":[{"hero_id":1},{"oops":true},""]
            }],"time":1}
            """.trimIndent(),
        )

        val info = api.authYs4funGameInfo(uid = 1, key = "k")

        assertEquals("简版指挥官", info.nickName)
        assertEquals("", info.userAvatar)
        assertEquals(0L, info.currentLevel)
        assertEquals("", info.skzyUid)
        assertEquals(0L, info.gameDayCount)
        assertEquals(0L, info.currentAchievement)
        val heroes = info.heroes()
        assertEquals(1, heroes.size)
        assertEquals(1L, heroes[0].heroId)
        assertEquals("", heroes[0].heroAvatar)
        assertEquals(0L, heroes[0].level)
    }
}
