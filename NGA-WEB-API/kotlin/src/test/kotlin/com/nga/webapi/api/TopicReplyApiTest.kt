/*
 * TopicReplyApi 单测（`PostApi.md` #1/#2 + `00-conventions.md` §9.43 实测形态）：
 * prepare 不能带 step（参数在 body）、content 预填透传、sendPost 成功判定
 * `data.__MESSAGE[0]==''`、新 pid 从 `#pid<..>Anchor` 解析、发言间隔 39: 文案透出。
 */

package com.nga.webapi.api

import com.nga.webapi.core.FakeNgaServer
import com.nga.webapi.core.NgaApiException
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

class TopicReplyApiTest {

    private lateinit var server: FakeNgaServer
    private lateinit var api: TopicReplyApi

    @Before
    fun setUp() {
        server = FakeNgaServer().start()
        api = TopicReplyApi(NgaClient(NgaClient.defaultClient(), server.baseUrl.toHttpUrl()))
    }

    @After
    fun tearDown() = server.stop()

    /** prepare 实测响应（reply 场景，content 是服务端脚手架；quote 的 content 曾为空串）。 */
    private fun prepareFixture(content: String) = """
        {"data":{
          "action":"reply","pid":890141583,"fid":-10000004,"tid":47523310,
          "auth":"abc123","if_moderator":0,
          "cost_info":"匿名回复1银币 贴条回复1银币","warning":"",
          "content":"$content",
          "__CU":{"uid":10000004,"group_bit":1},"__F":{"name":"示例版面"},
          "__GLOBAL":{"_ATTACH_BASE_VIEW":"img.nga.cn/attachments"}
        },"encode":"gbk","time":1700002000}
    """.trimIndent()

    @Test
    fun `prepare no step param and body carries action`() = runBlocking {
        server.respond(prepareFixture(""))

        api.prepare(TopicReplyApi.QuickAction.REPLY, fid = -10000004, tid = 47523310, pid = 890141583)

        val req = server.last!!
        assertEquals("/post.php", req.path)
        assertTrue(req.query, req.query.contains("__output=8"))
        // §9.43-1：prepare 不能带 step——step=2 落 query 会被当成提交
        assertTrue(req.query, !req.query.contains("step"))
        // action/fid/tid/pid 放 body
        assertTrue(req.body, req.body.contains("action=reply"))
        assertTrue(req.body, req.body.contains("tid=47523310"))
        assertTrue(req.body, req.body.contains("pid=890141583"))
    }

    @Test
    fun `prepare passes content scaffolding through`() = runBlocking {
        val scaffold = """[b]Reply to [pid=890141583]某人[/pid] by 楼主[/b]"""
        server.respond(prepareFixture(scaffold))

        val prepared = api.prepare(TopicReplyApi.QuickAction.REPLY, fid = -10000004, tid = 47523310, pid = 890141583)

        assertEquals(scaffold, prepared.content)
        assertEquals("匿名回复1银币 贴条回复1银币", prepared.costInfo)
        assertEquals("", prepared.warning)
    }

    @Test
    fun `prepare comment flag when comment mode`() = runBlocking {
        server.respond(prepareFixture(""))
        api.prepare(TopicReplyApi.QuickAction.COMMENT, fid = -10000004, tid = 47523310, pid = 890141583, comment = true)
        assertTrue(server.last!!.body, server.last!!.body.contains("comment=1"))
    }

    @Test
    fun `comment goes as action=reply not action=comment`() = runBlocking {
        // 实测（2026-12-15）：action=comment 一律 2048:未指定操作；
        // 官方 commonui.comment 走 action=reply&comment=1，服务端靠 comment=1 区分贴条。
        server.respond(prepareFixture(""))
        api.prepare(TopicReplyApi.QuickAction.COMMENT, fid = -10000004, tid = 47523310, pid = 0, comment = true)
        val body = server.last!!.body
        assertTrue(body, body.contains("action=reply"))
        assertFalse(body, body.contains("action=comment"))
        assertTrue(body, body.contains("comment=1"))
    }

    @Test
    fun `main floor comment sends pid=0 and comment flag`() = runBlocking {
        // 主楼 pid=0 是**合法值**（服务端按主楼处理，实测回 4097「可花铜币评论」的 warning，不是错误）；
        // 之前主楼评论按钮被 `pid > 0` 误禁，不是因为 pid=0 发不出去
        server.respond(prepareFixture(""))
        api.prepare(TopicReplyApi.QuickAction.COMMENT, fid = -10000004, tid = 47523310, pid = 0, comment = true)
        val body = server.last!!.body
        assertTrue(body, body.contains("pid=0"))
        assertTrue(body, body.contains("tid=47523310"))
        assertTrue(body, body.contains("comment=1"))
    }

    /** sendPost 实测形态（reply 成功）：error.0 有成功提示 + data.__MESSAGE[0] 为空 + [6] 带 Anchor 链接。 */
    private fun sendOkFixture() = """
        {"error":{"0":":发贴完毕 ...","1":"","2":0},
         "data":{"__MESSAGE":{
           "0":"","1":"发贴完毕 ...","2":"","3":200,"4":"","5":0,
           "6":"/read.php?tid=47523310&_ff=-10000004&page=e#pid890700000Anchor"
         }},"encode":"gbk","time":1700003000}
    """.trimIndent()

    @Test
    fun `send success despite error envelope`() = runBlocking {
        server.respond(sendOkFixture())

        val result = api.send(
            TopicReplyApi.QuickAction.REPLY, fid = -10000004, tid = 47523310, pid = 890141583,
            content = "回复内容",
        )

        val req = server.last!!
        assertTrue(req.query, req.query.contains("step=2"))
        assertTrue(req.query, req.query.contains("__output=8"))
        assertTrue(req.body, req.body.contains("nojump=1"))
        assertTrue(req.body, req.body.contains("lite=htmljs"))
        assertTrue(req.body, req.body.contains("post_content="))

        assertTrue(result.success)
        assertTrue(result.message.contains("发贴完毕"))
        // 新 pid 从 __MESSAGE[6] 的 Anchor 链接解析
        assertEquals(890700000L, result.newPid)
    }

    @Test
    fun `send failure surfaces server text`() = runBlocking {
        // 发言间隔（39: 前缀，约 30~45s，§9.43-5）
        server.respond(
            """{"error":{"0":"39:你在30秒后方可发言","1":"","2":0},
                "data":{"__MESSAGE":{"0":"39","1":"你在30秒后方可发言","3":200}},"time":1}""",
        )
        val result = api.send(TopicReplyApi.QuickAction.REPLY, fid = -10000004, tid = 47523310, pid = 0, content = "x")
        assertFalse(result.success)
        assertTrue(result.message.contains("方可发言"))
        assertNull(result.newPid)
    }

    @Test
    fun `send quote action passes quote in query`() = runBlocking {
        server.respond(sendOkFixture())
        api.send(TopicReplyApi.QuickAction.QUOTE, fid = -10000004, tid = 47523310, pid = 890141583, content = "[quote]…[/quote]")
        assertTrue(server.last!!.query, server.last!!.query.contains("action=quote"))
    }

    @Test
    fun `send comment upper limit is ui-side`() = runBlocking {
        // 贴条 420 字符上限由 UI 层校验（web-vite 同口径），API 层透传
        server.respond(sendOkFixture())
        val long = "长".repeat(420)
        val result = api.send(TopicReplyApi.QuickAction.COMMENT, fid = -10000004, tid = 47523310, pid = 890141583, comment = true, content = long)
        assertTrue(result.success)
        assertTrue(server.last!!.query, server.last!!.query.contains("comment=1"))
    }

    @Test
    fun `send anonymous reply posts anony hidden and omits reply once`() = runBlocking {
        server.respond(sendOkFixture())
        api.send(
            TopicReplyApi.QuickAction.REPLY, fid = -10000004, tid = 47523310, pid = 890141583,
            content = "回复内容",
            options = PostApi.PostOptions(
                anonymous = true,
                hidden = PostApi.PostHidden.HIDDEN,
                replyOnce = true,
            ),
        )
        val form = server.last!!.form
        assertEquals("1", form["anony"])
        // 回复/引用允许隐藏（2026-12-31 用户确认）：HIDDEN 下发 1
        assertEquals("1", form["hidden"])
        assertNull(form["tpic_misc_bit1"])
        assertNull(form["reply_once"])

        // 取消隐藏（编辑后的三态值）同样透传；NOT_CHANGE 不下发
        server.respond(sendOkFixture())
        api.send(
            TopicReplyApi.QuickAction.QUOTE, fid = -10000004, tid = 47523310, pid = 890141583,
            content = "[quote]…[/quote]",
            options = PostApi.PostOptions(hidden = PostApi.PostHidden.CANCEL),
        )
        assertEquals("2", server.last!!.form["hidden"])

        server.respond(sendOkFixture())
        api.send(
            TopicReplyApi.QuickAction.REPLY, fid = -10000004, tid = 47523310, pid = 890141583,
            content = "回复内容",
            options = PostApi.PostOptions(hidden = PostApi.PostHidden.NOT_CHANGE),
        )
        org.junit.Assert.assertNull(server.last!!.form["hidden"])

        // 贴条（comment=1）不透传 hidden
        server.respond(sendOkFixture())
        api.send(
            TopicReplyApi.QuickAction.COMMENT, fid = -10000004, tid = 47523310, pid = 890141583,
            comment = true, content = "贴条内容",
            options = PostApi.PostOptions(hidden = PostApi.PostHidden.HIDDEN),
        )
        org.junit.Assert.assertNull(server.last!!.form["hidden"])
    }

    @Test
    fun `send reply follow push folds into post opt bit`() = runBlocking {
        server.respond(sendOkFixture())
        api.send(
            TopicReplyApi.QuickAction.QUOTE, fid = -10000004, tid = 47523310, pid = 890141583,
            content = "[quote]…[/quote]",
            options = PostApi.PostOptions(followPush = true),
        )
        assertEquals("8192", server.last!!.form["post_opt"])
    }

    @Test
    fun `comment drops follow push post opt bit`() = runBlocking {
        server.respond(sendOkFixture())
        api.send(
            TopicReplyApi.QuickAction.COMMENT, fid = -10000004, tid = 47523310, pid = 890141583,
            comment = true, content = "贴条内容",
            options = PostApi.PostOptions(followPush = true),
        )
        assertNull(server.last!!.form["post_opt"])
    }

    @Test
    fun `prepare parses attach credentials and existing attachments`() = runBlocking {
        // 回复页附件面板：上传校验码 / 上传端点 / 已有附件（墓碑行过滤）取自 prepare
        server.respond(
            """
            {"data":{
              "action":"reply","pid":890141583,"fid":-10000004,"tid":47523310,
              "auth":"abc123","attach_url":"https://img8.nga.cn/attach.php",
              "cost_info":"","warning":"","content":"",
              "attachs":{"0":{"name":"a.jpg","attachurl":"mon_1/a.jpg","ext":"jpg","size":12,"type":"img"},
                         "1":{"name":"b.jpg","attachurl":"mon_1/b.jp_","ext":"jpg","size":12,"type":"img"}},
              "__F":{"name":"示例版面"}
            },"encode":"gbk","time":1700002000}
            """.trimIndent(),
        )

        val prepared = api.prepare(TopicReplyApi.QuickAction.REPLY, fid = -10000004, tid = 47523310, pid = 890141583)

        assertEquals(-10000004L, prepared.fid)
        assertEquals("abc123", prepared.auth)
        assertEquals("https://img8.nga.cn/attach.php", prepared.attachUrl)
        assertEquals(listOf("a.jpg"), prepared.existing.map { it.name })
        assertEquals("", prepared.title)
    }

    @Test
    fun `send passes title and attachments when provided`() = runBlocking {
        server.respond(sendOkFixture())
        api.send(
            TopicReplyApi.QuickAction.REPLY, fid = -10000004, tid = 47523310, pid = 890141583,
            content = "回复内容", title = "回复标题",
            attachmentsRaw = "att1", checkRaw = "chk1",
        )
        val form = server.last!!.form
        assertEquals("回复标题", form["post_subject"])
        assertEquals("att1", form["attachments"])
        assertEquals("chk1", form["attachments_check"])
    }

    @Test
    fun `send encodes non gbk characters in content to entities`() = runBlocking {
        // 「蓝❄️球」：U+2744 / U+FE0F 不在 GBK，服务端 UTF-8→GBK 失败会误报 2048
        server.respond(sendOkFixture())
        api.send(
            TopicReplyApi.QuickAction.REPLY, fid = -10000004, tid = 47523310, pid = 890141583,
            content = "蓝\u2744\uFE0F球",
        )
        assertEquals("蓝&#10052;&#65039;球", server.last!!.form["post_content"])
    }

    @Test
    fun `send omits blank title and null attachments`() = runBlocking {
        server.respond(sendOkFixture())
        api.send(
            TopicReplyApi.QuickAction.REPLY, fid = -10000004, tid = 47523310, pid = 890141583,
            content = "回复内容", title = "  ",
        )
        val form = server.last!!.form
        assertNull(form["post_subject"])
        assertNull(form["attachments"])
        assertNull(form["attachments_check"])
    }

    @Test
    fun `send carries mention extracted from at names`() = runBlocking {
        server.respond(sendOkFixture())
        api.send(
            TopicReplyApi.QuickAction.REPLY, fid = -10000004, tid = 47523310, pid = 890141583,
            content = "[@甲甲] 你好 [@乙乙]",
        )
        assertEquals("甲甲\t乙乙", server.last!!.form["mention"])

        // 无 [@xxx] 时不下发
        server.respond(sendOkFixture())
        api.send(
            TopicReplyApi.QuickAction.REPLY, fid = -10000004, tid = 47523310, pid = 890141583,
            content = "普通回复",
        )
        assertNull(server.last!!.form["mention"])
    }
}
