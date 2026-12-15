/*
 * 用户中心时间格式化单测：
 * - 「注册」行要求精确到秒（`yyyy-MM-dd HH:mm:ss`），且按系统时区换算；
 * - `regdate` 是**秒级**时间戳，13 位毫秒不得当秒（若误当秒会落到遥远的未来年份）；
 * - 0 / 负数表示无数据，渲染空串而不是 1970。
 */

package com.nga.next.ui.user

import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class UserFormatTest {

    // 2024-02-05 03:04:05 UTC
    private val sample = 1707102245L

    @Test
    fun `formatDateTime keeps seconds and applies given zone`() {
        assertEquals(
            "2024-02-05 11:04:05",
            formatDateTime(sample, ZoneId.of("Asia/Shanghai")),
        )
        assertEquals(
            "2024-02-04 22:04:05",
            formatDateTime(sample, ZoneId.of("America/New_York")),
        )
        assertEquals(
            "2024-02-05 03:04:05",
            formatDateTime(sample, ZoneId.of("UTC")),
        )
    }

    @Test
    fun `formatDateTime matches system zone by default`() {
        val expected = java.time.Instant.ofEpochSecond(sample)
            .atZone(ZoneId.systemDefault())
            .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
        assertEquals(expected, formatDateTime(sample))
    }

    @Test
    fun `formatDateTime returns empty for missing timestamp`() {
        assertEquals("", formatDateTime(0L, ZoneId.of("UTC")))
        assertEquals("", formatDateTime(-1L, ZoneId.of("UTC")))
    }

    @Test
    fun `seconds and milliseconds are not interchangeable`() {
        // 秒级（10 位）→ 2024 年
        assertEquals("2024-02-05 03:04:05", formatDateTime(sample, ZoneId.of("UTC")))
        // 同一个数字若当毫秒解释，只剩 1970 年初，说明 regdate 必须按秒喂
        val asMillis = java.time.Instant.ofEpochMilli(sample).atZone(ZoneId.of("UTC"))
        assertEquals(1970, asMillis.year)
        assertEquals(1, asMillis.monthValue)
    }

    @Test
    fun `formatDate stays date only`() {
        assertEquals("2024-02-05", formatDate(sample))
    }
}