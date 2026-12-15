package com.nga.webapi.api

import com.nga.webapi.core.FakeNgaServer
import com.nga.webapi.core.NgaClient
import com.nga.webapi.model.TopicMisc
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 真机响应回归：`src/test/resources/nga/thread-fid-7-p1.json` 是 2026-12-14 用
 * `cookies-银之石.txt` 登录后抓的原始字节（只把 `__CU.uid` 改 0），UTF-8 不解码不美化。
 *
 * 用它盯住三件实测事实：
 * 1. `__T` 条数（39）**大于** `__T__ROWS_PAGE`（35）——置顶/镜像混在里面，不能用容量反推条数；
 * 2. 合集行 `parent` 只有 `{0:fid, 2:名}`，没有 `[1]`，此时 `topic_misc` 也可能为空；
 * 3. `topic_misc` 只在版头/公告行出现，值形如 `AQAAACE`（base64，字体位）。
 */
class TopicListRealResponseTest {

    private lateinit var server: FakeNgaServer
    private lateinit var api: TopicListApi

    @Before
    fun setUp() {
        server = FakeNgaServer().start()
        api = TopicListApi(NgaClient(NgaClient.defaultClient(), server.baseUrl.toHttpUrl()))
    }

    @After
    fun tearDown() = server.stop()

    private fun sample(): String =
        checkNotNull(javaClass.getResourceAsStream("/nga/thread-fid-7-p1.json")) {
            "缺少测试样本 thread-fid-7-p1.json"
        }.use { it.readBytes().toString(Charsets.UTF_8) }

    @Test
    fun `真实响应 能解析版面名与全部条目`() = runBlocking {
        server.respondJson(sample())

        val page = api.forumList(fid = -7)

        assertEquals("网事杂谈", page.forumName)
        assertEquals(10128187, page.totalRows)
        assertEquals(35, page.rowsPage)
        assertEquals(39, page.items.size)
        assertTrue("置顶/镜像会让条数超过声明容量", page.items.size > page.rowsPage)
        assertEquals(0L, page.currentUid) // 抓样本时把 uid 抹成 0

        page.items.forEach {
            assertTrue("返回 UTF-8 数据不应出现替换符：${it.subject}", !it.subject.contains('\uFFFD'))
            assertTrue("subject 不应为空", it.subject.isNotBlank())
            assertTrue("tid 必须有效", it.tid > 0)
        }
    }

    @Test
    fun `真实响应 合集行靠 parent 识别`() = runBlocking {
        server.respondJson(sample())

        val page = api.forumList(fid = -7)
        val col = page.items.filter { it.parentName != null }

        assertEquals(20, col.size)
        assertEquals(4, col.count { it.parentName == "国际新闻" })
        val car = col.first { it.parentName == "汽车俱乐部" }
        assertEquals(-343809L, car.parentFid)
        assertEquals("合集行自身 fid 是子版面 id，不是浏览中的 fid", -343809L, car.fid)
        assertTrue("合集名不应为空", !car.parentName.isNullOrBlank())
    }

    @Test
    fun `真实响应 版头行的 topic_misc 解得字体位 无合集位`() = runBlocking {
        server.respondJson(sample())

        val page = api.forumList(fid = -7)
        val withMisc = page.items.filter { it.topicMisc.isNotBlank() }

        assertEquals(5, withMisc.size)
        withMisc.forEach {
            assertEquals("没有字段 2 就不该有合集 id", 0L, it.stid)
            assertTrue("字体位应解出非 0", it.fontBits != 0)
        }
        // 版头行也可能同时是合集镜象帖，两者不互斥（实测 5 行里有 1 行带 parent）
        assertTrue(withMisc.any { it.parentName != null })
        assertEquals(33, TopicMisc.fontBits("AQAAACE"))
        assertEquals(32, TopicMisc.fontBits("AQAAACA"))
    }
}
