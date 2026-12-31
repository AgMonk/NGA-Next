/*
 * PostApi 单测（12.1/12.2/12.5，PostApi.md §1/§2/§5 + 9.15 K1/K3 + 9.14 发帖信封）：
 * prepareNew 请求形态与字段解析、topicKeys 数字键对象/字符串条目/失败静默降级、
 * sendNew 成功（新 tid 在 __MESSAGE[2]）/发言间隔失败（39:）/无 __MESSAGE 的 error 透传。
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

class PostApiTest {

    private lateinit var server: FakeNgaServer
    private lateinit var api: PostApi

    @Before
    fun setUp() {
        server = FakeNgaServer().start()
        api = PostApi(NgaClient(NgaClient.defaultClient(), server.baseUrl.toHttpUrl()))
    }

    @After
    fun tearDown() = server.stop()

    /** K1 实测形态：new 的 prepare 与 reply 同构（无 content/subject 预填）。 */
    private fun prepareFixture() = """
        {"data":{
          "action":"new","__T":{"topic_misc_var":"","authorid":""},"pid":"","fid":-10000004,
          "auth":"abc123check","if_moderator":0,
          "cost_info":"匿名主题50银币 匿名回复1银币 贴条回复1银币 投票10银币 版主免费 付费会员免费(每月限量)",
          "tid":0,"__CU":{"uid":10000001},
          "__F":{"bit_data":"","fid":-10000004,"name":"示例版面"},
          "attach_url":"https://img8.nga.cn/attach.php"
        },"encode":"gbk","time":1}
    """.trimIndent()

    @Test
    fun `prepare new parses auth cost info and forum name`() = runBlocking {
        server.respond(prepareFixture())

        val p = api.prepareNew(fid = -10000004)

        val req = server.last!!
        assertEquals("POST", req.method)
        assertEquals("/post.php", req.path)
        assertTrue(req.query, req.query.contains("action=new"))
        assertTrue(req.query, req.query.contains("fid=-10000004"))
        assertTrue(req.query, req.query.contains("__output=8"))
        assertTrue(req.query, req.query.contains("__inchst=UTF8"))

        assertEquals(-10000004L, p.fid)
        assertEquals("abc123check", p.auth)
        assertTrue(p.costInfo.contains("匿名主题50银币"))
        assertEquals("示例版面", p.forumName)
        assertEquals("https://img8.nga.cn/attach.php", p.attachUrl)
    }

    @Test
    fun `topic keys parse rows and degrade silently on failure`() = runBlocking {
        // K3 实测：data["0"] 数字键对象，条目 {0:分类名,1:灰底,2:bit}
        server.respond(
            """
            {"data":{"0":{
              "0":{"0":"[同人创作]","1":1,"2":4097,"3":1,"4":2},
              "1":{"0":"[攻略]","1":0,"2":0},
              "2":"[闲聊]"
            }},"time":1}
            """.trimIndent(),
        )
        val keys = api.topicKeys(fid = 650)
        val req = server.last!!
        assertEquals("GET", req.method)
        assertEquals("/nuke.php", req.path)
        assertTrue(req.query, req.query.contains("__lib=topic_key"))
        assertTrue(req.query, req.query.contains("__act=get"))
        assertTrue(req.query, req.query.contains("__output=8"))
        assertTrue(req.query, req.query.contains("fid=650"))
        assertTrue(req.query.contains("time=")) // 防缓存小时桶

        assertEquals(3, keys.size)
        assertEquals("[同人创作]", keys[0].name)
        assertTrue(keys[0].gray)
        assertEquals(4097L, keys[0].bit)
        assertEquals("[攻略]", keys[1].name)
        assertTrue(!keys[1].gray)
        assertEquals("[闲聊]", keys[2].name) // 字符串条目兜底

        // 版面没开分类/无权限：error 响应 → 静默空列表（可选增强不阻塞发帖）
        server.respond("""{"error":{"0":"权限不够"},"time":1}""")
        assertTrue(api.topicKeys(fid = 650).isEmpty())
    }

    @Test
    fun `send new parses message envelope with new tid at slot 2`() = runBlocking {
        // 9.14 成功形态：__MESSAGE[0] 空、[1] 文案、[2] 新 tid；__output=8 是 GBK 直出，用 respond 模拟
        server.respond(
            """
            {"error":{"0":":发贴完毕 ..."},"data":{"__MESSAGE":{"0":"","1":"发贴完毕 ...","2":48090099,"3":200}},"time":1}
            """.trimIndent(),
        )
        val r = api.sendNew(fid = -10000004, subject = "[闲聊]测试主题", content = "测试正文")
        val req = server.last!!
        assertTrue(req.query, req.query.contains("action=new"))
        assertTrue(req.query, req.query.contains("fid=-10000004"))
        assertTrue(req.query, req.query.contains("step=2"))
        assertTrue(req.query, req.query.contains("__output=8"))
        assertEquals("[闲聊]测试主题", req.form["post_subject"])
        assertEquals("测试正文", req.form["post_content"])
        assertEquals("1", req.form["nojump"])
        assertEquals("htmljs", req.form["lite"])
        assertEquals("UTF8", req.form["__inchst"])

        assertTrue(r.success)
        assertEquals(48090099L, r.newTid)
        assertTrue(r.message.contains("发贴完毕"))
    }

    @Test
    fun `send new rate limit returns success false with server text`() = runBlocking {
        // 9.14：{"__MESSAGE":{"0":39,"1":"你在214秒后方可发布主题","3":200}}
        server.respond(
            """{"data":{"__MESSAGE":{"0":39,"1":"你在214秒后方可发布主题","3":200}},"time":1}""",
        )
        val r = api.sendNew(fid = -10000004, subject = "标题", content = "正文")
        assertTrue(!r.success)
        assertEquals("你在214秒后方可发布主题", r.message)
        assertNull(r.newTid)
    }

    @Test
    fun `send new error without message surfaces original text`() = runBlocking {
        server.respond("""{"error":{"0":"权限不够"},"time":1}""")
        val err = runCatching { api.sendNew(fid = 650, subject = "标题", content = "正文") }.exceptionOrNull()
        assertTrue(err is NgaApiException.ApiError)
        assertTrue(err!!.message?.contains("权限不够") == true)
    }

    // ---------- 编辑（12.3） ----------

    @Test
    fun `prepare modify parses prefilled content and append timeout form`() = runBlocking {
        // 正常编辑：content/subject 预填原文（PostApi.md §1 modify 额外字段）
        server.respond(
            """
            {"data":{
              "action":"modify","fid":-10000004,"tid":44276715,"pid":835170143,
              "subject":"原标题","content":"原正文（含尾部空格） ","auth":"mcheck","if_moderator":0,
              "cost_info":"","attachs":"","type":0,"post_type":0
            },"time":1}
            """.trimIndent(),
        )
        val p = api.prepareModify(tid = 44276715, pid = 835170143)
        assertTrue(server.last!!.query.contains("action=modify"))
        assertTrue(server.last!!.query.contains("tid=44276715"))
        assertTrue(server.last!!.query.contains("pid=835170143"))
        assertEquals(-10000004L, p.fid)
        assertEquals("原标题", p.subject)
        assertTrue(p.content.startsWith("原正文"))
        assertNull(p.modifyAppend)
        // 未隐藏：if_hidden 字段缺失、post_type=0 → hidden=false
        assertFalse(p.hidden)

        // 隐藏态回显（[实测] 2026-12-31 pid=892203652）：if_hidden="1" 且 post_type=514(=512+2) → hidden=true
        server.respond(
            """
            {"data":{
              "action":"modify","fid":-993945,"tid":48157607,"pid":892203652,
              "subject":"","content":"隐藏正文","if_hidden":"1","post_type":514,"type":512
            },"time":1}
            """.trimIndent(),
        )
        val hidden = api.prepareModify(tid = 48157607, pid = 892203652)
        assertTrue(hidden.hidden)

        // 取消隐藏后：if_hidden 缺失但 post_type 仍带审核位 512 → 不能按 post_type==0 判，应为 false
        server.respond(
            """
            {"data":{
              "action":"modify","fid":-993945,"tid":48157607,"pid":892203652,
              "subject":"","content":"隐藏正文","post_type":512,"type":512
            },"time":1}
            """.trimIndent(),
        )
        val unHidden = api.prepareModify(tid = 48157607, pid = 892203652)
        assertFalse(unHidden.hidden)

        // 只有 post_type bit1（2）置位、没有 if_hidden 时也按隐藏位判 true（官方 _POST_IF_HIDDEN）
        server.respond(
            """
            {"data":{"action":"modify","fid":-993945,"tid":48157607,"pid":892203652,"post_type":2}}
            """.trimIndent(),
        )
        assertTrue(api.prepareModify(tid = 48157607, pid = 892203652).hidden)

        // 超时楼：modify_append=1、content 空、content_org 带原文（§实测补充 2026-12-10）
        server.respond(
            """
            {"data":{
              "action":"modify","fid":-547859,"tid":37938704,"pid":869127456,
              "subject":"超时楼标题","content":"","content_org":"原文 BBCode","modify_append":1,
              "auth":"mcheck2","attachs":"tab 分隔附件串"
            },"time":1}
            """.trimIndent(),
        )
        val timeout = api.prepareModify(tid = 37938704, pid = 869127456)
        assertEquals(1, timeout.modifyAppend)
        assertEquals("", timeout.content)
        assertEquals("原文 BBCode", timeout.contentOrg)
    }

    @Test
    fun `send modify posts append mode and parses new pid from jump link`() = runBlocking {
        // 成功：__MESSAGE[6] 是 modify 跳转链接（…&pid=<PID>&to=1）
        server.respond(
            """
            {"data":{"__MESSAGE":{"0":"","1":"编辑完毕 ...","6":"/read.php?tid=44276715&_ff=-10000004&pid=835170143&to=1","3":200}},"time":1}
            """.trimIndent(),
        )
        val r = api.sendModify(
            tid = 44276715, pid = 835170143, fid = -10000004,
            subject = "原标题", content = "追加内容", appendMode = 1,
        )
        val req = server.last!!
        assertTrue(req.query.contains("action=modify"))
        assertTrue(req.query.contains("tid=44276715"))
        assertTrue(req.query.contains("pid=835170143"))
        assertTrue(req.query.contains("fid=-10000004"))
        assertTrue(req.query.contains("step=2"))
        assertEquals("追加内容", req.form["post_content"])
        assertEquals("1", req.form["modify_append"])
        assertTrue(r.success)
        assertEquals(835170143L, r.newPid)

        // 正常编辑不带 modify_append
        server.respond("""{"data":{"__MESSAGE":{"0":"","1":"编辑完毕 ..."}},"time":1}""")
        api.sendModify(tid = 44276715, pid = 835170143, fid = -10000004, subject = "标题", content = "改后正文", appendMode = null)
        assertTrue(server.last!!.form.get("modify_append") == null)
    }

    // ---------- 附件（12.4） ----------

    @Test
    fun `upload parses single-quoted js literal with window prefix`() = runBlocking {
        // §3/实测补充 2026-12-10：响应带前缀、键无引号、值单引号、~~ 空值
        server.respond(
            """
            window.script_muti_get_var_store={data:{attachments:'fid~-10000004~watermark~~aid~-laxlQ71-kv7a~ext~jpg~url_utf8_org_name~attach-test.png~path~mon_202612/10~url_dscp~~size~3386~name~-laxlQ71-kv7aK3ToS6o-4g.jpg~tmp_file~/data/www/img.nga.cn/temp_attachments/a.jpg.tmp~w~240~h~160~tmp_shoot_size~3386~isimg~1~thumb~24',attachments_check:'chk123',url:'mon_202612/10/-laxlQ71-kv7aK3ToS6o-4g.jpg',isImg:'1',thumb:'24',isVideo:'0'}}
            """.trimIndent(),
        )
        val up = api.uploadAttachment(
            attachUrl = "${server.baseUrl}/attach.php", // FakeServer 同域；真实环境是 prepare 给的 img8 域
            auth = "abc123check",
            fid = -10000004,
            fileName = "attach test.png",
            bytes = ByteArray(8),
            contentType = "image/png",
        )
        val req = server.last!!
        assertEquals("POST", req.method)
        assertTrue(req.contentType!!.startsWith("multipart/form-data"))
        assertTrue(req.body, req.body.contains("name=\"func\""))
        assertTrue(req.body, req.body.contains("name=\"auth\""))
        assertTrue(req.body, req.body.contains("abc123check"))
        assertTrue(req.body, req.body.contains("name=\"attachment_file1_url_utf8_name\""))
        assertTrue(req.body, req.body.contains("attach%20test.png")) // rawurlencode：空格 %20

        // 解析断言
        assertEquals("-laxlQ71-kv7aK3ToS6o-4g.jpg", up.name) // name 落盘全名
        assertEquals("-laxlQ71-kv7a", up.aid)
        assertEquals("jpg", up.ext)
        assertEquals(3386L, up.size)
        assertEquals("mon_202612/10/-laxlQ71-kv7aK3ToS6o-4g.jpg", up.url)
        assertTrue(up.isImg)
        assertEquals("24", up.thumb)
        assertEquals("chk123", up.attachmentsCheck)
        assertTrue(up.attachmentsRaw.startsWith("fid~-10000004~watermark~~aid~"))
    }

    @Test
    fun `delete attachment posts name as aid with output 3`() = runBlocking {
        server.respond("""{"data":{"0":"操作成功 图片附件将从服务器删除"},"time":1}""")
        val msg = api.deleteAttachment(name = "-laxlQ60-bffsKwT1kShi-b9.jpg", tid = 47928797, pid = 0)
        assertTrue(msg.contains("操作成功"))
        val req = server.last!!
        assertTrue(req.query.contains("__lib=del_attach"))
        assertTrue(req.query.contains("__act=del_attach"))
        assertTrue(req.query.contains("__output=3"))
        // aid 必须是 name 全名（短 aid 报「无指定附件」，§4 实测）
        assertEquals("-laxlQ60-bffsKwT1kShi-b9.jpg", req.form["aid"])
        assertEquals("47928797", req.form["tid"])
        assertEquals("0", req.form["pid"])
    }

    @Test
    fun `parse existing attachments filters tombstone rows`() {
        val attachs = com.nga.webapi.core.Envelope.parse(
            """
            {"data":{"0":{"attachurl":"mon_202612/10/alive.jpg","name":"alive.jpg","ext":"jpg","size":100,"type":"img"},
             "1":{"attachurl":"mon_202612/10/dead.jp_","name":"dead.jpg","ext":"jpg","size":100,"type":"img"},
             "2":"脏行"},"time":1}
            """.trimIndent(),
        ).element
        val list = api.parseExistingAttachments(attachs)
        assertEquals(1, list.size)
        assertEquals("alive.jpg", list[0].name)
        assertTrue(list[0].isImg)
    }

    // ---------- 最近附件（12.6 get_recent_attach） ----------

    @Test
    fun `recent attach 两层数字键对象解析为附件列表`() = runBlocking {
        server.respondJson(
            """
            {"data":{"0":{
              "0":{"attachurl":"mon_202612/12/-laxlQ70-jcohZ14T3cSyu-yu.jpg","size":402,"type":"img","subid":0,
                   "url_utf8_org_name":"148349094_p0.jpg","path":"mon_202612/12",
                   "name":"-laxlQ70-jcohZ14T3cSyu-yu.jpg","ext":"jpg","thumb":120,"hash":""},
              "1":{"attachurl":"mon_202612/12/file.zip","size":88,"type":"1","ext":"zip","name":"file.zip","thumb":0}
            }},"time":1}
            """.trimIndent(),
        )
        val list = api.recentAttach(tid = 48092128)

        val req = server.last!!
        assertEquals("POST", req.method)
        assertEquals("/nuke.php", req.path)
        assertTrue(req.query.contains("__lib=attachment"))
        assertTrue(req.query.contains("__act=get_recent_attach"))
        assertTrue(req.query.contains("__output=3"))
        assertEquals("48092128", req.form["tid"])

        assertEquals(2, list.size)
        val img = list.first { it.isImage }
        assertEquals("mon_202612/12/-laxlQ70-jcohZ14T3cSyu-yu.jpg", img.source)
        assertEquals(402, img.size)
        assertEquals("148349094_p0.jpg", img.urlUtf8OrgName)
        assertEquals("jpg", img.ext)
        val file = list.first { !it.isImage }
        assertEquals("mon_202612/12/file.zip", file.source)
        assertEquals("zip", file.ext)
    }

    /** 无附件：内层表是空对象 `{}`（不是数组、不是 null），归一为空列表。 */
    @Test
    fun `recent attach 空对象返回空列表`() = runBlocking {
        server.respondJson("""{"data":{"0":{}},"time":1}""")
        assertTrue(api.recentAttach(tid = 48092128).isEmpty())
    }

    /** 键乱序：数字键按数值排序；缺 url 的坏行跳过；size/type 数字与字符串两种给法都吃。 */
    @Test
    fun `recent attach 键乱序缺字段跳过坏行`() = runBlocking {
        server.respondJson(
            """
            {"data":{"0":{
              "2":{"attachurl":"mon_202612/12/c.png","size":12,"type":0,"ext":"png","name":"c.png"},
              "1":{"name":"only-name.jpg"},
              "0":{"attachurl":"mon_202612/12/d.jpg","size":"33","type":"img","ext":"jpg","name":"d.jpg"}
            }},"time":1}
            """.trimIndent(),
        )
        val list = api.recentAttach(tid = 1)
        assertEquals(2, list.size)
        assertEquals(
            listOf("mon_202612/12/d.jpg", "mon_202612/12/c.png"),
            list.map { it.source },
        )
        assertEquals(33, list[0].size)
        assertEquals(12, list[1].size)
    }

    /** 未登录 / 无权 / 接口变更：静默降级为空列表，不阻塞发帖表单。 */
    @Test
    fun `recent attach 失败静默返回空列表`() = runBlocking {
        server.respondStatus(403, """{"error":["1:未登录"]}""")
        assertTrue(api.recentAttach(tid = 1).isEmpty())
    }

    @Test
    fun `send new carries attachments when provided`() = runBlocking {
        server.respond("""{"data":{"__MESSAGE":{"0":"","1":"发贴完毕 ...","2":48090100}},"time":1}""")
        api.sendNew(fid = -10000004, subject = "标题", content = "正文", attachmentsRaw = "fid~-10000004~name~a.jpg", checkRaw = "chk")
        assertEquals("fid~-10000004~name~a.jpg", server.last!!.form["attachments"])
        assertEquals("chk", server.last!!.form["attachments_check"])
    }

    // ---------- 发帖 / 回复选项（隐藏 / 匿名 / 回复仅一次 / 同步动态） ----------

    /** 回复成功形态：`__MESSAGE[0]` 空、`[6]` 带 `#pid<pid>Anchor`。 */
    private fun replyOkFixture() = """
        {"error":{"0":":发贴完毕 ...","1":"","2":0},
         "data":{"__MESSAGE":{
           "0":"","1":"发贴完毕 ...","2":"","3":200,"4":"","5":0,
           "6":"/read.php?tid=47523310&_ff=-10000004&page=e#pid890700000Anchor"
         }},"encode":"gbk","time":1700003000}
    """.trimIndent()

    /** 断言选项相关字段一个都没带。 */
    private fun assertNoOptionFields(form: Map<String, String>) {
        assertNull(form["hidden"])
        assertNull(form["anony"])
        assertNull(form["tpic_misc_bit1"])
        assertNull(form["post_opt"])
        assertNull(form["self_reply"])
        assertNull(form["reply_anony"])
    }

    @Test
    fun `send new without options posts no option fields`() = runBlocking {
        server.respond("""{"data":{"__MESSAGE":{"0":"","1":"发贴完毕 ...","2":48090101}},"time":1}""")
        api.sendNew(fid = -10000004, subject = "标题", content = "正文")
        assertNoOptionFields(server.last!!.form)
    }

    @Test
    fun `send new hidden only posts hidden 1`() = runBlocking {
        server.respond("""{"data":{"__MESSAGE":{"0":"","1":"发贴完毕 ...","2":48090102}},"time":1}""")
        api.sendNew(
            fid = -10000004, subject = "标题", content = "正文",
            options = PostApi.PostOptions(hidden = PostApi.PostHidden.HIDDEN),
        )
        val form = server.last!!.form
        assertEquals("1", form["hidden"])
        assertNull(form["anony"])
        assertNull(form["tpic_misc_bit1"])
        assertNull(form["post_opt"])
    }

    @Test
    fun `hidden three states on new modify and reply`() = runBlocking {
        // 新主题：NOT_CHANGE 不下发，CANCEL 发 2
        server.respond("""{"data":{"__MESSAGE":{"0":"","1":"发贴完毕 ...","2":48090102}},"time":1}""")
        api.sendNew(
            fid = -10000004, subject = "标题", content = "正文",
            options = PostApi.PostOptions(hidden = PostApi.PostHidden.NOT_CHANGE),
        )
        assertNull(server.last!!.form["hidden"])

        server.respond("""{"data":{"__MESSAGE":{"0":"","1":"发贴完毕 ...","2":48090103}},"time":1}""")
        api.sendNew(
            fid = -10000004, subject = "标题", content = "正文",
            options = PostApi.PostOptions(hidden = PostApi.PostHidden.CANCEL),
        )
        assertEquals("2", server.last!!.form["hidden"])

        // 编辑：HIDDEN 发 1、CANCEL 发 2、NOT_CHANGE 不下发
        server.respond("""{"data":{"__MESSAGE":{"0":"","1":"编辑完毕 ..."}},"time":1}""")
        api.sendModify(
            tid = 44276715, pid = 835170143, fid = -10000004,
            subject = "标题", content = "改后正文", appendMode = null,
            options = PostApi.PostOptions(hidden = PostApi.PostHidden.CANCEL),
        )
        assertEquals("2", server.last!!.form["hidden"])

        server.respond("""{"data":{"__MESSAGE":{"0":"","1":"编辑完毕 ..."}},"time":1}""")
        api.sendModify(
            tid = 44276715, pid = 835170143, fid = -10000004,
            subject = "标题", content = "改后正文", appendMode = null,
            options = PostApi.PostOptions(hidden = PostApi.PostHidden.HIDDEN),
        )
        assertEquals("1", server.last!!.form["hidden"])

        server.respond("""{"data":{"__MESSAGE":{"0":"","1":"编辑完毕 ..."}},"time":1}""")
        api.sendModify(
            tid = 44276715, pid = 835170143, fid = -10000004,
            subject = "标题", content = "改后正文", appendMode = null,
            options = PostApi.PostOptions(hidden = PostApi.PostHidden.NOT_CHANGE),
        )
        assertNull(server.last!!.form["hidden"])

        // 回复：HIDDEN 可下发（2026-12-31 用户确认允许回复勾选隐藏）
        server.respond(replyOkFixture())
        api.sendReply(
            fid = -10000004, tid = 47523310, pid = 890141583, content = "回复正文",
            options = PostApi.PostOptions(hidden = PostApi.PostHidden.HIDDEN),
        )
        assertEquals("1", server.last!!.form["hidden"])

        // 贴条（comment=1）：不透传 hidden
        server.respond(replyOkFixture())
        api.sendReply(
            fid = -10000004, tid = 47523310, pid = 890141583, content = "贴条正文", comment = true,
            options = PostApi.PostOptions(hidden = PostApi.PostHidden.HIDDEN),
        )
        assertNull(server.last!!.form["hidden"])
    }

    @Test
    fun `send new anonymous only posts anony 1`() = runBlocking {
        server.respond("""{"data":{"__MESSAGE":{"0":"","1":"发贴完毕 ...","2":48090103}},"time":1}""")
        api.sendNew(
            fid = -10000004, subject = "标题", content = "正文",
            options = PostApi.PostOptions(anonymous = true),
        )
        val form = server.last!!.form
        assertEquals("1", form["anony"])
        assertNull(form["hidden"])
        assertNull(form["tpic_misc_bit1"])
        assertNull(form["post_opt"])
    }

    @Test
    fun `reply once flag folds into tpic misc bit1 only on new topic`() = runBlocking {
        // 新主题：replyOnce 折进 tpic_misc_bit1 位 2^30，不发已废弃的 reply_once
        server.respond("""{"data":{"__MESSAGE":{"0":"","1":"发贴完毕 ...","2":48090104}},"time":1}""")
        api.sendNew(
            fid = -10000004, subject = "标题", content = "正文",
            options = PostApi.PostOptions(replyOnce = true),
        )
        val newForm = server.last!!.form
        assertEquals("1073741824", newForm["tpic_misc_bit1"])
        assertNull(newForm["reply_once"])

        // 回复 / 引用：replyOnce 丢弃，不发 tpic_misc_bit1 / reply_once
        server.respond(replyOkFixture())
        api.sendReply(
            fid = -10000004, tid = 47523310, pid = 890141583, content = "回复正文",
            options = PostApi.PostOptions(replyOnce = true),
        )
        val replyForm = server.last!!.form
        assertNull(replyForm["tpic_misc_bit1"])
        assertNull(replyForm["reply_once"])
    }

    @Test
    fun `follow push flag is sent only on reply as post opt bit`() = runBlocking {
        // 回复 / 引用：followPush 折成 post_opt=8192
        server.respond(replyOkFixture())
        api.sendReply(
            fid = -10000004, tid = 47523310, pid = 890141583, content = "回复正文",
            options = PostApi.PostOptions(followPush = true),
        )
        assertEquals("8192", server.last!!.form["post_opt"])

        // 新主题：followPush 丢弃，不发 post_opt
        server.respond("""{"data":{"__MESSAGE":{"0":"","1":"发贴完毕 ...","2":48090105}},"time":1}""")
        api.sendNew(
            fid = -10000004, subject = "标题", content = "正文",
            options = PostApi.PostOptions(followPush = true),
        )
        assertNull(server.last!!.form["post_opt"])
    }

    @Test
    fun `post opt value is null when no follow push or on new topic`() {
        // 全关 → null
        assertNull(api.postOptValue(PostApi.PostOptions(), isNewTopic = false))
        // 新主题即使置位 → null（followPush 仅回复生效）
        assertNull(api.postOptValue(PostApi.PostOptions(followPush = true), isNewTopic = true))
        // 回复置位 → 8192
        assertEquals(8192, api.postOptValue(PostApi.PostOptions(followPush = true), isNewTopic = false))
    }

    @Test
    fun `post opt value ignores other switches and keeps follow push bit`() {
        // hidden / anonymous / replyOnce 都不进 post_opt
        val mixed = PostApi.PostOptions(hidden = PostApi.PostHidden.HIDDEN, anonymous = true, replyOnce = true)
        assertNull(api.postOptValue(mixed, isNewTopic = false))
        // 位组合：当前仅 followPush 一位，OR 结果仍为 8192
        val withPush = PostApi.PostOptions(hidden = PostApi.PostHidden.HIDDEN, anonymous = true, followPush = true)
        assertEquals(8192, api.postOptValue(withPush, isNewTopic = false))
    }

    @Test
    fun `anonymous is dropped on modify edit path`() = runBlocking {
        server.respond(
            """
            {"data":{"__MESSAGE":{"0":"","1":"编辑完毕 ...","6":"/read.php?tid=44276715&_ff=-10000004&pid=835170143&to=1","3":200}},"time":1}
            """.trimIndent(),
        )
        api.sendModify(
            tid = 44276715, pid = 835170143, fid = -10000004,
            subject = "原标题", content = "改后正文", appendMode = null,
            options = PostApi.PostOptions(anonymous = true, replyOnce = true, followPush = true),
        )
        val form = server.last!!.form
        // 编辑态匿名必须不生效；replyOnce / followPush 同样不发
        assertNull(form["anony"])
        assertNull(form["tpic_misc_bit1"])
        assertNull(form["reply_once"])
        assertNull(form["post_opt"])
    }

    @Test
    fun `send reply anonymous posts anony 1 and passes hidden`() = runBlocking {
        server.respond(replyOkFixture())
        api.sendReply(
            fid = -10000004, tid = 47523310, pid = 890141583, content = "回复正文",
            options = PostApi.PostOptions(anonymous = true, hidden = PostApi.PostHidden.HIDDEN),
        )
        val form = server.last!!.form
        assertEquals("1", form["anony"])
        // 回复允许隐藏（2026-12-31 用户确认）
        assertEquals("1", form["hidden"])
        assertNull(form["tpic_misc_bit1"])
    }

    // ---------- 12.11 第三方表情包上传：reply prepare 附件链路 ----------

    @Test
    fun `prepare reply attach parses auth attach url fid and keeps body params`() = runBlocking {
        server.respond(
            """
            {"data":{
              "action":"reply","fid":-10000004,"tid":48092128,"pid":0,
              "auth":"repauth123","attach_url":"https://img8.nga.cn/attach.php",
              "content":""
            },"time":1}
            """.trimIndent(),
        )
        val p = api.prepareReplyAttach(tid = 48092128, fid = -10000004, pid = 0L)
        val req = server.last!!
        assertEquals("POST", req.method)
        assertEquals("/post.php", req.path)
        assertTrue(req.query.contains("__output=8"))
        assertEquals("reply", req.form["action"])
        assertEquals("-10000004", req.form["fid"])
        assertEquals("48092128", req.form["tid"])
        // prepare 不能带 step=2（会被当成提交，§实测补充 2026-12-10 1）
        assertTrue(!req.query.contains("step=2"))

        assertEquals(-10000004L, p.fid)
        assertEquals(48092128L, p.tid)
        assertEquals("repauth123", p.auth)
        assertEquals("https://img8.nga.cn/attach.php", p.attachUrl)
    }

    @Test
    fun `send reply carries attachments and check when provided`() = runBlocking {
        server.respond(replyOkFixture())
        api.sendReply(
            fid = -10000004,
            tid = 47523310,
            pid = 0L,
            content = "[code]{\"name\":\"大肥鱼\"}[/code]",
            attachmentsRaw = "fid~-10000004~name~a.jpg",
            checkRaw = "chk123",
        )
        assertEquals("fid~-10000004~name~a.jpg", server.last!!.form["attachments"])
        assertEquals("chk123", server.last!!.form["attachments_check"])
    }

    @Test
    fun `post content escapes non gbk characters across send paths`() = runBlocking {
        val raw = "蓝\u2744\uFE0F球"
        val escaped = "蓝&#10052;&#65039;球"

        server.respond("""{"data":{"__MESSAGE":{"0":"","1":"发贴完毕 ...","2":48090110}},"time":1}""")
        api.sendNew(fid = -10000004, subject = "标题", content = raw)
        assertEquals(escaped, server.last!!.form["post_content"])

        server.respond(replyOkFixture())
        api.sendReply(fid = -10000004, tid = 47523310, pid = 890141583, content = raw)
        assertEquals(escaped, server.last!!.form["post_content"])

        server.respond("""{"data":{"__MESSAGE":{"0":"","1":"编辑完毕 ..."}},"time":1}""")
        api.sendModify(tid = 44276715, pid = 835170143, fid = -10000004, subject = "标题", content = raw, appendMode = null)
        assertEquals(escaped, server.last!!.form["post_content"])
    }

    @Test
    fun `send reply without attachments omits attach fields`() = runBlocking {
        server.respond(replyOkFixture())
        api.sendReply(fid = -10000004, tid = 47523310, pid = 0L, content = "正文")
        assertNull(server.last!!.form["attachments"])
        assertNull(server.last!!.form["attachments_check"])
    }

    // ---------- @提及 mention（官方 post.js:3564-3579,3638） ----------

    @Test
    fun `mention extracts at names trims dedupes and caps at five`() {
        // 正常提取：去首尾空白、按首次出现顺序去重、tab 拼接（名字 2~30 字符，单字不匹配）
        assertEquals("甲甲\t乙乙", PostApi.mentionOf("[@甲甲] 你好 [@ 乙乙 ] [@甲甲]"))
        // 最多 5 个（官方 i>4 break）
        assertEquals(
            "一一\t二二\t三三\t四四\t五五",
            PostApi.mentionOf("[@一一][@二二][@三三][@四四][@五五][@六六]"),
        )
        // 不匹配：少于 2 字符、超过 30 字符、无方括号、跨换行
        assertNull(PostApi.mentionOf("普通正文"))
        assertNull(PostApi.mentionOf("[@甲]"))
        assertNull(PostApi.mentionOf("[@a]"))
        assertNull(PostApi.mentionOf("[@${"长".repeat(31)}]"))
        assertNull(PostApi.mentionOf("[@甲甲\n乙乙]"))
    }

    @Test
    fun `send paths carry mention field from post content`() = runBlocking {
        val content = "回复 [@甲甲] 和 [@乙乙]"

        server.respond("""{"data":{"__MESSAGE":{"0":"","1":"发贴完毕 ...","2":48090111}},"time":1}""")
        api.sendNew(fid = -10000004, subject = "标题", content = content)
        assertEquals("甲甲\t乙乙", server.last!!.form["mention"])

        server.respond(replyOkFixture())
        api.sendReply(fid = -10000004, tid = 47523310, pid = 890141583, content = content)
        assertEquals("甲甲\t乙乙", server.last!!.form["mention"])

        server.respond("""{"data":{"__MESSAGE":{"0":"","1":"编辑完毕 ..."}},"time":1}""")
        api.sendModify(tid = 44276715, pid = 835170143, fid = -10000004, subject = "标题", content = content, appendMode = null)
        assertEquals("甲甲\t乙乙", server.last!!.form["mention"])

        // 无 [@xxx] 时不下发 mention 字段
        server.respond(replyOkFixture())
        api.sendReply(fid = -10000004, tid = 47523310, pid = 890141583, content = "普通回复")
        assertNull(server.last!!.form["mention"])
    }

    // ---------- 发帖提示（12.7 get_post_hint，PostApi.md §8） ----------

    @Test
    fun `get post hint returns cached hint text and sends fid with output 8`() = runBlocking {
        // 缓存文本：首行过期时间戳（unix 秒），其后成对——模式行 + 提示文案行
        server.respondJson(
            """
            {"data":{"0":"1735689600\n敏感词\n该内容可能违规，请确认后再发布"},"time":1}
            """.trimIndent(),
        )
        val hint = api.getPostHint(fid = 650)
        val req = server.last!!
        assertEquals("GET", req.method)
        assertEquals("/nuke.php", req.path)
        assertTrue(req.query.contains("__lib=log_post"))
        assertTrue(req.query.contains("__act=get_post_hint"))
        assertTrue(req.query.contains("__output=8"))
        assertTrue(req.query.contains("fid=650"))

        assertTrue(hint.startsWith("1735689600"))
        assertTrue(hint.contains("敏感词"))
        assertTrue(hint.contains("该内容可能违规"))
    }

    @Test
    fun `get post hint missing data degrades to empty string`() = runBlocking {
        // 无 data（error 信封）：官方置空字符串（post.js:3533-3535），不抛
        server.respondJson("""{"error":{"0":"权限不够"},"time":1}""")
        assertEquals("", api.getPostHint(fid = 650))

        // data 是空数组：取不到 data[0] → 空串
        server.respondJson("""{"data":[],"time":1}""")
        assertEquals("", api.getPostHint(fid = 650))
    }

    @Test
    fun `get post hint request failure returns empty string silently`() = runBlocking {
        server.respondStatus(403, """{"error":["1:未登录"]}""")
        assertEquals("", api.getPostHint(fid = 650))
    }
}
