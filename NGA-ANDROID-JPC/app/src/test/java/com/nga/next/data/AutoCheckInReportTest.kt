package com.nga.next.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Test

/**
 * 后台回执格式化：纯 JVM，时间戳固定时区与时刻，钉住文案口径。
 */
class AutoCheckInReportTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val atMillis = ZonedDateTime.of(2026, 12, 15, 8, 12, 0, 0, zone)
        .toInstant()
        .toEpochMilli()

    @Test
    fun `空列表返回空串`() {
        assertEquals("", formatAutoCheckInReport(emptyList(), atMillis, zone))
    }

    @Test
    fun `本次新签展示已签到`() {
        val results = listOf(
            AutoCheckInResult(10000004, signed = true, missionsDone = 0, message = "签到成功"),
        )
        assertEquals(
            "12-15 08:12 后台自动签到：UID 10000004 已签到",
            formatAutoCheckInReport(results, atMillis, zone),
        )
    }

    @Test
    fun `原本已签追加任务数`() {
        val results = listOf(
            AutoCheckInResult(10000001, signed = false, missionsDone = 2, message = "今天已签到"),
        )
        assertEquals(
            "12-15 08:12 后台自动签到：UID 10000001 今天已签，完成 2 个任务",
            formatAutoCheckInReport(results, atMillis, zone),
        )
    }

    @Test
    fun `失败带原因`() {
        val results = listOf(
            AutoCheckInResult(2, false, 0, "本地没有该账号的完整登录态", failed = true),
        )
        assertEquals(
            "12-15 08:12 后台自动签到：UID 2 失败（本地没有该账号的完整登录态）",
            formatAutoCheckInReport(results, atMillis, zone),
        )
    }

    @Test
    fun `失败原因为空兜底未知原因`() {
        val results = listOf(AutoCheckInResult(2, false, 0, "", failed = true))
        assertTrue(
            formatAutoCheckInReport(results, atMillis, zone).endsWith("UID 2 失败（未知原因）"),
        )
    }

    @Test
    fun `时间戳按固定时区格式化`() {
        val results = listOf(
            AutoCheckInResult(10000004, signed = true, missionsDone = 0, message = "签到成功"),
        )
        // 08:12 +08:00 即 00:12 UTC，换时区后时间跟着变
        assertEquals(
            "12-15 00:12 后台自动签到：UID 10000004 已签到",
            formatAutoCheckInReport(results, atMillis, ZoneId.of("UTC")),
        )
    }

    @Test
    fun `多账号拼成一句 对齐示例口径`() {
        val results = listOf(
            AutoCheckInResult(10000004, signed = true, missionsDone = 0, message = "签到成功"),
            AutoCheckInResult(10000001, signed = false, missionsDone = 2, message = "今天已签到"),
            AutoCheckInResult(2, false, 0, "本地没有该账号的完整登录态", failed = true),
        )
        assertEquals(
            "12-15 08:12 后台自动签到：UID 10000004 已签到；" +
                "UID 10000001 今天已签，完成 2 个任务；" +
                "UID 2 失败（本地没有该账号的完整登录态）",
            formatAutoCheckInReport(results, atMillis, zone),
        )
    }

    // ------------------------------------------------------------ 签到成功 Toast 口径

    @Test
    fun `签到成功 Toast 用账号用户名`() {
        assertEquals("测试用户乙 签到成功", checkInSuccessToast("测试用户乙", 10000004))
        assertEquals("张三 签到成功", checkInSuccessToast("  张三 ", 1))
    }

    @Test
    fun `用户名为空或缺失时退回 UID`() {
        assertEquals("UID 10000004 签到成功", checkInSuccessToast(null, 10000004))
        assertEquals("UID 10000004 签到成功", checkInSuccessToast("   ", 10000004))
    }

    @Test
    fun `旧库里的百分号编码用户名先解码再拼 Toast`() {
        val decoded = UnameDecoder.decode("%D7%F3%C7%A3%BB%C6%D3%D2%C7%DC%B2%D4")
        assertEquals("左牵黄右擒苍", decoded)
        assertEquals("左牵黄右擒苍 签到成功", checkInSuccessToast(decoded, 10000001))
    }
}
