package com.nga.next.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId

/**
 * 画像聚合口径单测（A21 自身；不依赖 Android / Room / MMKV）。
 * 时区钉住 `Asia/Shanghai`，避免跨时区漂移导致格式化断言失败。
 */
class ProfileStatsTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun rec(kind: ActivityKind, tid: Long, fid: Long, subject: String, time: Long) =
        ActivityRecord(kind = kind, tid = tid, fid = fid, subject = subject, time = time)

    @Test
    fun `buckets 按版面聚合并按 total 降序`() {
        val records = listOf(
            rec(ActivityKind.TOPIC, 1, 100L, "A", 1_700_000_100),
            rec(ActivityKind.TOPIC, 2, 100L, "B", 1_700_000_200),
            rec(ActivityKind.REPLY, 3, 100L, "C", 1_700_000_300),
            rec(ActivityKind.TOPIC, 4, 200L, "D", 1_700_000_400),
        )

        val buckets = ProfileStats.buildForumBuckets(records)

        assertEquals(2, buckets.size)
        // fid 100：2 主题 + 1 回复 = 3，排第一
        assertEquals(100L, buckets[0].fid)
        assertEquals(2, buckets[0].topics)
        assertEquals(1, buckets[0].replies)
        assertEquals(3, buckets[0].total)
        assertEquals(200L, buckets[1].fid)
        assertEquals(1, buckets[1].total)
    }

    @Test
    fun `记录内保存的版面名进入聚合结果并优先于 fid 兜底`() {
        val records = listOf(
            ActivityRecord(ActivityKind.TOPIC, 1, 650L, "A", 1_700_000_100, forumName = "原神"),
            ActivityRecord(ActivityKind.REPLY, 2, 650L, "B", 1_700_000_200),
            ActivityRecord(ActivityKind.TOPIC, 3, 324L, "C", 1_700_000_300, forumName = "手游综合"),
        )

        val buckets = ProfileStats.buildForumBuckets(records)
        val groups = ProfileStats.buildForumTopicGroups(records)

        assertEquals("原神", buckets.first { it.fid == 650L }.name)
        assertEquals("手游综合", buckets.first { it.fid == 324L }.name)
        assertEquals("原神", groups.first { it.fid == 650L }.name)
        val rows = ProfileStats.distributionOf(buckets, DistributionMode.ALL) { "版面 $it" }
        assertEquals("原神", rows.first { it.fid == 650L }.name)
        assertEquals("手游综合", rows.first { it.fid == 324L }.name)
    }

    @Test
    fun `groups 只收主题 按 count 降序 主题时间倒序`() {
        val records = listOf(
            rec(ActivityKind.TOPIC, 1, 100L, "旧", 1_700_000_100),
            rec(ActivityKind.TOPIC, 2, 100L, "新", 1_700_000_900),
            rec(ActivityKind.REPLY, 3, 100L, "回复不应进明细", 1_700_000_500),
            rec(ActivityKind.TOPIC, 4, 200L, "单主题", 1_700_000_200),
        )

        val groups = ProfileStats.buildForumTopicGroups(records)

        assertEquals(2, groups.size)
        assertEquals(100L, groups[0].fid)
        assertEquals(2, groups[0].count)
        // 组内主题时间倒序：新在前
        assertEquals("新", groups[0].topics[0].subject)
        assertEquals("旧", groups[0].topics[1].subject)
        assertEquals(200L, groups[1].fid)
    }

    @Test
    fun `distributionOf 三种模式分别取主题 回复 合计`() {
        val buckets = listOf(
            ForumBucket(fid = 100L, topics = 4, replies = 6, total = 10),
            ForumBucket(fid = 200L, topics = 1, replies = 1, total = 2),
        )
        val nameOf: (Long) -> String = { "f$it" }

        val topicRows = ProfileStats.distributionOf(buckets, DistributionMode.TOPIC, nameOf)
        val replyRows = ProfileStats.distributionOf(buckets, DistributionMode.REPLY, nameOf)
        val allRows = ProfileStats.distributionOf(buckets, DistributionMode.ALL, nameOf)

        assertEquals(4, topicRows[0].value)
        assertEquals(6, replyRows[0].value)
        assertEquals(10, allRows[0].value)
        assertEquals(2, allRows[1].value)
        // ratio 之和为 1
        assertEquals(1.0, allRows.sumOf { it.ratio.toDouble() }, 1e-6)
    }

    @Test
    fun `topWithOther 合并长尾为其他`() {
        val rows = listOf(
            DistributionRow(name = "A", fid = 1L, topics = 10, replies = 0, value = 10, ratio = 0.5),
            DistributionRow(name = "B", fid = 2L, topics = 6, replies = 0, value = 6, ratio = 0.3),
            DistributionRow(name = "C", fid = 3L, topics = 4, replies = 0, value = 4, ratio = 0.2),
        )

        val top = ProfileStats.topWithOther(rows, n = 2)

        // 前 N 项 + 附加的「其他」项（长尾合并）
        assertEquals(3, top.size)
        assertEquals("A", top[0].name)
        assertEquals("B", top[1].name)
        val other = top.firstOrNull { it.name.startsWith("其他") }
        assertEquals(4, other?.value)
    }

    @Test
    fun `timeSpanOf 空为 null 非空取最早最晚`() {
        assertNull(ProfileStats.timeSpanOf(emptyList()))

        val records = listOf(
            rec(ActivityKind.TOPIC, 1, 100L, "A", 1_700_000_300),
            rec(ActivityKind.REPLY, 2, 100L, "B", 1_700_000_100),
            rec(ActivityKind.TOPIC, 3, 100L, "C", 1_700_000_900),
        )
        val span = ProfileStats.timeSpanOf(records)
        assertEquals(1_700_000_100, span!!.first)
        assertEquals(1_700_000_900, span.last)
    }

    @Test
    fun `格式化函数固定时区出串`() {
        val sec = ProfileStats.dayStartSec("2023-11-15", zone)
        val ms = sec * 1_000L

        val time = ProfileStats.fmtTime(sec, zone)
        val clock = ProfileStats.fmtClock(ms, zone)
        val msText = ProfileStats.fmtMs(ms, zone)
        // 3725 秒 = 1 小时 2 分 5 秒（小时分支按实现口径只到分）
        val duration = ProfileStats.fmtDuration(3_725_000L)

        assertEquals("2023-11-15 00:00", time)
        assertEquals("00:00:00", clock)
        assertEquals("2023-11-15 00:00:00", msText)
        assertEquals("1 小时 2 分", duration)
    }

    @Test
    fun `dayStartSec dayEndSec 含当天边界`() {
        val start = ProfileStats.dayStartSec("2023-11-15", zone)
        val end = ProfileStats.dayEndSec("2023-11-15", zone)

        // 起点 00:00:00，终点 23:59:59
        assert(start <= end)
        assertEquals("2023-11-15 00:00", ProfileStats.fmtTime(start, zone))
        assertEquals("2023-11-15 23:59", ProfileStats.fmtTime(end, zone))
    }
}
