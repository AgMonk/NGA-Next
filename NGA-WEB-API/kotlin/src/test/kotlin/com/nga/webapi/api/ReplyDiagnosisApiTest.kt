/*
 * ReplyDiagnosisApi 单测（5.21）：
 * - 纯解析函数（parseReason / privilegeFidOf / isIgnoredCode）不打网络，直接覆盖；
 * - 本地假服务端只覆盖请求形态与 prepare 成功/失败、过滤、归属解析的接线。
 * 权威参考 `NGA-WEB-VITE/src/api/replyDiagnosis.ts`。
 */

package com.nga.webapi.api

import com.nga.webapi.core.FakeNgaServer
import com.nga.webapi.core.NgaClient
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ReplyDiagnosisApiTest {

    // ---- 纯函数：parseReason / privilegeFidOf / isIgnoredCode ----

    @Test
    fun `数组形态错误 码号与文案分离`() {
        val reason = ReplyDiagnosisApi.parseReason(
            head = "58:此回复被锁定",
            extra = "<br/><a href=\"view_privilege&__act=view&id=123\">查看权限</a>",
        )
        assertEquals(58, reason.code)
        assertEquals("此回复被锁定", reason.message)
        assertEquals(123L, reason.privilegeFid)
    }

    @Test
    fun `对象形态错误 数字键对象首行`() {
        val reason = ReplyDiagnosisApi.parseReason(
            head = "23:只有作者或版主可以修改内容",
            extra = null,
        )
        assertEquals(23, reason.code)
        assertEquals("只有作者或版主可以修改内容", reason.message)
        assertNull(reason.privilegeFid)
    }

    @Test
    fun `无 code 只有文案 原样保留`() {
        val reason = ReplyDiagnosisApi.parseReason(head = "权限不够", extra = null)
        assertNull(reason.code)
        assertEquals("权限不够", reason.message)
    }

    @Test
    fun `文案空回退 错误码兜底`() {
        val reason = ReplyDiagnosisApi.parseReason(head = "58:", extra = null)
        assertEquals(58, reason.code)
        assertEquals("服务端错误码 58", reason.message)
    }

    @Test
    fun `权限版面命中 支持负号 id`() {
        assertEquals(-7L, ReplyDiagnosisApi.privilegeFidOf("view_privilege&__act=view&id=-7"))
    }

    @Test
    fun `权限版面不命中 返回空`() {
        assertNull(ReplyDiagnosisApi.privilegeFidOf("这里没有权限链接"))
    }

    @Test
    fun `忽略码 冷却与未登录被过滤`() {
        assertTrue(ReplyDiagnosisApi.isIgnoredCode(39))
        assertTrue(ReplyDiagnosisApi.isIgnoredCode(2048))
        assertTrue(ReplyDiagnosisApi.isIgnoredCode(1))
        assertFalse(ReplyDiagnosisApi.isIgnoredCode(58))
        assertFalse(ReplyDiagnosisApi.isIgnoredCode(23))
        assertFalse(ReplyDiagnosisApi.isIgnoredCode(null))
    }

    // ---- 本地假服务端：请求形态与接线 ----

    private lateinit var server: FakeNgaServer
    private lateinit var api: ReplyDiagnosisApi

    @Before
    fun setUp() {
        server = FakeNgaServer().start()
        api = ReplyDiagnosisApi(NgaClient(NgaClient.defaultClient(), server.baseUrl.toHttpUrl()))
    }

    @After
    fun tearDown() = server.stop()

    private fun prepareOkFixture() = """
        {"data":{"action":"reply","pid":890141583,"fid":-10000004,"tid":47523310,
          "cost_info":"","warning":"","content":"","__CU":{}},"encode":"gbk","time":1700002000}
    """.trimIndent()

    @Test
    fun `prepare 成功视为可见 返回空`() = runBlocking {
        server.respond(prepareOkFixture())

        val reason = api.diagnose(pid = 890141583, tid = 47523310, fid = -10000004)

        assertNull(reason)
        val req = server.last!!
        assertEquals("/post.php", req.path)
        // action/fid/tid/pid 放 body；prepare 不带 step（step=2 会被当成提交）
        assertTrue(req.body, req.body.contains("action=reply"))
        assertTrue(req.body, req.body.contains("fid=-10000004"))
        assertTrue(req.body, req.body.contains("tid=47523310"))
        assertTrue(req.body, req.body.contains("pid=890141583"))
        assertFalse(req.body, req.body.contains("step=2"))
    }

    @Test
    fun `prepare 失败 提取锁定原因`() = runBlocking {
        server.respond(
            """{"error":{"code":58,"message":"此回复被锁定"},"data":{},"time":1}""",
        )

        val reason = api.diagnose(pid = 890141583, tid = 47523310, fid = -10000004)

        assertEquals(58, reason!!.code)
        assertEquals("此回复被锁定", reason.message)
    }

    @Test
    fun `explain 冷却码过滤为结论空`() = runBlocking {
        server.respond(
            """{"error":{"code":39,"message":"你在30秒后方可发言"},"data":{},"time":1}""",
        )

        val reason = api.explain(pid = 890141583, tid = 47523310, fid = -10000004)

        assertNull(reason)
    }

    @Test
    fun `explain 实际数字键错误形态 解析审核中原因`() = runBlocking {
        server.respond(
            """{"error":{"0":"59:此回复正等待审核","1":"<br/><a href='/nuke.php?__lib=view_privilege&__act=view&id=-10000004'>[查看所需权限]</a>","2":""},"data":{"__MESSAGE":{"0":59,"1":"此回复正等待审核","3":403}},"time":1}""",
        )

        val reason = api.explain(pid = 888079094, tid = 47928797, fid = -10000004)

        assertEquals(59, reason!!.code)
        assertEquals("此回复正等待审核", reason.message)
    }

    @Test
    fun `explain 实际 HTTP 403 数字键错误形态 解析审核中原因`() = runBlocking {
        server.respondStatus(
            403,
            """{"error":{"0":"59:此回复正等待审核","1":"<br/><a href='/nuke.php?__lib=view_privilege&__act=view&id=-10000004'>[查看所需权限]</a>","2":""},"data":{"__MESSAGE":{"0":59,"1":"此回复正等待审核","3":403}},"encode":"gbk","time":1}""",
        )

        val reason = api.explain(pid = 888079094, tid = 47928797, fid = -10000004)

        assertEquals(59, reason!!.code)
        assertEquals("此回复正等待审核", reason.message)
    }

    @Test
    fun `explain 仅 data 数字键消息 无 error 首行 解析审核中原因`() = runBlocking {
        server.respond(
            """{"data":{"__MESSAGE":{"0":59,"1":"此回复正等待审核","3":403}},"time":1}""",
        )

        val reason = api.explain(pid = 888079094, tid = 47928797, fid = -10000004)

        assertEquals(59, reason!!.code)
        assertEquals("此回复正等待审核", reason.message)
    }

    @Test
    fun `explain 实际 HTTP 403 仅 data 数字键消息 解析审核中原因`() = runBlocking {
        server.respondStatus(
            403,
            """{"data":{"__MESSAGE":{"0":59,"1":"此回复正等待审核","3":403}},"time":1}""",
        )

        val reason = api.explain(pid = 888079094, tid = 47928797, fid = -10000004)

        assertEquals(59, reason!!.code)
        assertEquals("此回复正等待审核", reason.message)
    }

    @Test
    fun `positionOf 整帖已删 返回空`() = runBlocking {
        server.respond("""{"data":{"__T":{"tid":0,"fid":0}},"time":1}""")

        assertNull(api.positionOf(890141583))
    }

    @Test
    fun `positionOf 读出归属 tid 与负 fid`() = runBlocking {
        server.respond(
            """{"data":{"__T":{"tid":47523310,"fid":-10000004,"subject":"测试"}},"time":1}""",
        )

        val pos = api.positionOf(890141583)

        assertEquals(47523310L, pos!!.tid)
        assertEquals(-10000004L, pos.fid)
        val req = server.last!!
        assertTrue(req.query, req.query.contains("__output=11"))
    }
}
