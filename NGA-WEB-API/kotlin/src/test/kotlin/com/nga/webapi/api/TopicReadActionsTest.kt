package com.nga.webapi.api

import com.nga.webapi.core.FakeNgaServer
import com.nga.webapi.core.NgaApiException
import com.nga.webapi.core.NgaCharset
import com.nga.webapi.core.NgaClient
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 楼层「更多」三件套的契约测试：单楼速览（§1）、编辑历史（§12/§3）、举报（§8/§14）。
 *
 * 断言重点不在「能不能解析」，而在**参数位置与形态**——这几条接口的坑全在
 * 「pid 只带 pid（不带 to=1）」「edit_history 的 data["0"] 是数字键对象」
 * 「举报理由用制表符分隔」这类细节上。
 */
class TopicReadActionsTest {

    private lateinit var server: FakeNgaServer
    private lateinit var api: TopicReadApi

    @Before
    fun setUp() {
        server = FakeNgaServer().start()
        api = TopicReadApi(NgaClient(NgaClient.defaultClient(), server.baseUrl.toHttpUrl()))
    }

    @After
    fun tearDown() = server.stop()

    private fun singleReply(pid: Long) = """
        {"data":{
          "__GLOBAL":{"_ATTACH_BASE_VIEW":"img.nga.cn/attachments"},
          "__T":{"tid":48045991,"fid":-7,"subject":"测试主题","authorid":123,"replies":10},
          "__R":{"0":{"pid":$pid,"fid":-7,"tid":48045991,"authorid":456,"type":0,
                      "postdate":1700000100,"subject":"","alterinfo":"","content":"被引用的楼层<br/>第二行",
                      "lou":56,"content_length":12,"from_client":"","reply_to":0,
                      "postdatetimestamp":1700000100}},
          "__U":{"456":{"uid":456,"username":"被引用者","avatar":"","rvrc":0,"postnum":10}},
          "__F":{"name":"测试版面"},
          "__R__ROWS":1,"__R__ROWS_PAGE":20,"__ROWS":11,"__PAGE":3
        },"time":1700002000}
    """.trimIndent()

    @Test
    fun `单楼速览 只带 pid 与 __output=8 并解析该楼与作者`() = runBlocking {
        server.respondJson(singleReply(890367100))

        val page = api.readReplyByPid(890367100)

        val req = server.last!!
        assertEquals("/read.php", req.path)
        assertTrue(req.query, req.query.contains("pid=890367100"))
        assertTrue(req.query, req.query.contains("__output=8"))
        // to=1 只回 location（§7），速览绝不能带
        assertTrue(req.query, !req.query.contains("to=1"))

        assertEquals(1, page.posts.size)
        assertEquals(890367100L, page.posts[0].pid)
        assertEquals("被引用者", page.users[456]?.username)
        assertEquals("img.nga.cn/attachments", page.attachBase)
        // 速览形态的 lou 是相对值，不能当楼层号用，但模型照收
        assertEquals(56, page.posts[0].lou)
    }

    @Test
    fun `单楼速览 JSON 截断时降级取 HTML 页`() = runBlocking {
        // JSON 通道固定回半个包（模拟 read.php 概率性截断），HTML 通道给最小可用页
        server.respondBytesFn { exchange ->
            if (exchange.requestURI.rawQuery.orEmpty().contains("__output=8")) {
                """{"data":{"__R":{""".toByteArray(Charsets.UTF_8) to "text/javascript; charset=GBK"
            } else {
                (
                    "<html><script>window.__CURRENT_TID=48045991;" +
                        "commonui.postArg.setDefault(-7,'',48045991,123,'','','',0,0,0,0,0);</script></html>"
                    ).toByteArray(NgaCharset.GB18030) to "text/html; charset=GBK"
            }
        }

        val page = api.readReplyByPid(890367100)

        // 3 次 JSON 重试 + 1 次 HTML 降级
        assertEquals(4, server.requests)
        assertTrue(server.last!!.query, !server.last!!.query.contains("__output"))
        assertEquals(48045991L, page.header?.tid)
    }

    @Test
    fun `编辑历史 解析数字键对象并按时间倒序`() = runBlocking {
        server.respondJson(
            """
            {"data":{"0":{
              "0":{"0":37167551,"1":1700000500,"2":"./read.php?tid=1&pid=0&view_edit_bakup=37167551"},
              "1":{"0":37167000,"1":1700009000,"2":"./read.php?tid=1&pid=0&view_edit_bakup=37167000"}
            }},"time":1700009999}
            """.trimIndent(),
        )

        val list = api.editHistory(tid = 1, pid = 0, page = 1)

        val req = server.last!!
        assertEquals("/nuke.php", req.path)
        assertTrue(req.query, req.query.contains("__lib=edit_history"))
        assertTrue(req.query, req.query.contains("__act=edit_history"))
        assertTrue(req.query, req.query.contains("tid=1"))
        assertTrue(req.query, req.query.contains("__output=8"))
        // 主楼不传 pid，避免个别镜像把 pid=0 当「第 0 层」处理
        assertTrue(req.query, !req.query.contains("pid="))

        assertEquals(listOf(37167000L, 37167551L), list.map { it.backupId })
        assertEquals(1700009000L, list[0].time)
        assertTrue(list[0].url.contains("view_edit_bakup=37167000"))
    }

    @Test
    fun `编辑历史 空对象与全数字键对象都要稳`() = runBlocking {
        server.respondJson("""{"data":{"0":{}},"time":1}""")
        assertTrue(api.editHistory(tid = 1).isEmpty())

        // 单楼（pid>0）时 pid 要出现在 query 上
        server.respondJson("""{"data":{"0":{}},"time":1}""")
        api.editHistory(tid = 1, pid = 890503131)
        assertTrue(server.last!!.query, server.last!!.query.contains("pid=890503131"))
    }

    @Test
    fun `编辑历史 权限不够按业务错误抛出`() = runBlocking {
        server.respondJson("""{"error":{"0":"权限不够"},"time":1}""")

        val e = runCatching { api.editHistory(tid = 37938704) }.exceptionOrNull()

        assertTrue(e is NgaApiException.ApiError)
        assertEquals("权限不够", (e as NgaApiException.ApiError).detail)
    }

    @Test
    fun `历史版本 带 view_edit_bakup 且正文前缀原样保留`() = runBlocking {
        server.respondJson(
            """
            {"data":{
              "__T":{"tid":1,"fid":-7,"subject":"主题"},
              "__R":{"0":{"pid":0,"fid":-7,"tid":1,"authorid":123,"postdate":1700000000,
                          "content":"[beforeeditby]123 旧正文","lou":0}},
              "__U":{"123":{"uid":123,"username":"某人"}},
              "__F":{"name":"版"},"__R__ROWS":1,"__R__ROWS_PAGE":20,"__ROWS":1,"__PAGE":1
            },"time":2}
            """.trimIndent(),
        )

        val page = api.editVersion(tid = 1, pid = 0, backupId = 37167551)

        val req = server.last!!
        assertEquals("/read.php", req.path)
        assertTrue(req.query, req.query.contains("view_edit_bakup=37167551"))
        assertTrue(req.query, req.query.contains("tid=1"))
        assertEquals("[beforeeditby]123 旧正文", page.posts[0].content)
        // 剥离动作在 UI 侧，契约层不加工
        assertTrue(page.posts[0].content.startsWith("[beforeeditby]"))
    }

    @Test
    fun `举报理由 取 common 分类并按制表符拆分`() = runBlocking {
        server.respondJson(
            """
            {"data":{"0":{"common":"不友善的发言\t政治敏感内容\t违规广告"}},"time":1}
            """.trimIndent(),
        )

        val reasons = api.reportReasons(fid = 650, stid = 0)

        val req = server.last!!
        assertEquals("POST", req.method)
        assertTrue(req.query, req.query.contains("__lib=log_post"))
        assertTrue(req.query, req.query.contains("__act=get_report_predef"))
        assertTrue(req.query, req.query.contains("fid=650"))
        assertTrue(req.query, req.query.contains("stid=0"))
        assertEquals("3", req.form["__output"])

        assertEquals(listOf("不友善的发言", "政治敏感内容", "违规广告"), reasons)
    }

    @Test
    fun `举报理由 没有 common 分类时合并所有分类且去重`() = runBlocking {
        server.respondJson(
            """{"data":{"0":{"other":"理由A\t理由B","common":"理由B\t理由C"}},"time":1}""",
        )
        // 有 common 就只用 common（官方口径）
        assertEquals(listOf("理由B", "理由C"), api.reportReasons(fid = 650))

        server.respondJson("""{"data":{"0":{"a":"理由A\t理由B"}},"time":1}""")
        assertEquals(listOf("理由A", "理由B"), api.reportReasons(fid = 650))
    }

    @Test
    fun `举报理由 接口失败时不抛异常只回空列表`() = runBlocking {
        server.respondStatus(500, """{"error":{"code":500,"message":"boom"}}""")
        assertTrue(api.reportReasons(fid = 650).isEmpty())

        server.respondStatus(200, """{"error":{"0":"权限不够"}}""")
        assertTrue(api.reportReasons(fid = 650).isEmpty())
    }

    @Test
    fun `举报 表单带 tid pid info 与 __output=3`() = runBlocking {
        server.respondJson("""{"data":{"0":"操作成功"},"time":1}""")

        val message = api.report(tid = 48045991, pid = 890503131, info = "不友善的发言")

        val req = server.last!!
        assertEquals("POST", req.method)
        assertEquals("/nuke.php", req.path)
        assertTrue(req.query, req.query.contains("__lib=log_post"))
        assertTrue(req.query, req.query.contains("__act=report"))
        assertEquals("48045991", req.form["tid"])
        assertEquals("890503131", req.form["pid"])
        assertEquals("不友善的发言", req.form["info"])
        assertEquals("3", req.form["__output"])
        assertEquals("操作成功", message)
    }

    @Test
    fun `举报 主楼不传 pid 字段`() = runBlocking {
        server.respondJson("""{"data":{"0":"操作成功"},"time":1}""")

        api.report(tid = 48045991, pid = 0, info = "")

        assertNull(server.last!!.form["pid"])
        assertEquals("48045991", server.last!!.form["tid"])
    }

    @Test
    fun `点赞 带 raw=3 与 __output=11 并解析 delta`() = runBlocking {
        server.respondJson(
            """{"data":{"0":"你对这个帖子表示支持","1":1,"2":4},"time":1700000000}""",
        )

        val result = api.rateReply(tid = 48045991, pid = 890503131, value = 1)

        val req = server.last!!
        assertEquals("POST", req.method)
        assertEquals("/nuke.php", req.path)
        assertTrue(req.query, req.query.contains("__lib=topic_recommend"))
        assertTrue(req.query, req.query.contains("__act=add"))
        assertTrue(req.query, req.query.contains("value=1"))
        assertTrue(req.query, req.query.contains("tid=48045991"))
        assertTrue(req.query, req.query.contains("pid=890503131"))
        assertTrue(req.query, req.query.contains("raw=3"))
        assertTrue(req.query, req.query.contains("__output=11"))
        assertTrue(req.query, req.query.contains("__inchst=UTF8"))
        assertEquals("你对这个帖子表示支持", result.message)
        assertEquals(1, result.delta)
    }

    @Test
    fun `点踩 的取消响应回负数增量 主楼也传 pid=0`() = runBlocking {
        server.respondJson(
            """{"data":{"0":"你取消了对这个帖子的反对","1":-1,"2":18},"time":1700000000}""",
        )

        val result = api.rateReply(tid = 48045991, pid = 0, value = -1)

        val req = server.last!!
        assertTrue(req.query, req.query.contains("value=-1"))
        assertTrue(req.query, req.query.contains("pid=0"))
        assertEquals("你取消了对这个帖子的反对", result.message)
        assertEquals(-1, result.delta)
    }

    @Test
    fun `赞踩业务错误按官方文案抛出`() = runBlocking {
        // 登录失效时 `__output=11` 返回 error 数组形态（2026-12-10 web-vite 实测）
        server.respondJson("""{"error":["你必须先登录论坛"]}""")

        val e = runCatching { api.rateReply(tid = 48045991, pid = 890503131, value = 1) }
            .exceptionOrNull()

        assertTrue(e is NgaApiException.ApiError)
        assertEquals("你必须先登录论坛", (e as NgaApiException.ApiError).detail)
    }
}
