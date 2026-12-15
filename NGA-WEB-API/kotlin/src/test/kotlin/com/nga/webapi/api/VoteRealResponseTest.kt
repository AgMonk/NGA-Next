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
 * 投票 / 投注真实响应回归（样本：`nga/read-48091206-p1.json`，2026-12-14 登录态抓）。
 *
 * 盯住的实测事实：
 * 1. 投票串在**同一份响应里出现两次**——`__T.post_misc_var.vote` 与主楼 `__R[0].vote`，
 *    内容完全一致（§9.44 第 1 条）；本实现优先取前者、兜底后者；
 * 2. 统计段 `_<选项id>~票数,投注额,总人数` 里**只有第一条带总人数**（86），其余是 0——
 *    总人数要取各条最大值（官方 `voteFormat` 同款判据）；
 * 3. 该帖没有 `end`（不限时），也没有 `done`（未结算）；
 * 4. 组内占比按**组内**票数和归一；进度条倍率让本组最高项（34 票）恰好占 75% 宽。
 */
class VoteRealResponseTest {

    private lateinit var server: FakeNgaServer
    private lateinit var api: TopicReadApi

    @Before
    fun setUp() {
        server = FakeNgaServer().start()
        api = TopicReadApi(NgaClient(NgaClient.defaultClient(), server.baseUrl.toHttpUrl()))
    }

    @After
    fun tearDown() = server.stop()

    private fun sample(name: String): String =
        checkNotNull(javaClass.getResourceAsStream(name)) {
            "缺少测试样本 $name"
        }.use { it.readBytes().toString(Charsets.UTF_8) }

    @Test
    fun `真实响应 解析投票选项与统计`() = runBlocking {
        server.respondJson(sample("/nga/read-48091206-p1.json"))

        val page = api.readTopic(tid = 48091206, page = "1")

        // JUnit4 的 assertNotNull 返回 Unit，取值用 requireNotNull
        val vote = requireNotNull(page.vote) { "主题带投票，vote 不能为 null" }
        assertEquals(5, vote.options.size)
        assertEquals(listOf("水黑", "水路人黑", "纯中立", "水路人粉", "水粉"), vote.options.map { it.label })
        assertEquals(listOf(215364L, 215365L, 215366L, 215367L, 215368L), vote.options.map { it.id })

        // 票数：27 / 7 / 34 / 8 / 10
        assertEquals(listOf(27, 7, 34, 8, 10), vote.options.map { it.count })
        assertEquals(86, vote.totalCount)
        // 总人数只在第一条统计里（86），其余为 0 → 取最大值
        assertEquals(86, vote.totalPeople)

        // 单选、无截止、未结算
        assertEquals(1, vote.maxSelect)
        assertNull("该帖没有 end 字段", vote.end)
        assertFalse(vote.ended)
        assertFalse(vote.done)
        assertTrue(vote.winners.isEmpty())

        // 组内占比（单组，分母 = 86）
        assertEquals(27.0 / 86.0, vote.options[0].countPer, 1e-9)
        assertEquals(34.0 / 86.0, vote.options[2].countPer, 1e-9)

        // 进度条倍率：最高项（34/86 ≈ 0.395 < 0.75）→ mul = 0.75 / 0.395 → 条宽恰好 0.75
        assertEquals(0.75, vote.options[2].countBar, 1e-9)
        assertEquals(27.0 / 34.0 * 0.75, vote.options[0].countBar, 1e-9)
    }

    @Test
    fun `真实响应 没有投票的主题 vote 为 null`() = runBlocking {
        server.respondJson(sample("/nga/read-47389174-p1.json"))

        val page = api.readTopic(tid = 47389174, page = "1")

        assertNull("无投票的主题不应有 vote", page.vote)
    }
}
