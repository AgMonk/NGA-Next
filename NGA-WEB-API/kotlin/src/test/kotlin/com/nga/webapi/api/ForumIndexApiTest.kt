package com.nga.webapi.api

import com.nga.webapi.core.Envelope
import com.nga.webapi.core.FakeNgaServer
import com.nga.webapi.core.NgaClient
import com.nga.webapi.core.requireOk
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 版面索引（`nuke.php?__lib=nga_index&__act=get_all_forums&__output=1`）真实响应回归。
 *
 * 样本 `nga/forum_index.txt` 是 2026-12-14 游客抓的原始响应转 UTF-8（原 43308 B、GBK），
 * 盯住三件实测事实：
 * 1. 整体被 `window.script_muti_get_var_store=` 包裹，剥离后才能当 JSON；
 * 2. `data["0"].all` 是**对象**形态（键=分组 id），子组与版面项混着对象/数组两种；
 * 3. 合集条目只有 `stid`、没有 `fid`，判合集只能看 `stid`。
 */
class ForumIndexApiTest {

    private lateinit var server: FakeNgaServer
    private lateinit var api: ForumIndexApi

    @Before
    fun setUp() {
        server = FakeNgaServer().start()
        api = ForumIndexApi(NgaClient(NgaClient.defaultClient(), server.baseUrl.toHttpUrl()))
    }

    @After
    fun tearDown() = server.stop()

    private fun sample(): String =
        checkNotNull(javaClass.getResourceAsStream("/nga/forum_index.txt")) {
            "缺少测试样本 forum_index.txt"
        }.use { it.readBytes().toString(Charsets.UTF_8) }

    @Test
    fun `真实响应 剥壳后能取出 all 子树`() {
        val raw = sample()
        val env = Envelope.parse(raw).requireOk(raw)
        assertEquals(0, env.code)

        val root = checkNotNull(env.data) { "data 应为对象" }
        val all = (root["0"] as? JsonObject)?.get("all")
        assertNotNull("data.0.all 必须存在", all)
    }

    @Test
    fun `真实响应 分组与本版块都能解出`() {
        val raw = sample()
        val env = Envelope.parse(raw).requireOk(raw)
        val root = checkNotNull(env.data)
        val all = (root["0"] as? JsonObject)?.get("all")

        val groups = ForumIndexApi.parseAll(all)

        assertTrue("分组数应 >= 5，实际 ${groups.size}", groups.size >= 5)
        assertTrue("分组名不应为空", groups.all { it.name.isNotBlank() })

        val entries = groups.flatMap { group -> group.subGroups.flatMap { it.forums } }
        assertTrue("版面项应 >= 50，实际 ${entries.size}", entries.size >= 50)

        val azeroth = entries.firstOrNull { it.fid == 7L }
        assertNotNull("fid=7 必须在索引里", azeroth)
        assertTrue("fid=7 应是艾泽拉斯议事厅，实际 ${azeroth!!.name}", azeroth.name.contains("艾泽拉斯"))
        assertEquals("普通版面不是合集", false, azeroth.isCollection)

        val collections = entries.filter { it.isCollection }
        assertTrue("索引里应有合集条目（带 stid）", collections.isNotEmpty())
        assertTrue(
            "至少要有一条「只有 stid、没有 fid」的合集——这就是不能拿 fid 判合集的原因",
            collections.any { it.fid == null },
        )
    }

    @Test
    fun `真实响应 走 HTTP 通道也能解析且编码不裂`() = runBlocking {
        // 样本本身是 UTF-8，服务端按 UTF-8 回，走 UTF8_STRICT 首档即可
        server.respondJson(sample())

        val groups = api.index()

        assertTrue(groups.isNotEmpty())
        val names = groups.flatMap { group -> group.subGroups.flatMap { sub -> sub.forums.map { it.name } } }
        assertTrue("不能出现替换字符（编码裂了的信号）", names.none { it.contains('\uFFFD') })
        assertTrue("中文版面名应可读", names.any { it.contains("议事厅") })
    }

    @Test
    fun `编码复用 序列化后再解析结果一致`() {
        val raw = sample()
        val env = Envelope.parse(raw).requireOk(raw)
        val all = (checkNotNull(env.data)["0"] as? JsonObject)?.get("all")
        val groups = ForumIndexApi.parseAll(all)

        val payload = api.encode(groups)
        val restored = api.decode(payload)

        assertEquals(groups, restored)
    }
}
