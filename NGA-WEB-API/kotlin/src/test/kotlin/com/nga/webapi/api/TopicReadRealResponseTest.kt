package com.nga.webapi.api

import com.nga.webapi.core.FakeNgaServer
import com.nga.webapi.core.NgaClient
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * `read.php` 真实响应回归（样本：`nga/read-47389174-p1.json`，2026-12-14 游客身份抓）。
 *
 * 盯住的实测事实：
 * 1. `__U` 里混着 `__GROUPS` / `__MEDALS` / `__REPUTATIONS` 三个非数字键，必须跳过而不是整表失败；
 * 2. `__PAGE` 是数字（对象形态只在个别转发链路上出现）；
 * 3. 游客请求正文**可以成功**（主题列表里的私有版面才 403）。
 */
class TopicReadRealResponseTest {

    private lateinit var server: FakeNgaServer
    private lateinit var api: TopicReadApi

    @Before
    fun setUp() {
        server = FakeNgaServer().start()
        api = TopicReadApi(NgaClient(NgaClient.defaultClient(), server.baseUrl.toHttpUrl()))
    }

    @After
    fun tearDown() = server.stop()

    private fun sample(): String =
        checkNotNull(javaClass.getResourceAsStream("/nga/read-47389174-p1.json")) {
            "缺少测试样本 read-47389174-p1.json"
        }.use { it.readBytes().toString(Charsets.UTF_8) }

    @Test
    fun `真实响应 解析主题头与楼层`() = runBlocking {
        server.respondJson(sample())

        val page = api.readTopic(tid = 47389174, page = "1")

        assertNotNull("__T 必须解出主题头", page.header)
        assertTrue(page.header!!.subject.contains("攻略激励活动"))
        assertEquals(47389174L, page.header!!.tid)
        assertEquals(16, page.totalRows)
        assertEquals(1, page.page)
        assertEquals(16, page.posts.size)

        val main = page.posts.first()
        assertEquals(0L, main.pid)
        assertEquals(0, main.lou)
        assertTrue("主楼正文应有内容", main.content.length > 100)
        assertFalse("正文换行是 <br/>，不是 BBCode [br]", main.content.contains("[br]"))

        assertEquals((0..15).toList(), page.posts.map { it.lou }.sorted())
        assertEquals(0..15, page.slotRange())
    }

    @Test
    fun `真实响应 用户表跳过 __GROUPS __MEDALS __REPUTATIONS`() = runBlocking {
        server.respondJson(sample())

        val page = api.readTopic(tid = 47389174, page = "1")

        assertTrue("用户表应解出至少 10 个 uid", page.users.size >= 10)
        page.users.keys.forEach { assertTrue("键必须都是数字 uid，实际 $it", it > 0) }
        // 主楼作者的 uid 必须在用户表里
        val mainUid = page.posts.first().authorid
        assertTrue("主楼作者 $mainUid 应在 __U 中", page.users.containsKey(mainUid))
    }

    /**
     * 楼中楼样本（`35183539`）：信封是 `{"data":{…}}`，**没有 `error` 字段**。
     *
     * 2026-12-14 设备上访客打开该贴报「解析失败（envelope）」，但同一条 URL 用 curl
     * 抓下来是合法 JSON，所以先用这个样本把「解析层没问题」钉死，网络层差异另行定位。
     */
    @Test
    fun `真实响应 无error字段的data信封可解析`() = runBlocking {
        val body = checkNotNull(javaClass.getResourceAsStream("/nga/read-35183539-p1.json")) {
            "缺少测试样本 read-35183539-p1.json"
        }.use { it.readBytes().toString(Charsets.UTF_8) }
        server.respondJson(body)

        val page = api.readTopic(tid = 35183539, page = "1")

        assertNotNull(page.header)
        assertEquals(35183539L, page.header!!.tid)
        assertTrue("应解析出楼层", page.posts.isNotEmpty())
        assertTrue("应解析出用户", page.users.isNotEmpty())
    }

    /** 同一张样本里 `__GROUPS` / `__MEDALS` 是**用户组/徽章字典**，不能当用户丢掉。 */
    @Test
    fun `真实响应 解析用户组与徽章字典`() = runBlocking {
        server.respondJson(sample35())

        val page = api.readTopic(tid = 35183539, page = "1")

        assertTrue("应解析出用户组", page.userMeta.groups.isNotEmpty())
        assertEquals("42 号组是警告等级 1", "警告等级1", page.userMeta.groups[42])
        assertTrue("应解析出徽章字典", page.userMeta.medals.isNotEmpty())
        val medal = checkNotNull(page.userMeta.medals[260L]) { "260 号徽章应在字典里" }
        assertEquals("一周年", medal.name)
        assertEquals("260.gif", medal.icon)
        assertEquals("连续签到一年", medal.description)

        // 至少有一个作者能取到组名或徽章（游客视角下也可能都没有，故只断言解析链不断）
        page.users.values.forEach { u ->
            assertEquals(page.userMeta.groups[u.memberid], page.groupNameOf(u))
        }
    }

    /** 声望：`__REPUTATIONS` 首键是**本版种类**，值表与 `__U[uid].reputation` 串两条路都能读。 */
    @Test
    fun `真实响应 解析声望种类与数值`() = runBlocking {
        server.respondJson(sample35())

        val page = api.readTopic(tid = 35183539, page = "1")

        assertEquals(75, page.userMeta.reputationKind)
        assertEquals("圈内人", page.userMeta.reputationName)
        assertTrue("声望值表应含作者", page.userMeta.reputationValues.isNotEmpty())

        val withRep = page.users.values.firstOrNull { it.reputations.containsKey(75) }
        assertNotNull("应至少有一个作者带 75 号种类声望", withRep)
        assertEquals(withRep!!.reputations[75], page.reputationOf(withRep))

        // 没有 75 号种类的人按 0（不返回 null，免得 UI 每层都要判空）
        val noRep = page.users.values.firstOrNull { !it.reputations.containsKey(75) }
        if (noRep != null) assertEquals(0, page.reputationOf(noRep))
    }

    /** `__F.custom_level` 是**字符串里的裸键 JSON**，解析后按 rank 降序，用来给声望配等级名。 */
    @Test
    fun `真实响应 解析自定义声望等级`() = runBlocking {
        server.respondJson(sample35())

        val page = api.readTopic(tid = 35183539, page = "1")

        assertEquals("影音讨论区", page.forumName)
        assertEquals(10, page.userMeta.customLevels.size)
        assertEquals("最高档在最前", 21000, page.userMeta.customLevels.first().rank)
        assertEquals("大独裁者", page.userMeta.customLevels.first().name)

        // 「从高往低找第一个 value >= rank」，够不到最低档就不给等级名（与 web-vite `levelNameOf` 同款）
        assertEquals("大独裁者", page.levelNameOf(21000))
        assertEquals("大独裁者", page.levelNameOf(99999))
        assertEquals("有句台词叫：啊！", page.levelNameOf(1000))
        assertEquals("临时盒饭", page.levelNameOf(100))
        assertNull("低于最低门槛不给等级名", page.levelNameOf(0))
    }

    /**
     * 楼中楼（`comment`）是**数字键对象**，不是数组：`{"0":{…},"1":{…}}`。
     * 子项与楼层同构，但 `lou` 恒为 0，`comment_to_id` 指向被回复的 pid（-1 = 回主楼）。
     */
    @Test
    fun `真实响应 解析楼中楼数字键对象`() = runBlocking {
        server.respondJson(sample35())

        val page = api.readTopic(tid = 35183539, page = "1")

        val main = page.posts.first { it.lou == 0 }
        assertEquals("主楼应有 3 条楼中楼", 3, main.comments.size)

        // 顺序按数字键数值，不是字典序：字典序会把 "10" 排到 "2" 前面
        val first = main.comments.first()
        assertEquals(669208374L, first.pid)
        assertEquals(63110684L, first.authorid)
        assertEquals(-1L, first.commentToId)
        assertTrue("楼中楼正文应带 BBCode", first.content.contains("[b]"))
        assertTrue("楼中楼时间戳应解析成 unix 秒", first.postdateTimestamp > 1_600_000_000L)

        // 楼中楼不再往下嵌套（服务端子项不带 comment），且 `lou` 不能当楼层号
        assertTrue(main.comments.all { it.comments.isEmpty() && it.lou == 0 })
    }

    /** 缓存会序列化 `TopicPage`，楼中楼必须能往返，否则命中缓存后评论整段消失。 */
    @Test
    fun `真实响应 楼中楼可序列化往返`() = runBlocking {
        server.respondJson(sample35())

        val page = api.readTopic(tid = 35183539, page = "1")
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val back = json.decodeFromString(
            com.nga.webapi.model.TopicPage.serializer(),
            json.encodeToString(com.nga.webapi.model.TopicPage.serializer(), page),
        )

        val original = page.posts.first { it.lou == 0 }.comments
        val restored = back.posts.first { it.lou == 0 }.comments
        assertEquals(original.size, restored.size)
        assertEquals(original.map { it.pid }, restored.map { it.pid })
        assertEquals(original.first().content, restored.first().content)
    }

    /**
     * 附件（`attachs`）：样本 5 楼登记了一张图（`type=img`、`attachurl=mon_202301/27/…jpg`），
     * 正文里用的是 `[img]./mon_…[/img]` 路径形态——两条线都要能对上。
     */
    @Test
    fun `真实响应 解析楼层附件`() = runBlocking {
        server.respondJson(sample35())

        val page = api.readTopic(tid = 35183539, page = "1")

        val withAttach = page.posts.first { it.attachs.isNotEmpty() }
        val attach = withAttach.attachs.single()
        assertEquals("mon_202301/27/-cckxQ2r-7x50ZfT3cSsg-on.jpg", attach.source)
        assertEquals("-cckxQ2r-7x50ZfT3cSsg-on.jpg", attach.name)
        assertEquals("jpg", attach.ext)
        assertEquals("img", attach.type)
        assertEquals(146, attach.size)
        assertTrue("type=img / ext=jpg 应判为图片", attach.isImage)
        assertEquals("捕获.PNG", attach.displayName)
        assertTrue(
            "正文里的 [img] 路径应与 attachs 的地址对上",
            withAttach.content.contains("./" + attach.source),
        )
    }

    private fun sample35(): String =
        checkNotNull(javaClass.getResourceAsStream("/nga/read-35183539-p1.json")) {
            "缺少测试样本 read-35183539-p1.json"
        }.use { it.readBytes().toString(Charsets.UTF_8) }
}
