package com.nga.next.routes

import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

/** 楼层右下角时间 / 最后编辑时间：精确到秒，跨年只显示两位年份。 */
class FloorTimeFormatTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = ZonedDateTime.of(2026, 12, 17, 12, 0, 0, 0, zone)

    @Test
    fun `当年时间显示月日时分秒`() {
        val t = ZonedDateTime.of(2026, 3, 5, 8, 7, 9, 0, zone).toEpochSecond()
        assertEquals("03-05 08:07:09", formatFloorTime(t, now))
    }

    @Test
    fun `跨年时间精确到秒且年份只保留后两位`() {
        val t = ZonedDateTime.of(2025, 11, 2, 23, 59, 58, 0, zone).toEpochSecond()
        assertEquals("25-11-02 23:59:58", formatFloorTime(t, now))
    }

    @Test
    fun `非法时间返回空串`() {
        assertEquals("", formatFloorTime(0, now))
        assertEquals("", formatFloorTime(-1, now))
    }
}