package com.nga.webapi.api

import com.nga.webapi.core.FakeNgaServer
import com.nga.webapi.core.NgaClient
import com.nga.webapi.model.floorSlots
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * 真实响应回归：**不可见楼层整行不返回，但 lou 槽位保留**（5.20）。
 *
 * 样本：`nga/read-48045991-p3.json`（2026-12-15 登录态直连抓，tid=48045991 第 3 页）。
 * 盯住的实测事实：`__R` 只有 19 行，lou 从 40 到 59 **中间缺 55**，而 `__R__ROWS_PAGE=20`——
 * 即看不见的楼层（审核中 / 隐藏 / 已删）不返回行，槽位仍在。
 */
class TopicReadHiddenFloorTest {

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
        checkNotNull(javaClass.getResourceAsStream("/nga/read-48045991-p3.json")) {
            "缺少测试样本 read-48045991-p3.json"
        }.use { it.readBytes().toString(Charsets.UTF_8) }

    @Test
    fun `真实响应 缺行楼层不返回但槽位保留`() = runBlocking {
        server.respondJson(sample())

        val page = api.readTopic(tid = 48045991, page = "3")

        assertEquals(3, page.page)
        assertEquals(20, page.rowsPage)
        assertEquals(1706, page.totalRows)
        assertEquals(19, page.posts.size)
        // 返回的楼层号确实跳过 55
        assertEquals(0, page.posts.count { it.lou == 55 })
        assertNotNull(page.posts.firstOrNull { it.lou == 54 })
        assertNotNull(page.posts.firstOrNull { it.lou == 56 })
    }

    @Test
    fun `真实响应 槽位补齐后第 55 楼为空占位`() = runBlocking {
        server.respondJson(sample())

        val page = api.readTopic(tid = 48045991, page = "3")
        val slots = page.floorSlots()

        assertEquals(20, slots.size)
        assertEquals((40..59).toList(), slots.map { it.lou })
        val hidden = slots.filter { it.post == null }
        assertEquals(1, hidden.size)
        assertEquals(55, hidden[0].lou)
        // 有帖子的槽位原样保留
        assertNotNull(slots.first { it.lou == 40 }.post)
        assertNull(slots.first { it.lou == 55 }.post)
    }
}
