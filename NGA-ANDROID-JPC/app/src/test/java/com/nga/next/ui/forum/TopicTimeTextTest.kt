package com.nga.next.ui.forum

import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 主题列表行时间短格式（[topicTimeLabel] / [isStaleTopicTime]）单测。
 *
 * 固定时区 `Asia/Shanghai` + 固定 `now`，不依赖运行机器时区与当前时间。
 */
class TopicTimeTextTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    /** 基准：2026-12-15（周二）10:00:00。 */
    private val now: ZonedDateTime = ZonedDateTime.of(2026, 12, 15, 10, 0, 0, 0, zone)

    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int = 0, s: Int = 0): Long =
        ZonedDateTime.of(y, m, d, h, min, s, 0, zone).toEpochSecond()

    @Test
    fun `无效时间戳返回空串`() {
        assertEquals("", topicTimeLabel(0L, now))
        assertEquals("", topicTimeLabel(-1L, now))
    }

    @Test
    fun `一小时内显示分钟前`() {
        assertEquals("10分钟前", topicTimeLabel(at(2026, 12, 15, 9, 50), now))
        assertEquals("59分钟前", topicTimeLabel(at(2026, 12, 15, 9, 1), now))
        // 不足 1 分钟按 1 分钟计
        assertEquals("1分钟前", topicTimeLabel(at(2026, 12, 15, 9, 59, 40), now))
    }

    @Test
    fun `跨零点但不足一小时仍显示分钟前`() {
        // 23:50 → 次日 00:30：40 分钟前，不显示「昨天23:50」
        val afterMidnight = ZonedDateTime.of(2026, 12, 15, 0, 30, 0, 0, zone)
        assertEquals("40分钟前", topicTimeLabel(at(2026, 12, 14, 23, 50), afterMidnight))
    }

    @Test
    fun `当天超过一小时显示时分`() {
        assertEquals("07:05", topicTimeLabel(at(2026, 12, 15, 7, 5), now))
        assertEquals("00:01", topicTimeLabel(at(2026, 12, 15, 0, 1), now))
    }

    @Test
    fun `昨天和前天带前缀`() {
        assertEquals("昨天22:30", topicTimeLabel(at(2026, 12, 14, 22, 30), now))
        assertEquals("前天08:00", topicTimeLabel(at(2026, 12, 13, 8, 0), now))
    }

    @Test
    fun `今年内显示月日`() {
        assertEquals("12-10", topicTimeLabel(at(2026, 12, 10, 21, 0), now))
        assertEquals("01-01", topicTimeLabel(at(2026, 1, 1, 0, 0), now))
    }

    @Test
    fun `跨年带年份`() {
        assertEquals("2025-12-31", topicTimeLabel(at(2025, 12, 31, 23, 59), now))
    }

    @Test
    fun `超过一个月判为久远`() {
        // 30 天整：判久远（与 web-vite isStaleDate 的 >= 30 天口径一致）
        assertTrue(isStaleTopicTime(now.toEpochSecond() - STALE_SECONDS, now))
        assertTrue(isStaleTopicTime(at(2026, 10, 1, 12, 0), now))
        // 29 天：尚未久远
        assertFalse(isStaleTopicTime(now.toEpochSecond() - STALE_SECONDS + 60, now))
        assertFalse(isStaleTopicTime(at(2026, 12, 14, 22, 0), now))
        // 无效值不算久远
        assertFalse(isStaleTopicTime(0L, now))
    }
}