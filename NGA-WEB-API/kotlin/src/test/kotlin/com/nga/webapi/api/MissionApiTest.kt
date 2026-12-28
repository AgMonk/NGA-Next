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

/**
 * 任务接口契约测试（`MissionApi.md` §1/§2/§5）。
 *
 * 两个必须钉住的点：
 * 1. **形态**：`data` 是数组套数组（不是数字键对象），空列表是 `[]`；
 * 2. **完成判定**：成功时 `data[0]` 是 `{"30":0}`（不是 Kotlin 参考实现等的 `"7"`），
 *    真值在 `data[1][1][mid].raw_stat[6]`。
 */
class MissionApiTest {

    private lateinit var server: FakeNgaServer
    private lateinit var api: MissionApi

    @Before
    fun setUp() {
        server = FakeNgaServer().start()
        api = MissionApi(
            NgaClient(client = NgaClient.defaultClient(), baseUrl = server.baseUrl.toHttpUrl()),
        )
    }

    @After
    fun tearDown() = server.stop()

    /** `id=30 每日签到得N币` 的实测键位（`MissionApi.md` §1）。 */
    private fun missionJson(done: Int = 0, lastCount: Long = 0L): String = """
        {"id":30,"name":"每日签到得N币","info":"","detail":"",
         "stat":"目前已经连续签到1天(任务计数)\n共计签到3天(任务计数)\n\n",
         "raw_detail":{"1":30,"4":259,"5":1,"6":1,"9":"每日签到得N币","10":"",
                       "11":1861977599,"12":432,"15":1,"20":0,"22":1547049600},
         "raw_stat":{"1":1,"2":3,"3":1796882789,"4":$lastCount,"6":$done,"7":1796832000}}
    """.trimIndent()

    @Test
    fun `任务列表 解析数组套数组并给出可做判定`() = runBlocking {
        server.respondJson("""{"data":[[${missionJson()}]],"time":1796882789}""")

        val missions = api.list()

        val req = server.last!!
        assertEquals("GET", req.method)
        assertEquals("/nuke.php", req.path)
        assertTrue(req.query, req.query.contains("__lib=mission"))
        assertTrue(req.query, req.query.contains("__act=get"))
        assertTrue(req.query, req.query.contains("__output=11"))
        assertTrue(req.query, req.query.contains("available=1"))
        assertTrue(req.query, req.query.contains("event=1"))
        assertTrue(req.query, req.query.contains("type=1"))

        assertEquals(1, missions.size)
        val m = missions.single()
        assertEquals(30L, m.id)
        assertEquals("每日签到得N币", m.name)
        assertEquals(1, m.event)
        assertEquals(1, m.cooldownDays)
        assertEquals(1861977599L, m.endTime)
        assertEquals(1, m.continued)
        assertEquals(3, m.total)
        assertFalse("raw_stat[6]=0 表示本周期未完成", m.doneThisCycle)
        assertTrue("未完成的任务应可操作", m.actionable)
        assertTrue(m.stat.startsWith("目前已经连续签到1天"))
    }

    @Test
    fun `任务列表 已完成的任务不再可操作`() = runBlocking {
        server.respondJson("""{"data":[[${missionJson(done = 1, lastCount = 1796882789)}]],"time":1}""")
        val m = api.list().single()
        assertTrue(m.doneThisCycle)
        assertFalse(m.actionable)
    }

    @Test
    fun `任务列表 没有可做任务时是空数组`() = runBlocking {
        server.respondJson("""{"data":[],"time":1796882789}""")
        assertTrue(api.list().isEmpty())
    }

    @Test
    fun `任务列表 兼容早期数字键对象形态`() = runBlocking {
        // __output=8 形态：data 是 {"0":{}}；空对象不是任务，别当成一条 id=0 的任务
        server.respondJson("""{"data":{"0":{}},"time":1}""")
        assertTrue(api.list().isEmpty())
    }

    @Test
    fun `任务列表 缺 raw_stat 时不做可做判定`() = runBlocking {
        server.respondJson("""{"data":[[{"id":7,"name":"看视频","raw_detail":{"6":4}}]],"time":1}""")
        val m = api.list(event = 4, type = 1).single()
        assertEquals(4, m.event)
        assertFalse("没有进度字段就不给按钮，避免点了必失败", m.actionable)
    }

    @Test
    fun `完成任务 以 raw_stat 判定完成并透出服务端奖励文案`() = runBlocking {
        // 真实成功形态：data[0] 是 {"30":0}，奖励文案在 data[1][2]["30"]
        server.respondJson(
            """{"data":[{"30":0},
                        [{}, {"30":${missionJson(done = 1, lastCount = 1796882789)}},
                         {"30":"获得声望 N币(61) 1, "}, {}],
                        null],
                "time":1796882789}""".trimIndent(),
        )

        val result = api.check(mid = 30)

        val req = server.last!!
        assertEquals("POST", req.method)
        assertTrue(req.query, req.query.contains("__act=checkin_count_add"))
        assertTrue(req.query, req.query.contains("mid=30"))
        assertTrue(req.query, req.query.contains("__output=11"))
        assertEquals("空表单也必须带 Content-Length，否则 nginx 411", 0, req.body.length)

        assertTrue(result.completed)
        assertEquals("获得声望 N币(61) 1, ", result.message)
        assertEquals(30L, result.mission!!.id)
        assertTrue(result.mission!!.doneThisCycle)
    }

    @Test
    fun `完成任务 任务体缺失时用文案兜底判完成`() = runBlocking {
        server.respondJson("""{"data":[{"30":0},[{}, {}, {"30":"操作成功"}, {}],null],"time":1}""")
        val result = api.check(mid = 30)
        assertTrue(result.completed)
        assertEquals("操作成功", result.message)
        assertEquals(null, result.mission)
    }

    @Test
    fun `完成任务 业务错误抛 ApiError`() = runBlocking {
        server.respondJson("""{"error":{"code":2048,"message":"条件不满足"},"time":1}""")
        var thrown: NgaApiException.ApiError? = null
        try {
            api.check(mid = 30)
        } catch (e: NgaApiException.ApiError) {
            thrown = e
        }
        assertTrue(thrown != null)
        assertEquals("条件不满足", thrown!!.detail)
    }
}
